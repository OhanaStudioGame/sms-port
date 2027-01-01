package org.smsunified.mobile;

final class MotorFeel {
    static final int KEEP = -1;
    private static final float RISE = .45f, FALL = .22f, STEP = .13f;
    private static final long SPACING = 30, REFRESH = 700;

    private final boolean amplitudes;
    private float strength, applied;
    private long changed;

    MotorFeel(boolean amplitudes) {
        this.amplitudes = amplitudes;
    }

    int step(float share, long now) {
        share = Math.max(0, Math.min(1, share));
        strength += (share - strength) * (share > strength ? RISE : FALL);
        if (share == 0 && strength < .12f) strength = 0;
        float wanted = strength;
        if (!amplitudes) wanted = strength > (applied > 0 ? .25f : .4f) ? 1 : 0;
        if (wanted == 0) {
            if (applied == 0) return KEEP;
            applied = 0;
            changed = now;
            return 0;
        }
        boolean starts = applied == 0;
        boolean moved = Math.abs(wanted - applied) >= STEP && now - changed >= SPACING;
        if (!starts && !moved && now - changed < REFRESH) return KEEP;
        applied = wanted;
        changed = now;
        return Math.max(1, Math.round(wanted * 255));
    }
}
