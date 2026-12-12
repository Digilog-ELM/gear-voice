package com.mq4.gearvoice.svc;

import com.mq4.gearvoice.VoicePrefs;

/** Host JVM checks for gear announce rules, universal Gen5W decoding, Rear View Keep-On fix, and volume safety. */
public final class GearVoiceHostTest {
    private static int passed;

    public static void main(String[] args) {
        bootGearIsNotSpoken();
        dialSweepSpeaksOnlyLastGear();
        returnToPreviousGearSpeaksOnce();
        sameGearFlickerNotRepeated();
        unknownReadingsIgnored();
        resetMakesNewBaseline();
        pAndRWin();
        nFromNState();
        positionNeedsLearnedCodes();
        hscanFallbackDecodesCanCodes();
        palisadeRearViewKeepOnFullCycle();
        pgsFallbackSuppressedWhenNSeen();
        reverseLogTailParsing();
        attenuationNeverAmplifies();
        packAndGearValidation();
        localeDetectionAndDefaultPacks();
        System.out.println("GearVoiceHostTest: " + passed + " passed");
    }

    static void bootGearIsNotSpoken() {
        GearAnnouncer a = new GearAnnouncer();
        eq(0, a.feed('P', 0));
        eq(0, a.feed('P', 700));
        eq('P', a.confirmedGear());
        eq(0, a.feed('P', 5000));
    }

    static void dialSweepSpeaksOnlyLastGear() {
        GearAnnouncer a = base('P');
        eq(0, a.feed('R', 1000));
        eq(0, a.feed('N', 1200));
        eq(0, a.feed('D', 1400));
        eq(0, a.feed('D', 1900));
        eq('D', a.feed('D', 2000));
        eq('D', a.confirmedGear());
        eq(0, a.feed('D', 2200));
    }

    static void returnToPreviousGearSpeaksOnce() {
        GearAnnouncer a = base('P');
        eq(0, a.feed('D', 1000));
        eq('D', a.feed('D', 1600));
        eq(0, a.feed('N', 3000));
        eq(0, a.feed('R', 3150));
        eq(0, a.feed('P', 3300));
        eq(0, a.feed('P', 3800));
        eq('P', a.feed('P', 3900));
        eq(0, a.feed('P', 5000));
    }

    static void sameGearFlickerNotRepeated() {
        GearAnnouncer a = base('D');
        eq(0, a.feed('N', 1000));
        eq(0, a.feed('D', 1300));
        eq(0, a.feed('D', 2500));
    }

    static void unknownReadingsIgnored() {
        GearAnnouncer a = base('P');
        eq(0, a.feed('R', 1000));
        eq(0, a.feed((char) 0, 1300));
        eq('R', a.feed('R', 1600));
    }

    static void resetMakesNewBaseline() {
        GearAnnouncer a = base('D');
        a.reset();
        eq(0, a.confirmedGear());
        eq(0, a.feed('P', 10000));
        eq(0, a.feed('P', 10700));
        eq('P', a.confirmedGear());
        eq(0, a.feed('P', 12000));
    }

    static void pAndRWin() {
        GearReader r = new GearReader();
        eq('P', r.decide(1, 1, 1, 9));
        eq('R', r.decide(0, 1, 0, 9));
        eq(0, r.decide(null, 0, 0, null));
    }

    static void nFromNState() {
        GearReader r = new GearReader();
        eq('N', r.decide(0, 0, 1, null));
        eq('D', r.decide(0, 0, 0, null));
    }

    static void positionNeedsLearnedCodes() {
        GearReader r = new GearReader();
        eq(0, r.decide(0, 0, null, 5));
        eq('P', r.decide(1, 0, null, 0));
        eq('R', r.decide(0, 1, null, 7));
        eq('D', r.decide(0, 0, null, 5));
        eq('D', r.decide(0, 0, null, 8)); // sport/manual mode treated as D
        eq('N', r.decide(0, 0, null, 6));

        GearReader q = new GearReader();
        q.decide(1, 0, null, 1);
        q.decide(0, 1, null, 2);
        eq('N', q.decide(0, 0, null, 3));
        eq('D', q.decide(0, 0, null, 4));

        GearReader s = new GearReader();
        s.decide(1, 0, null, 0);
        s.decide(0, 1, null, 1);
        eq('N', s.decide(0, 0, null, 2));
        eq('D', s.decide(0, 0, null, 3));
    }

    static void hscanFallbackDecodesCanCodes() {
        GearReader r = new GearReader();
        eq('D', r.decide(0, 0, null, 5, true));
        eq('N', r.decide(0, 0, null, 6, true));
        eq('R', r.decide(0, 0, null, 7, true));
        eq('D', r.decide(null, null, null, 5, true));
    }

    /**
     * Exact reproduction of the real Palisade LX2PE log (16:42:59 -> 16:43:29):
     * P -> R -> N -> D -> N -> D -> R -> P while PgsService.isReverseStatus stays 1 the entire time
     * due to Rear View Keep-On, and MicomAudioService onReverseStatus reports true physical R.
     */
    static void palisadeRearViewKeepOnFullCycle() {
        GearReader r = new GearReader();
        GearAnnouncer a = base('P');
        // P -> R (realRev=1, pgsRev=1, ns=0)
        eq('R', r.decide(0, 1, 1, 0, 0, true));
        eq(0, a.feed('R', 1000));
        eq('R', a.feed('R', 1600));
        // R -> N (realRev=0, pgsRev STILL 1!, ns=1)
        eq('N', r.decide(0, 0, 1, 1, 0, true));
        eq(0, a.feed('N', 3000));
        eq('N', a.feed('N', 3600));
        // N -> D (realRev=0, pgsRev STILL 1!, ns=0)
        eq('D', r.decide(0, 0, 1, 0, 0, true));
        eq(0, a.feed('D', 5000));
        eq('D', a.feed('D', 5600));
        // D -> N -> D -> R (realRev=1 again while pgsRev NEVER left 1!)
        eq('N', r.decide(0, 0, 1, 1, 0, true));
        eq('D', r.decide(0, 0, 1, 0, 0, true));
        eq('R', r.decide(0, 1, 1, 0, 0, true));
        eq(0, a.feed('R', 8000));
        eq('R', a.feed('R', 8600));
        // R -> P (ps=1, realRev=0, pgsRev=0)
        eq('P', r.decide(1, 0, 0, 0, 0, true));
        eq(0, a.feed('P', 10000));
        eq('P', a.feed('P', 10600));
    }

