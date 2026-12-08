package com.mq4.gearvoice.svc;

import android.os.IBinder;
import android.os.Parcel;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the selected gear directly from Gen5W head-unit Binder services as root:
 *  - Trusted P: com.hkmc.micom.system (ISystemService.getGearPStatus)
 *  - Trusted R: com.hkmc.micom.pgs (IPgsService.isReverseStatus)
 *  - N / D:
 *      1) Any discovered com.hkmc* isGearNState() method
 *      2) tm_hscan_service (ITM_HSCANService.getGearPosition, loaded via /system/framework/com.hkmc.ext.hcan.jar)
 *         or Micom getGearPosition(), calibrated against trusted P & R readings (P0/D5/N6/R7 or P1/R2/N3/D4)
 *  - Optional power-off check (com.hkmc.micom.power) to reset baseline cleanly when ACC/power turns off.
 *
 * All discovered gear methods and their raw changes are recorded in lastRaw so /data/local/tmp/mq4-gear-voice.log
 * always captures exact real-car signals.
 */
final class GearReader {
    private static final String SVC_SYSTEM = "com.hkmc.micom.system";
    private static final String IFACE_SYSTEM = "com.hkmc.micom.ISystemService";
    private static final String SVC_PGS = "com.hkmc.micom.pgs";
    private static final String IFACE_PGS = "com.hkmc.pgs.IPgsService";
    private static final String SVC_HSCAN = "tm_hscan_service";
    private static final String IFACE_HSCAN = "com.hkmc.telematics.hscan.tm_interface.ITM_HSCANService";
    private static final String JAR_HSCAN = "/system/framework/com.hkmc.ext.hcan.jar";
    private static final String SVC_POWER = "com.hkmc.micom.power";

    /** A no-argument int/boolean Binder method whose name mentions gear or power. */
    static final class Probe {
        final String svc, iface, method;
        final int code;
        final boolean bool;

        Probe(String svc, String iface, String method, int code, boolean bool) {
            this.svc = svc;
            this.iface = iface;
            this.method = method;
            this.code = code;
            this.bool = bool;
        }

        String name() {
            return svc + "." + method;
        }
    }

    private final Map<String, IBinder> binders = new HashMap<String, IBinder>();
    private final List<Probe> probes = new ArrayList<Probe>();
    private ClassLoader hscanLoader;
    private Probe pStatus, reverse, nState, position, hscanPosition, powerOff;
    // Raw getGearPosition codes learned from trusted P and R readings
    private int pCode = Integer.MIN_VALUE, rCode = Integer.MIN_VALUE;
    private String sourceSummary = "init";

    /** Raw values of the most recent poll, by probe name (for daemon log). */
    final Map<String, Integer> lastRaw = new HashMap<String, Integer>();

    /** Finds gear and power methods on HKMC Binder services. Returns log lines. */
    List<String> discover() {
        List<String> log = new ArrayList<String>();
        String[] names;
        try {
            names = (String[]) Class.forName("android.os.ServiceManager").getMethod("listServices").invoke(null);
        } catch (Throwable t) {
            names = new String[]{SVC_SYSTEM, SVC_PGS, SVC_HSCAN, SVC_POWER};
            log.add("listServices failed: " + t);
        }

        boolean sawHscan = false;
        for (String svc : names) {
            if (svc == null) continue;
            boolean isHscan = SVC_HSCAN.equals(svc);
            if (!isHscan && !svc.startsWith("com.hkmc")) continue;
            if (isHscan) sawHscan = true;
            inspectService(svc, isHscan ? hscanClassLoader() : GearReader.class.getClassLoader(), log);
        }
        if (!sawHscan) {
            inspectService(SVC_HSCAN, hscanClassLoader(), log);
        }

        pStatus = find(SVC_SYSTEM, "getGearPStatus");
        if (pStatus == null) pStatus = makeProbe(SVC_SYSTEM, IFACE_SYSTEM, "getGearPStatus", false, GearReader.class.getClassLoader());

        reverse = find(SVC_PGS, "isReverseStatus");
        if (reverse == null) reverse = makeProbe(SVC_PGS, IFACE_PGS, "isReverseStatus", true, GearReader.class.getClassLoader());

        nState = findByMethod("isGearNState");
        hscanPosition = find(SVC_HSCAN, "getGearPosition");
        if (hscanPosition == null) {
            hscanPosition = makeProbe(SVC_HSCAN, IFACE_HSCAN, "getGearPosition", false, hscanClassLoader());
            if (hscanPosition != null && !probes.contains(hscanPosition)) {
                probes.add(hscanPosition);
                log.add("added direct " + hscanPosition.name() + " (int)");
            }
        }
        position = findNonHscanPosition();
        powerOff = find(SVC_POWER, "isPowerOff");

        sourceSummary = buildSourceSummary();
        log.add("use P=" + label(pStatus)
                + " R=" + label(reverse)
                + " N=" + label(nState)
                + " hscan=" + label(hscanPosition)
                + " pos=" + label(position)
                + " pwr=" + label(powerOff));
        return log;
    }

