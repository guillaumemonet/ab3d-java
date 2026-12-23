package ab3d.engine;

import ab3d.data.GameObject;

/**
 * Turns the level's points into the viewer's frame and projects them.
 *
 * Runs once a frame, before anything is drawn; every wall, floor and sprite
 * then works from the arrays it fills in {@link EngineState}.
 */
public final class PointRotation {

    private final EngineState s;

    public PointRotation(EngineState state) {
        this.s = state;
    }

    /**
     * Whether a projection that overflows is pushed off the side it is on.
     *
     * A point almost level with the eye -- a depth of one or two -- and well
     * out to one side projects to a column past sixteen bits. The original then
     * carries on with the low half of the undivided x: for a point thirty-eight
     * thousand to the left, a column twenty-seven thousand to the right. A wall
     * from there to a point in view then "starts past the right edge" and is
     * thrown away whole, so for one frame the room in front of the player
     * vanishes and the sky shows through. It is the rare flash of the screen.
     * With this on the column goes to the side the point really is on, far
     * enough out that the wall is clipped as it would be a unit further away.
     */
    public static boolean CLAMP_OVERFLOW = true;
    /** Far enough off either edge to clip, and still clear of the wrap. */
    private static final int OFF_SIDE = 30000;
    /** Projections that overflowed, for checking. */
    public static int overflows;

    /**
     * Rotates the points a zone needs into camera space and projects each one
     * to a screen column ({@code RotateLevelPts}).
     *
     * @param points the zone's point list, ended by a negative index
     */
    public void rotateLevelPoints(int[] points) {
        for (int point : points) {
            if (point < 0) {
                break;
            }
            if (point >= s.rotatedX.length) {
                continue;
            }
            int dx = (short) (s.level.pointX[point] - s.xoff);
            int dz = (short) (s.level.pointZ[point] - s.zoff);
            int x = (across(dx, dz) << 7) + s.xwobble;
            int depth = along(dx, dz);

            s.rotatedX[point] = x;
            s.rotatedDepth[point] = (short) depth;
            s.onScreen[point] = (short) columnOf(x, depth);
        }
    }

    /** The screen column of a rotated point; one behind the eye goes to an edge. */
    private static int columnOf(int x, int depth) {
        if (depth <= 0) {
            return (short) x > 0 ? EngineState.VIEW_COLUMNS : 0;
        }
        if (CLAMP_OVERFLOW && Fixed.overflows(x, depth)) {
            overflows++;
            return (x < 0 ? -OFF_SIDE : OFF_SIDE) + EngineState.CENTRE_X;
        }
        return Fixed.divide(x, depth) + EngineState.CENTRE_X;
    }

    /**
     * The same rotation for the points objects stand on
     * ({@code RotateObjectPts}).
     *
     * An object not currently in play has its point zeroed rather than rotated.
     * In a shipped level that is the whole dynamic tail -- the shot pool and the
     * weapon in hand, sixty-three records in both level_b and level_d -- so
     * nearly half the list costs nothing here and is then rejected downstream by
     * the depth test.
     */
    public void rotateObjectPoints() {
        for (int i = 0; i < s.objRotX.length; i++) {
            if (notInPlay(i)) {
                s.objRotX[i] = 0;
                s.objRotZ[i] = 0;
                s.objScaledX[i] = 0;
                continue;
            }
            int dx = (short) (s.level.objectPointX[i] - s.xoff);
            int dz = (short) (s.level.objectPointZ[i] - s.zoff);
            int x = across(dx, dz);
            s.objRotX[i] = (short) x;
            s.objRotZ[i] = (short) along(dx, dz);
            s.objScaledX[i] = (x << 7) + s.xwobble;
        }
    }

    /** Distance to the right of the line of sight. */
    private int across(int dx, int dz) {
        return (Fixed.mul(dx, s.cosval) - Fixed.mul(dz, s.sinval)) * 2 >> 16;
    }

    /** Distance along the line of sight, in half units. */
    private int along(int dx, int dz) {
        return (Fixed.mul(dx, s.sinval) + Fixed.mul(dz, s.cosval)) << 2 >> 16;
    }

    /**
     * Whether the object sharing this point's index is out of play.
     *
     * The word at offset twelve, tested every time: a shot's record is out of play when
     * the level loads, and in it from the moment it is fired.
     *
     * The pairing is positional: both lists are the same length in the shipped
     * levels and every record names its own index as its point.
     */
    private boolean notInPlay(int point) {
        return point < s.level.objects.size()
                && s.level.data.s16(s.level.ptrObjects + point * GameObject.SIZE
                                    + Obj.ZONE) < 0;
    }
}
