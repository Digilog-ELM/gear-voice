package com.mq4.gearvoice;

import android.app.Notification;
import android.app.Service;
import android.content.Intent;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.Map;

/**
 * Plays normalized prerecorded PCM voice clips (assets/voice/pack{1..8}/{p,r,n,d}.pcm, 22,050 Hz mono s16le)
 * over the Micom mix channel (v0.4.0):
 *  - Runs as a foreground service so KitKat LMK does not silently kill it in the background.
 *  - Receives live STATE and SAY lines from the root daemon over abstract socket @mq4-gear-voice.
 *  - Never touches any Android or head-unit volume; app slider only attenuates gain in [0.0f, 1.0f].
 *  - Opens MicomMix per announcement/preview (with 80 ms settle + 1 retry on busy bus) and closes 700 ms after end.
 */
public final class VoiceService extends Service {
    static final int RATE = 22050;
    private static final int NOTIF_ID = 4201;
    private static final String TAG = "GearVoice";
    private static final String SOCKET_NAME = "mq4-gear-voice";
    private static final long MIX_SETTLE_MS = 80L;
    private static final long CLOSE_AFTER_MS = 700L;

    public interface StateListener {
        void onDaemonStateChanged();
    }

    public final class LocalBinder extends Binder {
        public VoiceService getService() {
            return VoiceService.this;
        }
    }

    private final IBinder binder = new LocalBinder();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, byte[]> clips = new HashMap<String, byte[]>();
    private VoicePrefs prefs;
    private MicomMix mix;
    private AudioTrack track;
    private Runnable pendingStart;
    private volatile boolean alive = true;

    private volatile boolean daemonConnected = false;
    private volatile char rawGear = '?';
    private volatile char confirmedGear = '?';
    private volatile String signalSource = "";
    private volatile String lastMixStatus = "";
    private volatile StateListener stateListener;

    private final Runnable closeMix = new Runnable() {
        @Override
        public void run() {
            cancelPendingStart();
            stopTrack();
            mix.close();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = new VoicePrefs(this);
        mix = new MicomMix(this);
        try {
            boolean ko = UiLang.isKorean();
            Notification n = new Notification.Builder(this)
                    .setContentTitle(UiLang.appTitle(ko))
                    .setContentText(UiLang.notifText(ko))
                    .setSmallIcon(R.drawable.ic_gear_voice)
                    .build();
            startForeground(NOTIF_ID, n);
        } catch (Throwable t) {
            Log.w(TAG, "startForeground failed", t);
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                listen();
            }
        }, "gear-voice-listen");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String say = intent.getStringExtra("say");
            if (say != null && say.length() > 0) {
                onDaemonSay(say.charAt(0));
            }
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        alive = false;
        main.removeCallbacks(closeMix);
        closeMix.run();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    public void setStateListener(StateListener l) {
        stateListener = l;
    }

    public boolean isDaemonConnected() {
        return daemonConnected;
    }

    public char getRawGear() {
        return rawGear;
    }

    public char getConfirmedGear() {
        return confirmedGear;
    }

    public String getSignalSource() {
        return signalSource;
    }

    public String getLastMixStatus() {
        return lastMixStatus;
    }

    /** Called by MainActivity when user picks a voice pack button: plays preview immediately. */
    public void preview(final char gear, final int pack) {
        final char g = VoicePrefs.normalizeGear(gear);
        if (g == 0) return;
        final int p = VoicePrefs.clampPack(pack);
        main.post(new Runnable() {
            @Override
            public void run() {
                playClip(p, g);
            }
        });
    }

    private void onDaemonSay(char gearChar) {
        final char g = VoicePrefs.normalizeGear(gearChar);
        if (g == 0) return;
        if (!prefs.isMasterEnabled() || !prefs.isGearEnabled(g)) {
            Log.i(TAG, "skip say " + g + " (disabled in app prefs)");
            return;
        }
        final int pack = prefs.getGearPack(g);
        main.post(new Runnable() {
            @Override
            public void run() {
                playClip(pack, g);
            }
        });
    }

