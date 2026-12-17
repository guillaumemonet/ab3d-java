package ab3d.engine;

import ab3d.data.BinReader;

/**
 * {@code itsawalldraw}, transcribed from source/wallroutine3.chipmem.
 *
 * The routine reads a 28-byte record, decides whether the wall can be seen at
 * all, and only then hands it to the subdivision that rasterises it. The
 * decisions are the interesting part and they come in a fixed order:
 *
 * <ol>
 *   <li>a wall whose top is not above its bottom faces away;</li>
 *   <li>with either end behind the viewer, the routine works out where the wall
 *       crosses and compares that against the projected column of the other end,
 *       which is what rejects a wall seen from its back face;</li>
 *   <li>with both ends in front, it rejects anything wholly off one side, and
 *       anything whose left column is not left of its right column.</li>
 * </ol>
 *
 * Brightness comes from the per-point table, biased by 300 and by the record's
 * own {@code wallbrightoff}.
 */
public final class WallDraw {

    /** {@code max3ddiv}: how many times the subdivision may halve a wall. */
    public static final int MAX_3D_DIV = 5;
    /** The bias added to every point brightness. */
    private static final int BRIGHT_BIAS = 300;
    /** The rightmost column a wall may start at. */
    private static final int LAST_COLUMN = 95;

    /** What the routine decided, and the parameters it would pass on. */
    public static final class Wall {
        public int pointA, pointB;
        public int leftEnd, rightEnd;
        public int fromTile;        // the record's tile, scaled by 16
        public int totalYoff;
        public int textureIndex;
        public int valAnd, valShift, horAnd;
        public int topOfWall, botOfWall;   // already relative to the eye
        public int wallBrightOff;
        public int leftBright, rightBright;
        /** False when one of the rejection tests fired. */
        public boolean visible;
        /** Which test rejected it, for checking the transcription. */
        public String rejectedBy;
    }

    /** How often each decision path was taken, so no branch goes untested. */
    public int pathBothInFront, pathFirstBehind, pathSecondBehind, pathBothBehind;
    public int divideUnusable;
    /** Sampled crossing tests, for checking the comparison is the right way round. */
    public final java.util.List<long[]> crossingSamples = new java.util.ArrayList<>();

    private final EngineState s;

    public WallDraw(EngineState state) {
        this.s = state;
    }

    /**
     * Reads and tests one wall record.
     *
     * @param g  the level's graphics file
     * @param at offset of the record, just past its type word
     */
    public Wall read(BinReader g, int at) {
        Wall w = new Wall();

        w.pointA = g.s16(at);
        w.pointB = g.s16(at + 2);
        w.leftEnd = g.s16(at + 4);
        w.rightEnd = g.s16(at + 6);
        w.fromTile = (short) (g.s16(at + 8) << 4);
        w.textureIndex = g.s16(at + 12);
        w.valAnd = g.u8(at + 14);
        w.valShift = g.u8(at + 15);
        w.horAnd = g.u16(at + 16);
        // the record's own offset plus the eye height, wrapped by the texture
        // height. Reading the record alone leaves the wall texture fixed while
        // the eye moves.
        w.totalYoff = (g.s16(at + 10) + s.wallYoff) & w.valAnd;
        w.topOfWall = g.s32(at + 18) - s.yoff;
        w.botOfWall = g.s32(at + 22) - s.yoff;
        w.wallBrightOff = g.s16(at + 26);

        int a = w.pointA, b = w.pointB;
        if (a < 0 || a >= s.onScreen.length || b < 0 || b >= s.onScreen.length) {
            w.rejectedBy = "point out of range";
            return w;
        }

        if (w.topOfWall >= w.botOfWall) {
            w.rejectedBy = "top not above bottom";
            return w;
        }

        int depthA = s.depth(a);
        int depthB = s.depth(b);

        if (depthA <= 0) {
            if (depthB <= 0) {
                pathBothBehind++;
                w.rejectedBy = "both ends behind";
                return w;
            }
            pathFirstBehind++;
            if (!crossingKeepsWall(a, b, true)) {
                w.rejectedBy = "first end behind, facing away";
                return w;
            }
        } else if (depthB <= 0) {
            pathSecondBehind++;
            if (!crossingKeepsWall(b, a, false)) {
                w.rejectedBy = "second end behind, facing away";
                return w;
            }
        } else {
            pathBothInFront++;
            // both ends in front, so the columns decide
            int left = s.onScreen[a];
            int right = s.onScreen[b];
            if (left > LAST_COLUMN) {
                w.rejectedBy = "starts past the right edge";
                return w;
            }
            if (left >= right) {
                w.rejectedBy = "left column not left of right";
                return w;
            }
            if (right < 0) {
                w.rejectedBy = "ends left of the screen";
                return w;
            }
        }

        w.leftBright = pointBright(a) + BRIGHT_BIAS + w.wallBrightOff;
        w.rightBright = pointBright(b) + BRIGHT_BIAS + w.wallBrightOff;
        w.visible = true;
        return w;
    }

    /**
     * The {@code cliptotest*behind} pair: with one end behind the viewer, work
     * out where the wall crosses the eye plane and compare that against the
     * other end's projected column.
     *
     * @param behind the end that is behind
     * @param front  the end that is in front
     * @param firstBehind true for {@code cliptotestfirstbehind}, whose comparison
     *                    rejects on greater-or-equal rather than less-or-equal
     */
    private boolean crossingKeepsWall(int behind, int front, boolean firstBehind) {
        int dz = (short) (s.depth(behind) - s.depth(front));
        if (dz == 0) {
            divideUnusable++;
            return true;
        }
        int slope = Fixed.divide(s.rotatedX[behind] - s.rotatedX[front], dz);
        int crossing = s.rotatedX[front] - slope * s.depth(front);
        int edge = (short) (s.onScreen[front] - EngineState.CENTRE_X);
        if (crossingSamples.size() < 400) {
            crossingSamples.add(new long[] { firstBehind ? 1 : 0, crossing, edge });
        }
        return firstBehind ? crossing < edge : crossing > edge;
    }

    /** The brightness of a point this frame. */
    private int pointBright(int point) {
        int[] table = s.currentPointBright != null
                ? s.currentPointBright : s.level.pointBright;
        return point >= 0 && point < table.length ? table[point] : 0;
    }
}
