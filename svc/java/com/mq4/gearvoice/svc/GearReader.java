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
 * Universal Hyundai/Kia/Genesis Gen5W gear reader (root Binder daemon, v0.3.0):
 *  - P: com.hkmc.micom.system (ISystemService.getGearPStatus)
 *  - R (true physical reverse, immune to Rear View Keep-On):
 *      1) ISystemService reverse getter if present
 *      2) Real-time MicomAudioService onReverseStatus (from ReverseLogTail)
 *      3) Fallback to IPgsService.isReverseStatus ONLY when neither (1) nor (2) is available,
 *         with automatic suppression as soon as N (isGearNState=1) is seen so sticky Rear View
 *         Keep-On never blocks N/D announcements.
 *  - N / D:
 *      1) com.hkmc.vr.isGearNState (preferred; avoids spamming unused PgsService.isGearNState)
 *      2) tm_hscan_service.getGearPosition / Micom getGearPosition with multi-scheme support
 *         (P0/D5/N6/R7, P1/R2/N3/D4, P0/R1/N2/D3).
 */
final class GearReader {
    private static final String SVC_SYSTEM = "com.hkmc.micom.system";
    private static final String IFACE_SYSTEM = "com.hkmc.micom.ISystemService";
    private static final String SVC_PGS = "com.hkmc.micom.pgs";
    private static final String IFACE_PGS = "com.hkmc.pgs.IPgsService";
    private static final String SVC_VR = "com.hkmc.vr";
    private static final String SVC_HSCAN = "tm_hscan_service";
    private static final String IFACE_HSCAN = "com.hkmc.telematics.hscan.tm_interface.ITM_HSCANService";
    private static final String JAR_HSCAN = "/system/framework/com.hkmc.ext.hcan.jar";
    private static final String SVC_POWER = "com.hkmc.micom.power";

    /** A no-argument int/boolean Binder method whose name mentions gear/reverse/power. */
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
    private final List<Probe> allFound = new ArrayList<Probe>();
    private final List<Probe> activeProbes = new ArrayList<Probe>();
    private ClassLoader hscanLoader;
    private Probe pStatus, sysReverse, pgsReverse, nState, position, hscanPosition, powerOff;

    // Raw getGearPosition codes learned from trusted P and R readings
    private int pCode = Integer.MIN_VALUE, rCode = Integer.MIN_VALUE;
    // Suppresses sticky PGS isReverseStatus=1 after N is entered (Rear View Keep-On guard)
    private boolean pgsRevSuppressed = false;
    private boolean sawEventReverse = false;
    private String sourceSummary = "init";

    /** Raw values of active probes from the most recent poll (for daemon log). */
    final Map<String, Integer> lastRaw = new HashMap<String, Integer>();

