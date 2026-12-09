package com.mq4.gearvoice.svc;

import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.os.SystemClock;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Root Dalvik service started by hmgapid for gear-voice (v0.3.0).
 *  - Universal Gen5W gear sensing: combines ISystemService P, real physical R (ReverseLogTail / ISystemService),
 *    com.hkmc.vr.isGearNState, and HSCAN fallback (immune to Rear View Keep-On sticking PGS reverse=1).
 *  - Pushes live STATE and SAY commands to VoiceService over abstract socket @mq4-gear-voice.
 *  - Properly closes accepted LocalSocket FDs on KitKat to avoid EMFILE leaks.
 *  - Never touches any Android or head-unit volume.
 */
public final class GearVoiceDaemon {
    static final String SOCKET_NAME = "mq4-gear-voice";
    static final String APP_SERVICE = "com.mq4.gearvoice/.VoiceService";
    private static final long POLL_MS = 200L;
    private static final long SLEEP_GAP_MS = 30000L;
    private static final String LOG = "/data/local/tmp/gear-voice.log";
    private static final String LOG_OLD = "/data/local/tmp/gear-voice.log.1";
    private static final String SETTINGS = "/data/hmgapi/settings/gear-voice.json";
    private static final long LOG_MAX = 256 * 1024L;

    private static final class Client {
        final LocalSocket sock;
        final OutputStream out;

        Client(LocalSocket sock, OutputStream out) {
            this.sock = sock;
            this.out = out;
        }
    }

    private final File modDir;
    private final GearReader reader = new GearReader();
    private final GearAnnouncer announcer = new GearAnnouncer();
    private final ReverseLogTail reverseTail;
    private final List<Client> clients = new ArrayList<Client>();
    private final Map<String, Integer> loggedRaw = new HashMap<String, Integer>();
    private volatile String lastStateLine = "STATE ?|?|init\n";

    public static void main(String[] args) {
        String dir = System.getenv("HMGAPI_MOD_DIR");
        new GearVoiceDaemon(dir == null || dir.trim().isEmpty() ? null : new File(dir)).run();
    }

    private GearVoiceDaemon(File modDir) {
        this.modDir = modDir;
        this.reverseTail = new ReverseLogTail(new ReverseLogTail.Listener() {
            @Override
            public void onReverseEvent(boolean reverse) {
                log("real_rev " + (reverse ? "1" : "0"));
            }
        });
    }

    private void run() {
        log("started v0.3.0 (fd=" + openFdCount() + ")");
        waitForBoot();
        startServer();
        reverseTail.start();
        for (String line : reader.discover()) log(line);
        updateState('?', '?');
        startApp(null);

        char lastGear = 0;
        char lastConfirmed = 0;
        String lastSource = reader.sourceSummary();
        boolean wasPowerOff = false;
        long lastLoop = SystemClock.elapsedRealtime();

        while (true) {
            try {
                long now = SystemClock.elapsedRealtime();
                if (now - lastLoop > SLEEP_GAP_MS) {
                    log("wake after " + (now - lastLoop) / 1000 + "s: new baseline");
                    announcer.reset();
                    lastConfirmed = 0;
                }
                lastLoop = now;

                boolean pwrOff = false;
                try {
                    pwrOff = reader.isPowerOff();
                } catch (Throwable ignored) {
                }
                if (pwrOff) {
                    if (!wasPowerOff) {
                        log("power off detected: reset baseline");
                        announcer.reset();
                        lastConfirmed = 0;
                        updateState('?', '?');
                    }
                    wasPowerOff = true;
                    SystemClock.sleep(500L);
                    continue;
                } else if (wasPowerOff) {
                    log("power on detected: waiting for baseline gear");
                    wasPowerOff = false;
                }

                char gear = 0;
                try {
                    gear = reader.read(reverseTail.currentReverseInt());
                } catch (Throwable t) {
                    log("read failed: " + t);
                }
                logRawChanges();

                char say = announcer.feed(gear, now);
                char confirmed = announcer.confirmedGear();
                String curSource = reader.sourceSummary();

                if (gear != lastGear || confirmed != lastConfirmed || !curSource.equals(lastSource)) {
                    if (gear != lastGear) {
                        log("gear " + (gear == 0 ? "?" : String.valueOf(gear)));
                    }
                    lastGear = gear;
                    lastConfirmed = confirmed;
                    lastSource = curSource;
                    updateState(gear == 0 ? '?' : gear, confirmed == 0 ? '?' : confirmed);
                }

                if (say != 0 && isEnabled()) {
                    log("say " + say);
                    sendSay(say);
                }
            } catch (Throwable t) {
                log("loop error: " + t);
            }
            SystemClock.sleep(POLL_MS);
        }
    }

