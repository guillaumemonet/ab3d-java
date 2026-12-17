package ab3d.engine;

/**
 * The two pieces of integer arithmetic plain Java operators do not give.
 *
 * The engine works in sixteen-bit quantities -- positions, depths, columns,
 * brightnesses -- and in thirty-two-bit products of them. Where a value wraps
 * at sixteen bits the code says so with a {@code (short)} cast, and a 16.16
 * number is taken apart with {@code >> 16}. Multiplying and dividing need a
 * word more than that, and these are used wherever the operands can be wider
 * than they should or the quotient can be.
 */
public final class Fixed {

    private Fixed() {
    }

    /** The product of the low sixteen bits of each operand, signed. */
    public static int mul(int a, int b) {
        return (short) a * (short) b;
    }

    /**
     * A sixteen-bit quotient, rounded toward zero.
     *
     * A quotient that does not fit, or a divisor of nought, gives back the low
     * sixteen bits of the dividend. That is not a sensible answer and it is not
     * meant to be: it is what the original game goes on with in that case, so
     * a surface very close to the eye is drawn where the original draws it.
     */
    public static int divide(int dividend, int divisor) {
        int d = (short) divisor;
        if (d == 0) {
            return (short) dividend;
        }
        int quotient = dividend / d;
        return quotient == (short) quotient ? quotient : (short) dividend;
    }

    /** Whether {@link #divide} would have to give up on the quotient. */
    public static boolean overflows(int dividend, int divisor) {
        int d = (short) divisor;
        if (d == 0) {
            return true;
        }
        int quotient = dividend / d;
        return quotient != (short) quotient;
    }
}
