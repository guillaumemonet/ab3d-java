package ab3d.engine;

import ab3d.data.BuiltTables;
import ab3d.data.GameData;

import java.io.IOException;

/**
 * {@code Doleftend} and {@code screendivide}, transcribed from
 * source/wallroutine3.chipmem.
 *
 * Between them they turn one strip into a list of per-column records. Doleftend
 * converts each of the strip's six quantities from a left/right pair into a
 * 16.16 start and step; screendivide then walks the columns, advancing all six
 * accumulators together and writing one record per column that lands inside the
 * clip bounds.
 *
 * The step divisor comes from {@code iterfile}, a table of 512 entries giving,
 * for a span of that width, how many iterations to run and how far to shift. The
 * counts are always a power of two at least as large as the span -- 95 columns
 * gets 128 steps and a shift of 7 -- so the shift divides exactly and no
 * rounding creeps into the interpolation.
 */
public final class ScreenDivide {

    /** Quantities interpolated across a strip, in the order the record holds them. */
    public static final int COLUMN = 0, TEX_COLUMN = 1, DEPTH = 2,
            TOP = 3, BOTTOM = 4, BRIGHT = 5;

    /** One emitted column: the integer column plus five 16.16 accumulators. */
    public final int[] columnAt;
    public final int[] texColumnAt;
    public final int[] depthAt;
    public final int[] topAt;
    public final int[] bottomAt;
    public final int[] brightAt;
    /** How many columns the last run emitted. */
    public int count;

    /** {@code itertab}: iterations and shift, indexed by span width. */
    private final short[] iters;
    private final short[] shift;

    private final EngineState s;

    public ScreenDivide(EngineState state, GameData game) throws IOException {
        this.s = state;
        int n = BuiltTables.ITERATIONS;
        this.iters = new short[n];
        this.shift = new short[n];
        for (int i = 0; i < n; i++) {
            iters[i] = (short) BuiltTables.iterMask(i);
            shift[i] = (short) BuiltTables.iterShift(i);
        }
        int cap = EngineState.VIEW_COLUMNS + 2;
        this.columnAt = new int[cap];
        this.texColumnAt = new int[cap];
        this.depthAt = new int[cap];
        this.topAt = new int[cap];
        this.bottomAt = new int[cap];
        this.brightAt = new int[cap];
    }

    /**
     * Runs both routines for one strip.
     *
     * @return false when the strip has no width, the case {@code Doleftend}
     *         returns on straight away
     */
    public boolean run(CalcAndDraw.Strip st) {
        count = 0;

        int span = (short) (st.rightColumn - st.leftColumn);
        if (span < 0) {
            return false;
        }
        span = Math.min(span, iters.length - 1);
        int shiftBy = shift[span];

        // a 16.16 start and step for each quantity
        int col = st.leftColumn << 16;
        int colStep = stepOf(st.leftColumn, st.rightColumn, shiftBy);
        int tex = st.leftTexColumn << 16;
        int texStep = stepOf(st.leftTexColumn, st.rightTexColumn, shiftBy);
        int depth = st.leftDepth << 16;
        int depthStep = stepOf(st.leftDepth, st.rightDepth, shiftBy);
        int top = st.leftTop << 16;
        int topStep = stepOf(st.leftTop, st.rightTop, shiftBy);
        int bottom = st.leftBottom << 16;
        int bottomStep = stepOf(st.leftBottom, st.rightBottom, shiftBy);
        // Gouraud: the brightness is doubled before being scaled
        int bright = st.leftBright * 2 << 16;
        int brightStep = (short) (st.rightBright - st.leftBright) * 2 << 16 >> shiftBy;

        // several steps may land in one column: only the first of them counts
        int lastColumn = s.leftClip - 1;
        for (int i = iters[span]; i >= 0; i--) {
            int column = col >> 16;
            if (column > lastColumn) {
                if (column >= s.rightClip || count >= columnAt.length) {
                    break;
                }
                lastColumn = column;
                columnAt[count] = column;
                texColumnAt[count] = tex;
                depthAt[count] = depth;
                topAt[count] = top;
                bottomAt[count] = bottom;
                brightAt[count] = bright;
                count++;
            }
            col += colStep;
            tex += texStep;
            depth += depthStep;
            top += topStep;
            bottom += bottomStep;
            bright += brightStep;
        }
        return true;
    }

    /** The 16.16 step that gets from one end to the other in {@code 1 << shiftBy}. */
    private static int stepOf(int left, int right, int shiftBy) {
        return (short) (right - left) << 16 >> shiftBy;
    }

    /** Integer part of a 16.16 accumulator. */
    public static int whole(int fixed) {
        return fixed >> 16;
    }
}