    private void inspectService(String svc, ClassLoader loader, List<String> log) {
        IBinder b = binder(svc);
        if (b == null) return;
        String iface;
        try {
            iface = b.getInterfaceDescriptor();
        } catch (Throwable t) {
            return;
        }
        if (iface == null || iface.length() == 0) return;
        try {
            Class<?> ic = Class.forName(iface, false, loader);
            Class<?> stub = Class.forName(iface + "$Stub", false, loader);
            for (Method m : ic.getMethods()) {
                if (m.getParameterTypes().length != 0) continue;
                String lower = m.getName().toLowerCase();
                boolean wantGear = lower.contains("gear") || "isreversestatus".equals(lower);
                boolean wantPower = SVC_POWER.equals(svc) && "ispoweroff".equals(lower);
                if (!wantGear && !wantPower) continue;
                Class<?> rt = m.getReturnType();
                if (rt != int.class && rt != boolean.class) {
                    log.add("skip " + svc + "." + m.getName() + " returns " + rt.getName());
                    continue;
                }
                Field f = stub.getDeclaredField("TRANSACTION_" + m.getName());
                f.setAccessible(true);
                Probe p = new Probe(svc, iface, m.getName(), f.getInt(null), rt == boolean.class);
                if (find(svc, m.getName()) == null) {
                    probes.add(p);
                    log.add("found " + p.name() + " (" + rt.getName() + ")");
                }
            }
        } catch (Throwable ignored) {
            // interface class not on classpath
        }
    }

    /** Returns true if Micom reports head-unit power is off. */
    boolean isPowerOff() {
        if (powerOff == null) return false;
        Integer v = call(powerOff);
        return v != null && v == 1;
    }

    /** Human-readable summary of active vehicle signal sources for UI/log. */
    String sourceSummary() {
        return sourceSummary;
    }

    /**
     * Polls once. Updates {@link #lastRaw} with every probe's value.
     * @return 'P', 'R', 'N', 'D', or 0 when uncertain.
     */
    char read() {
        lastRaw.clear();
        for (Probe p : probes) {
            Integer v = call(p);
            if (v != null) lastRaw.put(p.name(), v);
        }
        Integer ps = valueOf(pStatus);
        Integer rv = valueOf(reverse);
        Integer ns = valueOf(nState);
        Integer hp = valueOf(hscanPosition);
        Integer pos = valueOf(position);
        return decide(ps, rv, ns, hp != null ? hp : pos, hp != null);
    }

    /** Pure 4-arg helper preserved for compatibility with existing tests. */
    char decide(Integer ps, Integer rv, Integer ns, Integer pos) {
        return decide(ps, rv, ns, pos, false);
    }

    /**
     * Pure gear decision so host unit tests can verify every combination.
     * Trusted P and R readings always win and also calibrate getGearPosition numbering.
     */
    char decide(Integer ps, Integer rv, Integer ns, Integer pos, boolean posIsHscan) {
        if (ps != null && ps == 1) {
            if (pos != null) pCode = pos;
            return 'P';
        }
        if (rv != null && rv == 1) {
            if (pos != null) rCode = pos;
            return 'R';
        }
        if (ps == null || ps != 0) {
            // If P status is unavailable, allow well-known non-zero HSCAN CAN gear codes (D=5/3, N=6/2, R=7/1)
            if (posIsHscan && pos != null && pos != 0) {
                return decodeCanDefault(pos);
            }
            return 0;
        }
        if (ns != null) return ns == 1 ? 'N' : 'D';
        if (pos != null) {
            char calibrated = decodePosition(pos, pCode, rCode);
            if (calibrated != 0) return calibrated;
            if (posIsHscan) return decodeCanDefault(pos);
        }
        return 0;
    }

