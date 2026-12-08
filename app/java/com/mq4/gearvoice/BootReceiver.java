package com.mq4.gearvoice;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Ensures VoiceService starts on boot and ACC wake so it stays connected to the root daemon.
 */
public final class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "GearVoice.boot";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? "" : String.valueOf(intent.getAction());
        Log.i(TAG, "onReceive action=" + action);
        try {
            context.startService(new Intent(context, VoiceService.class));
        } catch (Throwable t) {
            Log.w(TAG, "startService failed", t);
        }
    }
}
