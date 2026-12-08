package com.mq4.gearvoice.svc;

import com.mq4.gearvoice.VoicePrefs;

/** Host JVM checks for gear announce rules, gear decoding, and attenuation-only prefs math. */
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
        attenuationNeverAmplifies();
        packAndGearValidation();
        System.out.println("GearVoiceHostTest: " + passed + " passed");
    }

    static void bootGearIsNotSpoken() {
        GearAnnouncer a = new GearAnnouncer();
        eq(0, a.feed('P', 0));
        eq(0, a.feed('P', 700)); // baseline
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
        // Now shift back to P via N and R
        eq(0, a.feed('N', 3000));
        eq(0, a.feed('R', 3150));
        eq(0, a.feed('P', 3300));
        eq(0, a.feed('P', 3800));
        eq('P', a.feed('P', 3900)); // speaks P once
        eq(0, a.feed('P', 5000));   // does not repeat
    }

    static void sameGearFlickerNotRepeated() {
        GearAnnouncer a = base('D');
        eq(0, a.feed('N', 1000)); // brief N, back to D before 600 ms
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
        eq('R', r.decide(0, 1, 1, 9));
        eq(0, r.decide(null, 0, 0, null));
    }

    static void nFromNState() {
        GearReader r = new GearReader();
        eq('N', r.decide(0, 0, 1, null));
        eq('D', r.decide(0, 0, 0, null));
    }

    static void positionNeedsLearnedCodes() {
        GearReader r = new GearReader();
        eq(0, r.decide(0, 0, null, 5)); // non-HSCAN needs learned P/R codes first
        eq('P', r.decide(1, 0, null, 0));
        eq('R', r.decide(0, 1, null, 7));
        eq('D', r.decide(0, 0, null, 5));
        eq('N', r.decide(0, 0, null, 6));

        GearReader q = new GearReader();
        q.decide(1, 0, null, 1);
        q.decide(0, 1, null, 2);
        eq('N', q.decide(0, 0, null, 3));
        eq('D', q.decide(0, 0, null, 4));
    }

    static void hscanFallbackDecodesCanCodes() {
        GearReader r = new GearReader();
        eq('D', r.decide(0, 0, null, 5, true));
        eq('N', r.decide(0, 0, null, 6, true));
        eq('R', r.decide(0, 0, null, 7, true));
        eq('D', r.decide(null, null, null, 5, true));
    }

    static void attenuationNeverAmplifies() {
        eqFloat(0.0f, VoicePrefs.attenuationGain(-50));
        eqFloat(0.0f, VoicePrefs.attenuationGain(0));
        eqFloat(0.5f, VoicePrefs.attenuationGain(50));
        eqFloat(1.0f, VoicePrefs.attenuationGain(100));
        eqFloat(1.0f, VoicePrefs.attenuationGain(300)); // strictly clamped to 1.0f
    }

    static void packAndGearValidation() {
        eq(1, VoicePrefs.clampPack(0));
        eq(1, VoicePrefs.clampPack(1));
        eq(2, VoicePrefs.clampPack(2));
        eq(3, VoicePrefs.clampPack(3));
        eq(3, VoicePrefs.clampPack(9));
        eq('d', VoicePrefs.normalizeGear('D'));
        eq('r', VoicePrefs.normalizeGear('r'));
        eq(0, VoicePrefs.normalizeGear('X'));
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

    private static void eqFloat(float want, float got) {
        if (Math.abs(want - got) > 0.0001f) throw new AssertionError("want " + want + " got " + got);
        passed++;
    }
}