    /**
     * Two numberings are common on Hyundai/Kia units: CAN style P0 D5 N6 R7, and P1 R2 N3 D4.
     * Confirmed against the P and R codes observed so far.
     */
    static char decodePosition(int pos, int pCode, int rCode) {
        if (pCode == 0 && rCode == 7) {
            if (pos == 5) return 'D';
            if (pos == 6) return 'N';
        } else if (pCode == 1 && rCode == 2) {
            if (pos == 3) return 'N';
            if (pos == 4) return 'D';
        }
        return 0;
    }

    /** Standard Hyundai/Kia HSCAN getGearPosition mapping (P=0, R=7/1, N=6/2, D=5/3). */
    static char decodeCanDefault(int pos) {
        if (pos == 5 || pos == 3) return 'D';
        if (pos == 6 || pos == 2) return 'N';
        if (pos == 7 || pos == 1) return 'R';
        return 0;
    }

    private String buildSourceSummary() {
        List<String> parts = new ArrayList<String>();
        if (pStatus != null) parts.add("P:system");
        if (reverse != null) parts.add("R:pgs");
        if (nState != null) parts.add("N/D:nState");
        else if (hscanPosition != null) parts.add("N/D:hscan");
        else if (position != null) parts.add("N/D:pos");
        return parts.isEmpty() ? "none" : join(parts, " · ");
    }

    private static String join(List<String> items, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(items.get(i));
        }
        return sb.toString();
    }

    private ClassLoader hscanClassLoader() {
        if (hscanLoader != null) return hscanLoader;
        ClassLoader base = GearReader.class.getClassLoader();
        try {
            Class.forName(IFACE_HSCAN, false, base);
            hscanLoader = base;
            return hscanLoader;
        } catch (Throwable ignored) {
        }
        try {
            File f = new File(JAR_HSCAN);
            if (f.isFile()) {
                hscanLoader = new dalvik.system.PathClassLoader(JAR_HSCAN, base);
                return hscanLoader;
            }
        } catch (Throwable ignored) {
        }
        hscanLoader = base;
        return hscanLoader;
    }

    private Integer valueOf(Probe p) {
        if (p == null) return null;
        return probes.contains(p) ? lastRaw.get(p.name()) : call(p);
    }

    private Probe find(String svc, String method) {
        for (Probe p : probes) if (p.svc.equals(svc) && p.method.equals(method)) return p;
        return null;
    }

    private Probe findByMethod(String method) {
        for (Probe p : probes) if (p.method.equals(method)) return p;
        return null;
    }

    private Probe findNonHscanPosition() {
        for (Probe p : probes) {
            if (!SVC_HSCAN.equals(p.svc) && "getGearPosition".equals(p.method)) return p;
        }
        return null;
    }

    private Probe makeProbe(String svc, String iface, String method, boolean bool, ClassLoader loader) {
        int code = txCode(iface, method, loader);
        return code < 0 ? null : new Probe(svc, iface, method, code, bool);
    }

    private static int txCode(String iface, String method, ClassLoader loader) {
        try {
            Field f = Class.forName(iface + "$Stub", false, loader)
                    .getDeclaredField("TRANSACTION_" + method);
            f.setAccessible(true);
            return f.getInt(null);
        } catch (Throwable t) {
            return -1;
        }
    }

    private static String label(Probe p) {
        return p == null ? "-" : p.name();
    }

    private Integer call(Probe p) {
        IBinder b = binder(p.svc);
        if (b == null) return null;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(p.iface);
            b.transact(p.code, data, reply, 0);
            reply.readException();
            return reply.readInt(); // boolean is marshaled as int 0/1
        } catch (Throwable t) {
            binders.remove(p.svc);
            return null;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private IBinder binder(String svc) {
        IBinder b = binders.get(svc);
        if (b != null && b.isBinderAlive()) return b;
        try {
            Object raw = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, svc);
            if (raw instanceof IBinder) {
                binders.put(svc, (IBinder) raw);
                return (IBinder) raw;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
