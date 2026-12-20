package curta.model;

/**
 * How each number wheel moves during one crank turn. The stepped drums first turn every wheel by its
 * own digit of the amount ("direct step"); then the tens-carries run from the units upward, each
 * wheel receiving its carry a moment after the one below it.
 *
 * <p>Progress is the crank position in the turn, 0..1.
 */
public final class WheelMotion {

    public static final double DIRECT_START = 0.20;
    public static final double DIRECT_END = 0.66;
    public static final double CARRY_START = 0.68;
    public static final double CARRY_STEP = 0.014;
    public static final double CARRY_LENGTH = 0.07;

    private final int[] from;
    private final int[] add;
    private final int[] carry;
    private final int direction;

    private WheelMotion(int digits, int direction) {
        this.from = new int[digits + 1];
        this.add = new int[digits + 1];
        this.carry = new int[digits + 1];
        this.direction = direction;
    }

    /**
     * @param direction +1 for an additive turn, -1 for a subtractive one
     */
    public static WheelMotion of(long before, long after, int digits, long modulus, int direction) {
        if (direction != 1 && direction != -1) {
            throw new IllegalArgumentException("direction must be +1 or -1");
        }
        WheelMotion m = new WheelMotion(digits, direction);
        long amount = direction > 0 ? Math.floorMod(after - before, modulus) : Math.floorMod(before - after, modulus);
        for (int p = 1; p <= digits; p++) {
            long q = CurtaMachine.pow10(p - 1);
            int f = (int) (before / q % 10);
            int a = (int) (amount / q % 10);
            int t = (int) (after / q % 10);
            int mid = Math.floorMod(f + direction * a, 10);
            m.from[p] = f;
            m.add[p] = a;
            m.carry[p] = Math.floorMod((t - mid) * direction, 10);
        }
        return m;
    }

    public boolean hasCarry(int place) {
        return carry[place] != 0;
    }

    public int directSteps(int place) {
        return add[place];
    }

    /** Number of wheels that receive a carry during the turn. */
    public int carries() {
        int n = 0;
        for (int p = 1; p < carry.length; p++) {
            n += carry[p];
        }
        return n;
    }

    /** Crank progress at which the carry into {@code place} starts. */
    public static double carryStart(int place) {
        return CARRY_START + CARRY_STEP * (place - 1);
    }

    /** Fractional wheel value at the given crank progress (may lie outside 0..10; take it modulo 10). */
    public double value(int place, double progress) {
        double direct = smooth((progress - DIRECT_START) / (DIRECT_END - DIRECT_START));
        double c = smooth((progress - carryStart(place)) / CARRY_LENGTH);
        return from[place] + direction * (add[place] * direct + carry[place] * c);
    }

    private static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }
}
