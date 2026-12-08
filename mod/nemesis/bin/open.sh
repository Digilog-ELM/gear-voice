#!/system/bin/sh
# NEMESIS Manager Launch entry: opens the GearVoice settings screen (MainActivity).
[ "$(getprop sys.boot_completed)" = 1 ] || { echo "Android is still starting; wait a moment"; exit 1; }
case "$(pm path com.mq4.gearvoice 2>/dev/null)" in
    package:*) ;;
    *)
        echo "GearVoice APK is not installed yet; wait a few seconds or apply mods in HMG-API"
        exit 1 ;;
esac
am startservice -n com.mq4.gearvoice/.VoiceService >/dev/null 2>&1
out="$(am start -n com.mq4.gearvoice/.MainActivity 2>&1)" || {
    echo "Failed to open GearVoice settings: $out"
    exit 1
}
case "$out" in
    *Error:*|*Exception*)
        echo "Failed to open GearVoice settings: $out"
        exit 1 ;;
esac
echo "GearVoice settings opened"
exit 0
