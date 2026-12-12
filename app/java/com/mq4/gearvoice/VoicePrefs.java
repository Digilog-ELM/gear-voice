package com.mq4.gearvoice;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persistent settings for GearVoice v0.4.0:
 *  - Master ON/OFF
 *  - Per-gear (P/R/N/D) ON/OFF
 *  - Per-gear (P/R/N/D) voice pack selection (1..8)
 *  - Locale-aware initial default pack (1 = Girl KO on Korean AVN, 6 = Female ENG on English AVN)
 *  - App-only attenuation volume (0..100%, NEVER amplifies and NEVER changes system/head-unit volume)
 */
public final class VoicePrefs {
    private static final String PREFS_NAME = "mq4_gear_voice_prefs";
    private static final String KEY_MASTER = "master_enabled";
    private static final String KEY_VOLUME = "volume_percent";
    public static final int PACK_COUNT = 8;
    public static final int DEFAULT_PACK_KO = 1;
    public static final int DEFAULT_PACK_EN = 6;

    private final SharedPreferences sp;
    private final int defaultPack;

    public VoicePrefs(Context ctx) {
        this.sp = ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.defaultPack = getDefaultPack(UiLang.isKorean());
    }

    public static int getDefaultPack(boolean isKorean) {
        return isKorean ? DEFAULT_PACK_KO : DEFAULT_PACK_EN;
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

    /** Returns 1..PACK_COUNT. */
    public int getGearPack(char gear) {
        char g = normalizeGear(gear);
        if (g == 0) return defaultPack;
        return clampPack(sp.getInt("gear_pack_" + g, defaultPack));
    }

    public void setGearPack(char gear, int pack) {
        char g = normalizeGear(gear);
        if (g == 0) return;
        sp.edit().putInt("gear_pack_" + g, clampPack(pack)).apply();
    }

    /** Assigns the same voice pack to all four gears (P/R/N/D). */
    public void setAllGearPacks(int pack) {
        int p = clampPack(pack);
        sp.edit()
                .putInt("gear_pack_p", p)
                .putInt("gear_pack_r", p)
                .putInt("gear_pack_n", p)
                .putInt("gear_pack_d", p)
                .apply();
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
