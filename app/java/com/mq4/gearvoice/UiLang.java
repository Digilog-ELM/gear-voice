package com.mq4.gearvoice;

import java.lang.reflect.Method;
import java.util.Locale;

/**
 * Automatic Korean / English UI language helper for Hyundai/Kia/Genesis Gen5W head units.
 * Checks Gen5W's live `persist.sys.language` property first, then falls back to Android's default Locale.
 */
public final class UiLang {
    private static final String[] PACK_NAMES_KO = {
            "Girl KO (child1)",
            "Girl KO (child2)",
            "Girl KO (사투리)",
            "Male KO (standard)",
            "Female KO (standard)",
            "Female ENG",
            "Male ENG",
            "Robotics"
    };

    private static final String[] PACK_NAMES_EN = {
            "Girl KO (child1)",
            "Girl KO (child2)",
            "Girl KO (Dialect)",
            "Male KO (standard)",
            "Female KO (standard)",
            "Female ENG",
            "Male ENG",
            "Robotics"
    };

    private static final String[] GEAR_NAMES_KO = {"드라이브", "후진", "중립", "파킹"};
    private static final String[] GEAR_NAMES_EN = {"Drive", "Reverse", "Neutral", "Park"};

    private UiLang() {
    }

    /** Live check on head unit: true for Korean AVN, false for English/other AVNs. */
    public static boolean isKorean() {
        String prop = readSysProp("persist.sys.language");
        String loc = "";
        try {
            Locale def = Locale.getDefault();
            if (def != null && def.getLanguage() != null) loc = def.getLanguage();
        } catch (Throwable ignored) {
        }
        return isKoreanCode(prop, loc);
    }

    /** Pure-Java decision helper (host-testable). */
    public static boolean isKoreanCode(String sysPropLang, String localeLang) {
        if (sysPropLang != null) {
            String p = sysPropLang.trim().toLowerCase(Locale.US);
            if (p.length() > 0) {
                return p.startsWith("ko");
            }
        }
        if (localeLang != null) {
            String l = localeLang.trim().toLowerCase(Locale.US);
            if (l.length() > 0) {
                return l.startsWith("ko");
            }
        }
        return false;
    }

    public static String packName(int pack1Based, boolean ko) {
        int idx = VoicePrefs.clampPack(pack1Based) - 1;
        return ko ? PACK_NAMES_KO[idx] : PACK_NAMES_EN[idx];
    }

    public static String packLabelWithNum(int pack1Based, boolean ko) {
        int p = VoicePrefs.clampPack(pack1Based);
        return p + ". " + packName(p, ko);
    }

    public static String gearName(int gearIdx, boolean ko) {
        if (gearIdx < 0 || gearIdx >= 4) return "";
        return ko ? GEAR_NAMES_KO[gearIdx] : GEAR_NAMES_EN[gearIdx];
    }

    public static String appTitle(boolean ko) {
        return ko ? "기어 음성 안내" : "GearVoice";
    }

    public static String headerSub(boolean ko) {
        return ko
                ? "8개 음성팩 기어별 개별 선택 · 차량 시스템 볼륨 미변경"
                : "8 voice packs per gear · Never modifies car volume";
    }

    public static String masterOn(boolean ko) {
        return ko ? "전체 안내 ON" : "Master ON";
    }

    public static String masterOff(boolean ko) {
        return ko ? "전체 안내 OFF" : "Master OFF";
    }

    public static String close(boolean ko) {
        return ko ? "닫기" : "Close";
    }

    public static String playBtn(boolean ko) {
        return ko ? "▶ 듣기" : "▶ Play";
    }

    public static String on(boolean ko) {
        return ko ? "켜짐" : "ON";
    }

    public static String off(boolean ko) {
        return ko ? "꺼짐" : "OFF";
    }

    public static String editGearHeader(String gearCode, String gearName, boolean ko) {
        return ko
                ? gearCode + " (" + gearName + ") 음성팩 선택"
                : "Voice Pack for " + gearCode + " (" + gearName + ")";
    }

    public static String applyAllBtn(boolean ko) {
        return ko ? "P·R·N·D 전체 적용" : "Apply to All Gears";
    }

    public static String appliedAllStatus(String packLabel, boolean ko) {
        return ko
                ? "전체 기어(P·R·N·D)에 '" + packLabel + "' 적용됨"
                : "Applied '" + packLabel + "' to all gears (P·R·N·D)";
    }

    public static String previewPlaying(String gearCode, String gearName, String packLabel, boolean ko) {
        return ko
                ? "▶ " + gearCode + " (" + gearName + ") · " + packLabel + " 미리듣기"
                : "▶ Preview: " + gearCode + " (" + gearName + ") · " + packLabel;
    }

    public static String defaultStatus(boolean ko) {
        return ko
                ? "기어 카드 클릭=선택 · ▶ 듣기=미리듣기 · 최종 기어 0.6초 유지 시 1회 안내"
                : "Tap gear=Select · ▶ Play=Preview · Speaks once after 0.6s hold";
    }

    public static String volumeTitle(boolean ko) {
        return ko ? "앱 음성 크기 (감쇠 전용)" : "App Volume (Attenuation Only)";
    }

    public static String volumeLabel(int pct, boolean ko) {
        if (pct == 100) return ko ? "100% (원본)" : "100% (Full)";
        return pct + "%";
    }

    public static String volumeNote(boolean ko) {
        return ko
                ? "※ 차량 시스템·알림·내비 볼륨은 절대 변경하지 않습니다."
                : "* Never modifies car system, notification, or navigation volumes.";
    }

    public static String connConnecting(boolean ko) {
        return ko ? "서비스 연결 중" : "Connecting";
    }

    public static String connConnected(boolean ko) {
        return ko ? "데몬 연결됨" : "Connected";
    }

    public static String connWaiting(boolean ko) {
        return ko ? "데몬 대기 중" : "Waiting";
    }

    public static String gearLabelPrefix(boolean ko) {
        return ko ? "현재 기어" : "Gear";
    }

    public static String signalPrefix(boolean ko) {
        return ko ? "신호: " : "Signal: ";
    }

    public static String waitingSignal(boolean ko) {
        return ko ? "신호 대기 중" : "Waiting";
    }

    public static String notifText(boolean ko) {
        return ko ? "기어 변경 감지 대기 중" : "Listening for gear shifts";
    }

    private static String readSysProp(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method get = sp.getMethod("get", String.class, String.class);
            Object v = get.invoke(null, key, "");
            return v == null ? "" : v.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }
}
