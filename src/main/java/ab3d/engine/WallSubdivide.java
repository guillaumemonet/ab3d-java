package ab3d.engine;

/**
 * {@code walldraw}, transcribed from source/wallroutine3.chipmem.
 *
 * Perspective across a wall is approximated by subdividing it and interpolating
 * linearly between the pieces. How many times to halve it is chosen from the
 * wall's own geometry: the bigger the depth difference between its ends, and the
 * nearer the closer end, the more subdivisions it gets.
 *
 * The subdivision itself ping-pongs between two buffers, each pass turning n
 * points into 2n-1 by inserting a midpoint in every interval.
 *
 * One detail worth keeping: the texture column and the brightness of a point are
 * packed into one {@code int}, and the midpoints average the pair as one number.
 * Carries and the shift therefore cross between the brightness and the column.
 * That is what the original does, so it is what this does.
 */
public final class WallSubdivide {

    /** Entries the buffers must hold: the count doubles each pass. */
    private static final int MAX_POINTS = 1 + (1 << (WallDraw.MAX_3D_DIV + 2));

    /** Rotated X of each point. */
    public int[] x = new int[MAX_POINTS];
    /** Depth of each point. */
    public int[] depth = new int[MAX_POINTS];
    /** Texture column in the high half, brightness in the low. */
    public int[] uBright = new int[MAX_POINTS];
    /** How many points the last run produced. */
    public int count;

    /** {@code iters} and {@code multcount}, the values the selector picked. */
    public int iters, multCount;

    private int[] x2 = new int[MAX_POINTS];
    private int[] depth2 = new int[MAX_POINTS];
    private int[] uBright2 = new int[MAX_POINTS];

    /**
     * Runs the subdivision for one wall.
     *
     * @param leftX      rotated X of the left end
     * @param leftDepth  its depth
     * @param rightX     rotated X of the right end
     * @param rightDepth its depth
     * @param leftEnd    texture column at the left end
     * @param rightEnd   texture column at the right end
     * @param leftBright per-point brightness at the left end
     * @param rightBright brightness at the right end
     * @return false when both ends are behind the viewer
     */
    public boolean run(int leftX, int leftDepth, int rightX, int rightDepth,
                       int leftEnd, int rightEnd, int leftBright, int rightBright) {
        if (leftDepth <= 0 && rightDepth <= 0) {
            count = 0;
            return false;
        }
        choosePasses(leftDepth, rightDepth);

        // the two ends and the midpoint between them
        x[0] = leftX;
        depth[0] = leftDepth;
        uBright[0] = pack(leftEnd, leftBright);
        x[1] = (leftX + rightX) >> 1;
        depth[1] = average(leftDepth, rightDepth);
        uBright[1] = pack(average(leftEnd, rightEnd), average(leftBright, rightBright));
        x[2] = rightX;
        depth[2] = rightDepth;
        uBright[2] = pack(rightEnd, rightBright);
        count = 3;

        for (int pass = iters; pass >= 0; pass--) {
            halveIntervals();
        }
        return true;
    }

    /**
     * How far to subdivide: more for a wall that runs away from the viewer, more
     * for one that comes close, fewer for one that is far off or square-on.
     */
    private void choosePasses(int leftDepth, int rightDepth) {
        int points = 16;
        int passes = 2;

        int slope = (short) (rightDepth - leftDepth);
        if (slope < 0) {
            slope = (short) -slope;
        }
        if (slope >= 1024) {
            points *= 2;
            passes++;
        }
        if (slope >= 512) {
            points *= 2;
            passes++;
        } else {
            if (slope <= 256) {
                points /= 2;
                passes--;
            }
            if (slope <= 128) {
                points /= 2;
                passes--;
            }
        }

        int near = Math.min(leftDepth, rightDepth);
        if (near <= 64) {
            points *= 2;
            passes++;
        }
        if (near >= 128) {
            points /= 2;
            passes--;
            if (passes >= 0 && near >= 256) {
                points /= 2;
                passes--;
            }
        }

        iters = passes;
        multCount = points - 1;
    }

    /** One pass: every point is followed by the midpoint to its successor. */
    private void halveIntervals() {
        int to = 0;
        for (int from = 0; from < count - 1; from++) {
            x2[to] = x[from];
            depth2[to] = depth[from];
            uBright2[to] = uBright[from];
            to++;
            x2[to] = (x[from] + x[from + 1]) >> 1;
            depth2[to] = average(depth[from], depth[from + 1]);
            // the packed pair is averaged as one number, carries and all
            uBright2[to] = (uBright[from] + uBright[from + 1]) >> 1;
            to++;
        }
        x2[to] = x[count - 1];
        depth2[to] = depth[count - 1];
        uBright2[to] = uBright[count - 1];
        count = to + 1;

        // what was written becomes what the next pass reads
        int[] swap = x;
        x = x2;
        x2 = swap;
        swap = depth;
        depth = depth2;
        depth2 = swap;
        swap = uBright;
        uBright = uBright2;
        uBright2 = swap;
    }

    private static int average(int a, int b) {
        return (short) (a + b) >> 1;
    }

    /** Texture column in the high word, brightness in the low, as the buffer holds them. */
    private static int pack(int column, int bright) {
        return (column << 16) | (bright & 0xffff);
    }

    /** Texture column of a point: the high word of the packed pair. */
    public int column(int i) {
        return uBright[i] >> 16;
    }

    /** Brightness of a point: the low word. */
    public int bright(int i) {
        return (short) uBright[i];
    }
}