    /** Background thread: stays connected to root daemon over @mq4-gear-voice. */
    private void listen() {
        while (alive) {
            LocalSocket s = new LocalSocket();
            try {
                s.connect(new LocalSocketAddress(SOCKET_NAME, LocalSocketAddress.Namespace.ABSTRACT));
                daemonConnected = true;
                notifyUi();
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
                String line;
                while (alive && (line = in.readLine()) != null) {
                    if (line.startsWith("SAY ")) {
                        String rest = line.substring(4).trim();
                        if (rest.length() > 0) {
                            onDaemonSay(rest.charAt(0));
                        }
                    } else if (line.startsWith("STATE ")) {
                        parseState(line.substring(6).trim());
                    }
                }
            } catch (Throwable t) {
                // daemon not ready yet or restarted
            } finally {
                daemonConnected = false;
                notifyUi();
                try {
                    s.close();
                } catch (Throwable ignored) {
                }
            }
            try {
                Thread.sleep(2000L);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void parseState(String payload) {
        String[] parts = payload.split("\\|", 3);
        if (parts.length >= 1 && parts[0].length() > 0) rawGear = parts[0].charAt(0);
        if (parts.length >= 2 && parts[1].length() > 0) confirmedGear = parts[1].charAt(0);
        if (parts.length >= 3 && parts[2].length() > 0) signalSource = parts[2];
        notifyUi();
    }

    private void notifyUi() {
        final StateListener l = stateListener;
        if (l != null) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    l.onDaemonStateChanged();
                }
            });
        }
    }

    /** Main thread only. Interrupts any clip currently playing. */
    private void playClip(final int pack, final char gear) {
        final byte[] pcm = loadClip(pack, gear);
        if (pcm == null || pcm.length < 2) return;
        main.removeCallbacks(closeMix);
        cancelPendingStart();
        stopTrack();

        boolean newlyOpened = false;
        if (!mix.isOpen()) {
            newlyOpened = true;
            String err = mix.open();
            if (err.length() > 0) {
                Log.w(TAG, "mix first open failed: " + err + " (retrying once)");
                mix.close();
                err = mix.open();
            }
            lastMixStatus = err;
            if (err.length() > 0) {
                Log.w(TAG, "mix: " + err + " (playing anyway)");
            }
        }

        final long delayMs = newlyOpened ? MIX_SETTLE_MS : 0L;
        final Runnable startTask = new Runnable() {
            @Override
            public void run() {
                pendingStart = null;
                float gain = VoicePrefs.attenuationGain(prefs.getVolumePercent());
                try {
                    AudioTrack t = new AudioTrack(
                            MicomMix.STREAM,
                            RATE,
                            AudioFormat.CHANNEL_OUT_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                            pcm.length,
                            AudioTrack.MODE_STATIC);
                    t.setStereoVolume(gain, gain);
                    t.write(pcm, 0, pcm.length);
                    t.play();
                    track = t;
                    Log.i(TAG, "play pack" + pack + "/" + gear + ".pcm vol=" + prefs.getVolumePercent() + "%");
                } catch (Throwable e) {
                    Log.e(TAG, "play pack" + pack + "/" + gear, e);
                }
                long ms = (pcm.length / 2L) * 1000L / RATE;
                main.postDelayed(closeMix, ms + CLOSE_AFTER_MS);
            }
        };

        if (delayMs > 0L) {
            pendingStart = startTask;
            main.postDelayed(startTask, delayMs);
        } else {
            startTask.run();
        }
    }

    private void cancelPendingStart() {
        if (pendingStart != null) {
            main.removeCallbacks(pendingStart);
            pendingStart = null;
        }
    }

    private void stopTrack() {
        if (track == null) return;
        try {
            track.stop();
        } catch (Throwable ignored) {
        }
        try {
            track.release();
        } catch (Throwable ignored) {
        }
        track = null;
    }

    private byte[] loadClip(int pack, char gear) {
        String key = "pack" + pack + "/" + gear + ".pcm";
        byte[] cached = clips.get(key);
        if (cached != null) return cached;
        try {
            InputStream in = getAssets().open("voice/" + key);
            try {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                cached = bos.toByteArray();
            } finally {
                in.close();
            }
            clips.put(key, cached);
            return cached;
        } catch (Throwable t) {
            Log.e(TAG, "loadClip " + key, t);
            return null;
        }
    }
}
