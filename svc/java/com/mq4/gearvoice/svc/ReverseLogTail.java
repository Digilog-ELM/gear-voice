package com.mq4.gearvoice.svc;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * Lightweight KitKat logcat tail for the true physical reverse gear event emitted by SystemService
 * to MicomAudioService:
 *   "D/MicomAudioService(  581): onReverseStatus : true"
 *   "D/MicomAudioService(  581): onReverseStatus : false"
 *
 * Unlike IPgsService.isReverseStatus() — which stays true while Rear View Keep-On keeps the backup
 * camera displayed after shifting R -> N -> D — MicomAudioService's onReverseStatus reflects the
 * actual physical R gear transition within ~10 ms on Hyundai/Kia/Genesis Gen5W head units.
 */
final class ReverseLogTail {
    interface Listener {
        void onReverseEvent(boolean reverse);
    }

    private final Listener listener;
    private volatile boolean running = true;
    private volatile Boolean reverseState = null;
    private Thread thread;

    ReverseLogTail(Listener listener) {
        this.listener = listener;
    }

    synchronized void start() {
        if (thread != null) return;
        running = true;
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (running) {
                    Process p = null;
                    try {
                        p = Runtime.getRuntime().exec(new String[]{
                                "logcat", "-v", "brief", "-s", "MicomAudioService:D"
                        });
                        BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
                        String line;
                        while (running && (line = r.readLine()) != null) {
                            Boolean parsed = parseLine(line);
                            if (parsed != null) {
                                Boolean prev = reverseState;
                                reverseState = parsed;
                                if (prev == null || !prev.equals(parsed)) {
                                    if (listener != null) listener.onReverseEvent(parsed.booleanValue());
                                }
                            }
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        if (p != null) {
                            try {
                                p.destroy();
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                    if (!running) break;
                    try {
                        Thread.sleep(3000L);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
        }, "gear-voice-revlog");
        thread.setDaemon(true);
        thread.start();
    }

    /** Returns 1 (true), 0 (false), or null if no MicomAudioService onReverseStatus event was seen yet. */
    Integer currentReverseInt() {
        Boolean b = reverseState;
        if (b == null) return null;
        return b.booleanValue() ? Integer.valueOf(1) : Integer.valueOf(0);
    }

    /** Pure parser so host unit tests can verify real-car log lines. */
    static Boolean parseLine(String line) {
        if (line == null) return null;
        if (!line.contains("MicomAudioService")) return null;
        int idx = line.indexOf("onReverseStatus");
        if (idx < 0) return null;
        String tail = line.substring(idx + "onReverseStatus".length()).toLowerCase();
        // Exclude unrelated lines and match ": true" / ": false"
        int colon = tail.indexOf(':');
        if (colon < 0) return null;
        String val = tail.substring(colon + 1).trim();
        if (val.startsWith("true")) return Boolean.TRUE;
        if (val.startsWith("false")) return Boolean.FALSE;
        return null;
    }
}
