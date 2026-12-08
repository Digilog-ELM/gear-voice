package com.mq4.gearvoice;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persistent settings for GearVoice v0.2.0:
 *  - Master ON/OFF
 *  - Per-gear (P/R/N/D) ON/OFF
 *  - Per-gear (P/R/N/D) voice pack selection (1, 2, or 3)
 *  - App-only attenuation volume (0..100%, NEVER amplifies and NEVER changes system/head-unit volume)
 */
public final class VoicePrefs {
    private static final String PREFS_NAME = "mq4_gear_voice_prefs";
    private static final String KEY_MASTER = "master_enabled";
    private static final String KEY_VOLUME = "volume_percent";
    public static final int PACK_COUNT = 3;

    private final SharedPreferences sp;

    public VoicePrefs(Context ctx) {
        this.sp = ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public boolean isMasterEnabled() {
        return sp.getBoolean(KEY_MASTER, true);
    }

    public void setMasterEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_MASTER, enabled).apply();
    }

    public boolean isGearEnabled(char gear) {
        char g = normalizeGear(gear);
        if (g == 0) return false;
        return sp.getBoolean("gear_enabled_" + g, true);
    }

    public void setGearEnabled(char gear, boolean enabled) {
        char g = normalizeGear(gear);
        if (g == 0) return;
        sp.edit().putBoolean("gear_enabled_" + g, enabled).apply();
    }

    /** Returns 1, 2, or 3. */
    public int getGearPack(char gear) {
        char g = normalizeGear(gear);
        if (g == 0) return 1;
        return clampPack(sp.getInt("gear_pack_" + g, 1));
    }

    public void setGearPack(char gear, int pack) {
        char g = normalizeGear(gear);
        if (g == 0) return;
        sp.edit().putInt("gear_pack_" + g, clampPack(pack)).apply();
    }

    /** Returns 0..100 (attenuation only: 100 = 1.0x normalized PCM, lower = quieter). */
    public int getVolumePercent() {
        return clampPercent(sp.getInt(KEY_VOLUME, 100));
    }

    public void setVolumePercent(int percent) {
        sp.edit().putInt(KEY_VOLUME, clampPercent(percent)).apply();
    }

    /** Pure attenuation gain in [0.0f, 1.0f]. Never exceeds 1.0f. */
    public static float attenuationGain(int percent) {
        return clampPercent(percent) / 100.0f;
    }

    public static int clampPercent(int percent) {
        if (percent < 0) return 0;
        if (percent > 100) return 100;
        return percent;
    }

    public static int clampPack(int pack) {
        if (pack < 1) return 1;
        if (pack > PACK_COUNT) return PACK_COUNT;
        return pack;
    }

    public static char normalizeGear(char gear) {
        char g = Character.toLowerCase(gear);
        if (g == 'p' || g == 'r' || g == 'n' || g == 'd') return g;
        return 0;
    }
}
