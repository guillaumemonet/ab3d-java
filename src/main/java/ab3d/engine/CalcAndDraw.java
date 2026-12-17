package ab3d.engine;

/**
 * {@code CalcAndDraw}, transcribed from source/wallroutine3.chipmem.
 *
 * Takes the point list {@link WallSubdivide} produced and turns consecutive
 * pairs into screen strips: each pair gives a left and a right column, the
 * texture column at each end, the depth at each end, and the top and bottom rows
 * the wall occupies there. Every one of those rows is a plain division of a
 * world height by the depth, which is where the perspective comes from.
 *
 * Two details are kept because they are the original's, not because they look
 * deliberate: the routine skips leading points that are behind the viewer and
 * gives up entirely if it never finds two in front, and the bottom row of a
 * strip's right edge is biased by 41 where the top uses 40. That extra row
 * carries over into the next strip's left edge.
 */
public final class CalcAndDraw {

    /** {@code maxscrdiv}: how far the strip rasteriser may subdivide again. */
    public static final int MAX_SCR_DIV = 8;
    /** The bias the brightness carries through the buffer and back out. */
    private static final int BRIGHT_BIAS = 300;

    /** One piece of wall, straight in screen space, for the rasteriser. */
    public static final class Strip {
        public int leftColumn, rightColumn;
        public int leftTexColumn, rightTexColumn;
        public int leftDepth, rightDepth;
        public int leftTop, rightTop;
        public int leftBottom, rightBottom;
        public int leftBright, rightBright;

        @Override
        public String toString() {
            return String.format("cols %d..%d rows %d..%d/%d..%d depth %d..%d u %d..%d",
                    leftColumn, rightColumn, leftTop, leftBottom,
                    rightTop, rightBottom, leftDepth, rightDepth,
                    leftTexColumn, rightTexColumn);
        }
    }

    private final EngineState s;

    /** Strips the last run produced, in left-to-right order. */
    public final java.util.List<Strip> strips = new java.util.ArrayList<>();
    /** Strips rejected because they fell wholly outside the clip bounds. */
    public int offLeft, offRight;

    public CalcAndDraw(EngineState state) {
        this.s = state;
    }

    /**
     * @param pts        the subdivided wall
     * @param topOfWall  world Y of the wall top, already relative to the eye
     * @param botOfWall  world Y of the wall bottom
     * @param multCount  {@code multcount}, how many points the walk may consume
     */
    public void run(WallSubdivide pts, int topOfWall, int botOfWall, int multCount) {
        strips.clear();
        offLeft = 0;
        offRight = 0;

        // the first point in front of the viewer
        int left = 0;
        while (left < pts.count && pts.depth[left] <= 0) {
            left++;
            if (left > multCount) {
                return;
            }
        }
        if (left >= pts.count) {
            return;
        }

        int leftDepth = pts.depth[left];
        int leftColumn = columnOf(pts.x[left], leftDepth);
        int leftTop = rowOf(topOfWall, leftDepth, EngineState.CENTRE_Y);
        int leftBottom = rowOf(botOfWall, leftDepth, EngineState.CENTRE_Y);

        // each following point closes one strip and opens the next
        int last = Math.min(pts.count - 1, multCount + 1);
        for (int right = left + 1; right <= last; left = right++) {
            int rightDepth = pts.depth[right];
            if (rightDepth <= 0) {
                return;
            }
            int rightColumn = columnOf(pts.x[right], rightDepth);
            int rightTop = rowOf(topOfWall, rightDepth, EngineState.CENTRE_Y);
            // the bottom of the right edge is biased one row further down
            int rightBottom = rowOf(botOfWall, rightDepth, EngineState.CENTRE_Y + 1);

            if (rightColumn < s.leftClip) {
                offLeft++;
            } else if (leftColumn >= s.rightClip) {
                offRight++;
                return;                  // and so is everything after it
            } else {
                Strip st = new Strip();
                st.leftColumn = leftColumn;
                st.rightColumn = rightColumn;
                st.leftTexColumn = pts.column(left);
                st.rightTexColumn = pts.column(right);
                st.leftDepth = leftDepth;
                st.rightDepth = rightDepth;
                st.leftTop = leftTop;
                st.rightTop = rightTop;
                st.leftBottom = leftBottom;
                st.rightBottom = rightBottom;
                st.leftBright = brightOf(pts, left);
                st.rightBright = brightOf(pts, right);
                strips.add(st);
            }

            leftColumn = rightColumn;
            leftDepth = rightDepth;
            leftTop = rightTop;
            leftBottom = rightBottom;
        }
    }

    /**
     * A point's brightness with the bias taken off: the low byte only, signed.
     *
     * The subdivision averages column and brightness as one number, so an odd
     * column sum drops its low bit into bit fifteen of the brightness, and
     * keeping the byte is what throws that away. Keeping the whole word turned
     * the Gouraud ramp into a sweep of the whole shade table every few columns
     * -- walls seen at a slant came out as a comb of black and bright stripes.
     */
    private static int brightOf(WallSubdivide pts, int i) {
        return (byte) (pts.bright(i) - BRIGHT_BIAS);
    }

    private static int columnOf(int x, int depth) {
        return (short) (Fixed.divide(x, depth) + EngineState.CENTRE_X);
    }

    /** A world height projected to a screen row. */
    private static int rowOf(int worldY, int depth, int centre) {
        return (short) (Fixed.divide(worldY, depth) + centre);
    }
}