    /**
     * Fallback guard when realRev is unavailable (null) and only PgsService.isReverseStatus exists:
     * entering N (ns=1) suppresses sticky pgsRev=1 so subsequent N and D still announce cleanly.
     */
    static void pgsFallbackSuppressedWhenNSeen() {
        GearReader r = new GearReader();
        eq('P', r.decide(1, null, 0, 0, 0, true));
        eq('R', r.decide(0, null, 1, 0, 0, true));
        // Shift R -> N while pgsRev remains stuck at 1
        eq('N', r.decide(0, null, 1, 1, 0, true));
        // Shift N -> D while pgsRev is still stuck at 1 -> MUST be D, not R!
        eq('D', r.decide(0, null, 1, 0, 0, true));
        // Shift to P -> clears latch; later new R entry works again
        eq('P', r.decide(1, null, 0, 0, 0, true));
        eq('R', r.decide(0, null, 1, 0, 0, true));
    }

    static void reverseLogTailParsing() {
        eqObj(Boolean.TRUE, ReverseLogTail.parseLine("D/MicomAudioService(  581): onReverseStatus : true"));
        eqObj(Boolean.FALSE, ReverseLogTail.parseLine("D/MicomAudioService(  581): onReverseStatus : false"));
        eqObj(null, ReverseLogTail.parseLine("D/PgsService(  581): onReverseStatus() isReverseStatus : true"));
        eqObj(null, ReverseLogTail.parseLine("D/SystemService(  581): onReverseStatus before :com.hkmc.micom.MicomAudioService$12@41ddbc10"));
    }

    static void attenuationNeverAmplifies() {
        eqFloat(0.0f, VoicePrefs.attenuationGain(-50));
        eqFloat(0.0f, VoicePrefs.attenuationGain(0));
        eqFloat(0.5f, VoicePrefs.attenuationGain(50));
        eqFloat(1.0f, VoicePrefs.attenuationGain(100));
        eqFloat(1.0f, VoicePrefs.attenuationGain(300));
    }

    static void packAndGearValidation() {
        eq(8, VoicePrefs.PACK_COUNT);
        eq(1, VoicePrefs.clampPack(0));
        eq(1, VoicePrefs.clampPack(1));
        eq(4, VoicePrefs.clampPack(4));
        eq(8, VoicePrefs.clampPack(8));
        eq(8, VoicePrefs.clampPack(99));
        eq('d', VoicePrefs.normalizeGear('D'));
        eq('r', VoicePrefs.normalizeGear('r'));
        eq(0, VoicePrefs.normalizeGear('X'));
    }

    static void localeDetectionAndDefaultPacks() {
        // persist.sys.language takes precedence over Locale
        eqObj(Boolean.TRUE, com.mq4.gearvoice.UiLang.isKoreanCode("ko", "en"));
        eqObj(Boolean.TRUE, com.mq4.gearvoice.UiLang.isKoreanCode("ko_KR", "en_US"));
        eqObj(Boolean.FALSE, com.mq4.gearvoice.UiLang.isKoreanCode("en", "ko"));
        eqObj(Boolean.FALSE, com.mq4.gearvoice.UiLang.isKoreanCode("en_US", "ko_KR"));
        // Fallback to Locale when system property is empty
        eqObj(Boolean.TRUE, com.mq4.gearvoice.UiLang.isKoreanCode("", "ko"));
        eqObj(Boolean.FALSE, com.mq4.gearvoice.UiLang.isKoreanCode("", "en"));
        eqObj(Boolean.FALSE, com.mq4.gearvoice.UiLang.isKoreanCode(null, null));
        // Initial default voice pack per language (1=Girl KO, 6=Female ENG)
        eq(1, VoicePrefs.getDefaultPack(true));
        eq(6, VoicePrefs.getDefaultPack(false));
        // Pack 3 localized name check
        eqObj("Girl KO (사투리)", com.mq4.gearvoice.UiLang.packName(3, true));
        eqObj("Girl KO (Dialect)", com.mq4.gearvoice.UiLang.packName(3, false));
        eqObj("Robotics", com.mq4.gearvoice.UiLang.packName(8, false));
    }

    private static GearAnnouncer base(char g) {
        GearAnnouncer a = new GearAnnouncer();
        a.feed(g, 0);
        a.feed(g, 700);
        return a;
    }

    private static void eq(int want, int got) {
        if (want != got) throw new AssertionError("want " + want + " got " + got);
        passed++;
    }

    private static void eqObj(Object want, Object got) {
        if (want == null ? got != null : !want.equals(got)) {
            throw new AssertionError("want " + want + " got " + got);
        }
        passed++;
    }

    private static void eqFloat(float want, float got) {
        if (Math.abs(want - got) > 0.0001f) throw new AssertionError("want " + want + " got " + got);
        passed++;
    }
}
