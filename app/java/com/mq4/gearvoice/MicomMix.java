package com.mq4.gearvoice;

import android.content.Context;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * Head-unit "mix" output via com.hkmc.media.MicomAudioManager.
 * Safety rules strictly enforced:
 *  - NEVER reads or modifies Android/head-unit system, notification, media, or navi volumes.
 *  - Always clears any stale stream with endAudio(streamType) BEFORE startAudio(streamType) so a previous
 *    crash or restart never leaves an open mix stream that causes loud AV jumps.
 *  - Closes the mix channel cleanly after playback finishes.
 */
final class MicomMix {
    static final int STREAM = 5; // AudioManager.STREAM_NOTIFICATION (mix audio bus on Gen5W)
    private static final String TAG = "GearVoice.mix";

    private final Context app;
    private Object micom;
    private int streamType = -1;

    MicomMix(Context ctx) {
        this.app = ctx.getApplicationContext();
    }

    /** @return "" when the mix stream is running, otherwise a short error reason. */
    String open() {
        try {
            if (micom == null) {
                micom = Class.forName("com.hkmc.media.MicomAudioManager")
                        .getConstructor(Context.class).newInstance(app);
            }
        } catch (Throwable t) {
            Log.w(TAG, "MicomAudioManager unavailable", t);
            return "Micom 오디오 없음";
        }
        Object st = call(micom, "createStreamType", new Class<?>[]{String.class, int.class, int.class},
                app.getPackageName(), 4, 1000);
        if (!(st instanceof Integer) || (Integer) st < 0) {
            Log.e(TAG, "createStreamType failed: " + st);
            return "믹스 채널 생성 실패";
        }
        streamType = (Integer) st;
        // Clear any leftover mix stream before opening so AV volume never spikes after crash/update.
        call(micom, "endAudio", new Class<?>[]{int.class}, streamType);
        tune();
        call(micom, "setStreamTypeVolumeGroup", new Class<?>[]{int.class, int.class}, streamType, 39);
        Object started = call(micom, "startAudio", new Class<?>[]{int.class}, streamType);
        tune();
        call(micom, "hideVolumeDisplay", new Class<?>[]{boolean.class}, true);
        Log.i(TAG, "mix stream=" + streamType + " started=" + started);
        return Boolean.TRUE.equals(started) ? "" : "믹스 채널 시작 실패";
    }

    boolean isOpen() {
        return streamType >= 0;
    }

    void close() {
        if (micom != null && streamType >= 0) {
            call(micom, "endAudio", new Class<?>[]{int.class}, streamType);
        }
        streamType = -1;
    }

    // position=all speakers(6), priority=same as main(3), keep main audio unmuted
    private void tune() {
        Object p = call(micom, "getStreamTypeParameter", new Class<?>[]{int.class}, streamType);
        if (p == null) {
            Log.w(TAG, "no stream parameter");
            return;
        }
        call(p, "setSoundPosition", new Class<?>[]{int.class}, 6);
        call(p, "setSoundPriority", new Class<?>[]{int.class}, 3);
        call(p, "setMuteMain", new Class<?>[]{boolean.class}, false);
        call(p, "setForcedAVUnmute", new Class<?>[]{boolean.class}, true);
        call(micom, "setStreamTypeParameter", new Class<?>[]{int.class, p.getClass()}, streamType, p);
    }

    private static Object call(Object target, String name, Class<?>[] types, Object... args) {
        try {
            Method m = target.getClass().getMethod(name, types);
            return m.invoke(target, args);
        } catch (Throwable t) {
            Log.w(TAG, name, t);
            return null;
        }
    }
}
