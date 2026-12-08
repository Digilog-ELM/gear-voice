package com.mq4.gearvoice.svc;

/**
 * Decides when a gear change should be spoken. Pure logic so host unit tests can verify every edge case.
 *  - The first settled gear after boot / wake / daemon restart is remembered as baseline and never spoken.
 *  - The MQ4 shift dial sweeps through R and N between P and D, so a gear must remain steady for STABLE_MS (600 ms)
 *    before being confirmed; intermediate gears passed along the way are ignored.
 *  - Only transitions to a different settled gear are spoken (once). Returning to a previous gear after another
 *    gear settled (e.g. P -> D [speak D] -> P [speak P]) speaks once because the settled gear changed.
 *  - Brief glitches back to the same settled gear (e.g. D -> N for 200 ms -> D) are NOT spoken again.
 *  - Unknown readings (0) are ignored without resetting the settled gear.
 */
final class GearAnnouncer {
    static final long STABLE_MS = 600L;

    private char spoken = 0;     // last confirmed/spoken gear (or initial baseline gear)
    private char candidate = 0;
    private long candidateSince = 0L;

    /** @param gear 'P', 'R', 'N', 'D', or 0 when unknown. @return the gear to speak now, or 0. */
    char feed(char gear, long nowMs) {
        if (gear != 'P' && gear != 'R' && gear != 'N' && gear != 'D') return 0;
        if (gear != candidate) {
            candidate = gear;
            candidateSince = nowMs;
        }
        if (nowMs - candidateSince < STABLE_MS) return 0;
        if (spoken == 0) {
            spoken = gear; // baseline: do not talk on boot/wake
            return 0;
        }
        if (gear == spoken) return 0;
        spoken = gear;
        return gear;
    }

    /** Returns the currently confirmed/settled gear, or 0 if not yet settled. */
    char confirmedGear() {
        return spoken;
    }

    /** Forget baseline, e.g. after head-unit sleep or power-off: the next stable gear becomes a new baseline. */
    void reset() {
        spoken = 0;
        candidate = 0;
        candidateSince = 0L;
    }
}
