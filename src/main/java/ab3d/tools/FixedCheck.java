package ab3d.tools;

import ab3d.engine.Fixed;

/** Checks the engine's arithmetic where plain Java operators would differ. */
public final class FixedCheck {

    private static int failures;

    public static void main(String[] args) {
        eq("divide rounds toward nought", Fixed.divide(-7, 2), -3);
        eq("divide by a negative", Fixed.divide(7, -2), -3);
        eq("divide keeps the dividend", Fixed.divide(0x30005, 1), 5);
        eq("divide by nought", Fixed.divide(0x1fffe, 0), -2);
        eq("divide by the smallest", Fixed.divide(Integer.MIN_VALUE, -1), 0);
        eq("the divisor is a word", Fixed.divide(100, 0x1000a), 10);
        eq("overflow seen", Fixed.overflows(0x30000, 1) ? 1 : 0, 1);
        eq("no overflow", Fixed.overflows(30000, 1) ? 1 : 0, 0);
        eq("mul is signed", Fixed.mul(-32768, 2), -65536);
        eq("mul takes words", Fixed.mul(0x12345678, 1), 0x5678);
        System.out.println(failures == 0 ? "Fixed: all checks passed"
                : "Fixed: " + failures + " FAILED");
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static void eq(String what, int got, int want) {
        if (got != want) {
            failures++;
        }
        System.out.printf("  [%s] %-28s got %d want %d%n",
                got == want ? " OK " : "FAIL", what, got, want);
    }
}