    /** Finds gear, reverse, and power methods on HKMC Binder services. Returns log lines. */
    List<String> discover() {
        List<String> log = new ArrayList<String>();
        String[] names;
        try {
            names = (String[]) Class.forName("android.os.ServiceManager").getMethod("listServices").invoke(null);
        } catch (Throwable t) {
            names = new String[]{SVC_SYSTEM, SVC_PGS, SVC_VR, SVC_HSCAN, SVC_POWER};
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

        // Prefer any reverse method directly on ISystemService if available
        sysReverse = findReverseOn(SVC_SYSTEM);

        pgsReverse = find(SVC_PGS, "isReverseStatus");
        if (pgsReverse == null) pgsReverse = makeProbe(SVC_PGS, IFACE_PGS, "isReverseStatus", true, GearReader.class.getClassLoader());

        // Strongly prefer com.hkmc.vr.isGearNState (PgsService.isGearNState always returns false & spams logcat)
        nState = find(SVC_VR, "isGearNState");
        if (nState == null) {
            for (Probe p : allFound) {
                if ("isGearNState".equals(p.method) && !SVC_PGS.equals(p.svc)) {
                    nState = p;
                    break;
                }
            }
        }
        if (nState == null) {
            nState = find(SVC_PGS, "isGearNState");
        }

        hscanPosition = find(SVC_HSCAN, "getGearPosition");
        if (hscanPosition == null) {
            hscanPosition = makeProbe(SVC_HSCAN, IFACE_HSCAN, "getGearPosition", false, hscanClassLoader());
            if (hscanPosition != null) {
                allFound.add(hscanPosition);
                log.add("added direct " + hscanPosition.name() + " (int)");
            }
        }
        position = findNonHscanPosition();
        powerOff = find(SVC_POWER, "isPowerOff");

        // Poll only the selected active probes (avoids 5Hz PgsService.isGearNState logcat spam)
        activeProbes.clear();
        addUnique(activeProbes, pStatus);
        addUnique(activeProbes, sysReverse);
        addUnique(activeProbes, pgsReverse);
        addUnique(activeProbes, nState);
        addUnique(activeProbes, hscanPosition);
        addUnique(activeProbes, position);

        sourceSummary = buildSourceSummary();
        log.add("use P=" + label(pStatus)
                + " sysR=" + label(sysReverse)
                + " pgsR=" + label(pgsReverse)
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
                boolean wantGear = lower.contains("gear")
                        || "isreversestatus".equals(lower)
                        || (SVC_SYSTEM.equals(svc) && lower.contains("reverse"));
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
                    allFound.add(p);
                    log.add("found " + p.name() + " (" + rt.getName() + ")");
                }
            }
        } catch (Throwable ignored) {
            // interface class not on classpath
        }
    }

    boolean isPowerOff() {
        if (powerOff == null) return false;
        Integer v = call(powerOff);
        return v != null && v == 1;
    }

    String sourceSummary() {
        return sourceSummary;
    }

    /**
     * Polls active Binder probes once.
     * @param eventReverse 1/0 from ReverseLogTail (MicomAudioService onReverseStatus), or null if not yet seen.
     * @return 'P', 'R', 'N', 'D', or 0 when uncertain.
     */
    char read(Integer eventReverse) {
        if (eventReverse != null && !sawEventReverse) {
            sawEventReverse = true;
            sourceSummary = buildSourceSummary();
        }
        lastRaw.clear();
        for (Probe p : activeProbes) {
            Integer v = call(p);
            if (v != null) lastRaw.put(p.name(), v);
        }
        Integer ps = valueOf(pStatus);
        Integer sr = valueOf(sysReverse);
        Integer realRev = sr != null ? sr : eventReverse;
        Integer pr = valueOf(pgsReverse);
        Integer ns = valueOf(nState);
        Integer hp = valueOf(hscanPosition);
        Integer pos = valueOf(position);
        return decide(ps, realRev, pr, ns, hp != null ? hp : pos, hp != null);
    }

    /** Convenience overload without real-time reverse event (for host tests). */
    char decide(Integer ps, Integer rv, Integer ns, Integer pos) {
        return decide(ps, null, rv, ns, pos, false);
    }

    /** Convenience 5-arg overload (for host tests). */
    char decide(Integer ps, Integer rv, Integer ns, Integer pos, boolean posIsHscan) {
        return decide(ps, null, rv, ns, pos, posIsHscan);
    }

    /**
     * Pure universal gear decision logic.
     *
     * @param ps         ISystemService.getGearPStatus (1=P, 0=not P, 2=init/unknown)
     * @param realRev    True physical reverse status (1=R, 0=not R, null=unavailable)
     * @param pgsRev     IPgsService.isReverseStatus (may stay 1 during Rear View Keep-On!)
     * @param ns         com.hkmc.vr.isGearNState (1=N, 0=not N, null=unavailable)
     * @param pos        getGearPosition raw code
     * @param posIsHscan true if pos came from tm_hscan_service
     */
    char decide(Integer ps, Integer realRev, Integer pgsRev, Integer ns, Integer pos, boolean posIsHscan) {
        // 1. P always wins and clears any suppressed PGS reverse latch
        if (ps != null && ps == 1) {
            pgsRevSuppressed = false;
            if (pos != null) pCode = pos;
            return 'P';
        }

        // Reset PGS latch whenever PGS itself drops back to 0
        if (pgsRev != null && pgsRev == 0) {
            pgsRevSuppressed = false;
        }

        // 2. True physical reverse (ISystemService or MicomAudioService onReverseStatus)
        if (realRev != null) {
            if (realRev == 1) {
                if (pos != null) rCode = pos;
                return 'R';
            }
            // realRev == 0 explicitly proves car is NOT in R, even if pgsRev is stuck at 1!
        } else {
            // 3. Fallback when only PGS reverse is available:
            //    If VR reports N (ns == 1), car has definitely left R -> suppress sticky pgsRev=1.
            if (ns != null && ns == 1) {
                pgsRevSuppressed = true;
                if (ps != null && ps == 0) return 'N';
            }
            if (pgsRev != null && pgsRev == 1 && !pgsRevSuppressed) {
                if (pos != null) rCode = pos;
                return 'R';
            }
        }

        // 4. Not P and not R -> resolve N vs D
        if (ps == null || ps != 0) {
            // P status unknown (e.g. boot value 2): allow non-zero HSCAN gear code only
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
     * Common Hyundai/Kia getGearPosition numberings calibrated by observed P and R codes:
     *  - CAN standard: P=0, D=5 (S/M=8,9), N=6, R=7
     *  - Sequential A: P=1, R=2, N=3, D=4
     *  - Sequential B: P=0, R=1, N=2, D=3
     */
    static char decodePosition(int pos, int pCode, int rCode) {
        if (pCode == 0 && rCode == 7) {
            if (pos == 5 || pos == 8 || pos == 9) return 'D';
            if (pos == 6) return 'N';
        } else if (pCode == 1 && rCode == 2) {
            if (pos == 3) return 'N';
            if (pos == 4) return 'D';
        } else if (pCode == 0 && rCode == 1) {
            if (pos == 2) return 'N';
            if (pos == 3) return 'D';
        }
        return 0;
    }

    /** Standard Hyundai/Kia HSCAN getGearPosition mapping (P=0, R=7/1, N=6/2, D=5/3/8/9). */
    static char decodeCanDefault(int pos) {
        if (pos == 5 || pos == 3 || pos == 8 || pos == 9) return 'D';
        if (pos == 6 || pos == 2) return 'N';
        if (pos == 7 || pos == 1) return 'R';
        return 0;
    }

    private String buildSourceSummary() {
        List<String> parts = new ArrayList<String>();
        if (pStatus != null) parts.add("P:system");
        if (sysReverse != null) parts.add("R:system");
        else if (sawEventReverse) parts.add("R:micom-ev");
        else if (pgsReverse != null) parts.add("R:pgs");
        if (nState != null) parts.add("N/D:" + (SVC_VR.equals(nState.svc) ? "vr" : "nState"));
        else if (hscanPosition != null) parts.add("N/D:hscan");
        else if (position != null) parts.add("N/D:pos");
        return parts.isEmpty() ? "none" : join(parts, " · ");
    }

    private static void addUnique(List<Probe> list, Probe p) {
        if (p != null && !list.contains(p)) list.add(p);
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
        return activeProbes.contains(p) ? lastRaw.get(p.name()) : call(p);
    }

    private Probe find(String svc, String method) {
        for (Probe p : allFound) if (p.svc.equals(svc) && p.method.equals(method)) return p;
        return null;
    }

    private Probe findReverseOn(String svc) {
        for (Probe p : allFound) {
            if (p.svc.equals(svc) && p.method.toLowerCase().contains("reverse")) return p;
        }
        return null;
    }

    private Probe findNonHscanPosition() {
        for (Probe p : allFound) {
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
            return reply.readInt();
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