    private boolean isEnabled() {
        if (modDir != null && new File(modDir, ".disabled").isFile()) return false;
        File f = new File(SETTINGS);
        if (!f.isFile() || f.length() > 65536L) return true;
        try {
            return new JSONObject(readAll(f)).optBoolean("enabled", true);
        } catch (Throwable t) {
            return true;
        }
    }

    // ---- IPC with app ----

    private void updateState(char raw, char confirmed) {
        String line = "STATE " + raw + "|" + confirmed + "|" + reader.sourceSummary() + "\n";
        lastStateLine = line;
        broadcast(line.getBytes());
    }

    private void sendSay(char gear) {
        byte[] line = ("SAY " + Character.toLowerCase(gear) + "\n").getBytes();
        boolean sent = broadcast(line);
        if (!sent) {
            startApp(String.valueOf(Character.toLowerCase(gear)));
        }
    }

    private boolean broadcast(byte[] line) {
        boolean sent = false;
        synchronized (clients) {
            for (int i = clients.size() - 1; i >= 0; i--) {
                Client c = clients.get(i);
                try {
                    c.out.write(line);
                    c.out.flush();
                    sent = true;
                } catch (Throwable t) {
                    clients.remove(i);
                    closeAccepted(c.sock);
                }
            }
        }
        return sent;
    }

    private void startServer() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                while (true) {
                    LocalServerSocket server = null;
                    try {
                        server = new LocalServerSocket(SOCKET_NAME);
                        while (true) {
                            LocalSocket s = server.accept();
                            try {
                                OutputStream out = s.getOutputStream();
                                out.write(lastStateLine.getBytes("UTF-8"));
                                out.flush();
                                synchronized (clients) {
                                    while (clients.size() >= 4) {
                                        Client old = clients.remove(0);
                                        closeAccepted(old.sock);
                                    }
                                    clients.add(new Client(s, out));
                                }
                                log("app connected (fd=" + openFdCount() + ")");
                            } catch (Throwable t) {
                                closeAccepted(s);
                            }
                        }
                    } catch (Throwable e) {
                        log("socket error: " + e);
                        try {
                            if (server != null) server.close();
                        } catch (Throwable ignored) {
                        }
                        SystemClock.sleep(1000L);
                    }
                }
            }
        }, "gear-voice-ipc");
        t.setDaemon(true);
        t.start();
    }

    static void closeAccepted(LocalSocket sock) {
        if (sock == null) return;
        FileDescriptor fd = null;
        try {
            fd = sock.getFileDescriptor();
        } catch (Throwable ignored) {
        }
        try {
            sock.close();
        } catch (Throwable ignored) {
        }
        if (fd != null && fd.valid()) {
            try {
                Object os = Class.forName("libcore.io.Libcore").getField("os").get(null);
                os.getClass().getMethod("close", FileDescriptor.class).invoke(os, fd);
            } catch (Throwable ignored) {
            }
        }
    }

    static int openFdCount() {
        String[] fds = new File("/proc/self/fd").list();
        return fds == null ? -1 : fds.length;
    }

    private void startApp(String say) {
        List<String> cmd = new ArrayList<String>();
        cmd.add("/system/bin/am");
        cmd.add("startservice");
        cmd.add("-n");
        cmd.add(APP_SERVICE);
        if (say != null) {
            cmd.add("--es");
            cmd.add("say");
            cmd.add(say);
        }
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            p.getInputStream().close();
            p.waitFor();
        } catch (Throwable t) {
            log("am startservice failed: " + t);
        }
    }

    private static void waitForBoot() {
        for (int i = 0; i < 600; i++) {
            try {
                Class<?> sp = Class.forName("android.os.SystemProperties");
                Object v = sp.getMethod("get", String.class).invoke(null, "sys.boot_completed");
                if ("1".equals(v)) return;
            } catch (Throwable t) {
                return;
            }
            SystemClock.sleep(1000L);
        }
    }

    // ---- log ----

    private void logRawChanges() {
        for (Map.Entry<String, Integer> e : reader.lastRaw.entrySet()) {
            Integer old = loggedRaw.get(e.getKey());
            if (old == null || !old.equals(e.getValue())) {
                loggedRaw.put(e.getKey(), e.getValue());
                log("raw " + e.getKey() + "=" + e.getValue());
            }
        }
    }

    private static synchronized void log(String msg) {
        System.out.println("[GearVoice] " + msg);
        try {
            File f = new File(LOG);
            if (f.isFile() && f.length() >= LOG_MAX) {
                File old = new File(LOG_OLD);
                if (old.exists()) old.delete();
                f.renameTo(old);
            }
            FileOutputStream out = new FileOutputStream(f, true);
            try {
                String ts = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
                out.write((ts + " " + msg + "\n").getBytes("UTF-8"));
            } finally {
                out.close();
            }
        } catch (Throwable ignored) {
        }
    }

    private static String readAll(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            in.close();
        }
    }
}
