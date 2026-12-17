package ab3d.engine;

import ab3d.data.FloorLine;
import ab3d.data.Level;
import ab3d.data.SineTable;
import ab3d.data.Zone;

/**
 * The routines every enemy shares, from source/aliencontrol.s and
 * source/ObjectMove.
 *
 * aliencontrol.s is mostly a wrapper: it pulls in eleven enemy files of about
 * nine hundred lines each, which are near-copies of one another, and keeps for
 * itself the handful of things they all call. Those are what is here.
 *
 * All but one are placed somewhere. The first four levels place only the
 * alien, the flying alien, the three marines and the barrel; the twelve after
 * them add the worm, the tree, the gas pipe, the robot and the big red thing.
 * The eyeball is never placed -- the trees sow it -- and the big ugly alien is
 * included but has no type that dispatches to it.
 */
public final class AlienControl {

    private final Level lv;
    private final SineTable sine;

    public AlienControl(Level level, SineTable sine) {
        this.lv = level;
        this.sine = sine;
    }

    /**
     * {@code ViewpointToDraw}: which of a sprite's four sides faces the viewer.
     *
     * Nought is towards, one is its right, two is away and three is its left,
     * and the answer comes from two products of the direction to the player
     * against the thing's own facing -- one along it and one across it. The
     * sprite frame is then that number times four plus the animation's own
     * frame, which is why every enemy sheet is four frames wide.
     *
     * The original runs {@code HeadTowards} first to pull the target point sixty
     * units short of the player. At the distances this is used over, that shifts
     * the direction by a fraction of a degree and never changes which quadrant
     * comes out, so the direction is taken straight -- and if it ever did
     * matter, it would matter only at arm's length, where the enemy is already
     * attacking rather than prowling.
     */
    public int viewpointToDraw(int objX, int objZ, int facing, int viewX, int viewZ) {
        int dx = viewX - objX;
        int dz = viewZ - objZ;
        int sin = sine.sinByte(facing);
        int cos = sine.cosByte(facing);

        long across = (long) Fixed.mul(dx, cos) - Fixed.mul(dz, sin);
        long along = (long) Fixed.mul(dz, cos) + Fixed.mul(dx, sin);

        if (along > 0) {
            if (across > 0) {
                return across > along ? 1 : 0;  // right, else towards
            }
            return -across > along ? 3 : 0;     // left, else towards
        }
        if (across > 0) {
            return across > -along ? 1 : 2;     // right, else away
        }
        return across > along ? 3 : 2;          // left, else away
    }

    /**
     * {@code GoInDirection}: a step of {@code speed} along a facing.
     *
     * The sine table's full scale is one, so the step is the speed itself when
     * facing straight along an axis.
     */
    public Position goInDirection(int oldX, int oldZ, int facing, int speed) {
        int dx = Fixed.mul(sine.sinByte(facing), speed) >> 15;
        int dz = Fixed.mul(sine.cosByte(facing), speed) >> 15;
        return new Position((short) (oldX + dx), (short) (oldZ + dz));
    }

    /** A place on the level's plan. */
    public record Position(int x, int z) {}

    /** Somebody looking, or being looked at: a room, a storey, and a place in it. */
    public record Spot(int zone, boolean inTop, int x, int z, int height) {}

    /** The thing a record describes, as a place to look from or at. */
    public Spot spotOf(int base) {
        int pt = lv.data.s16(base + Obj.POINT);
        boolean known = pt >= 0 && pt < lv.objectPointX.length;
        return new Spot(lv.data.s16(base + Obj.ZONE),
                        lv.data.u8(base + Obj.IN_TOP) != 0,
                        known ? lv.objectPointX[pt] : 0,
                        known ? lv.objectPointZ[pt] : 0,
                        lv.data.s16(base + Obj.HEIGHT));
    }

    /**
     * {@code CanItBeSeen}: is there a clear line from one place to another?
     *
     * Three questions, cheapest first. The room looked at must be among those
     * this room can draw. The line must pass inside every doorway post listed
     * for that pair of rooms, which are the same posts that clip the picture.
     * Then the line is followed from room to room, and at each way out it must
     * pass under the lintel and over the sill -- so a shut door, a ledge or a
     * raised lift hides what is behind it. In one room the only test is that
     * both are on the same storey.
     *
     * This matters to the player as much as to the enemy: a shot is not aimed
     * at anything that has not seen the player, and an explosion hurts only
     * what it can see.
     */
    public boolean canItBeSeen(Spot from, Spot to) {
        if (from.zone() < 0 || from.zone() >= lv.zones.length) {
            return false;
        }
        if (from.zone() == to.zone()) {
            return from.inTop() == to.inTop();
        }
        Zone here = lv.zone(from.zone());
        int entry = -1;
        for (int i = 0; i < here.graphics.size() && entry < 0; i++) {
            int graph = here.graphics.get(i).graphNumber();
            if (graph < 0) {
                break;
            }
            if (zoneOfGraph(graph) == to.zone()) {
                entry = i;
            }
        }
        return entry >= 0 && betweenPosts(here.clipAt[entry], from, to)
                && throughRooms(from, to);
    }

    /** {@code checklcliploop} and {@code checkrcliploop}. */
    private boolean betweenPosts(int at, Spot from, Spot to) {
        if (at < 0) {
            return true;
        }
        int dx = (short) (to.x() - from.x()), dz = (short) (to.z() - from.z());
        for (int side = 1; side >= -1; side -= 2) {
            while (lv.clips.inRange(at * 2, 2) && lv.clips.s16(at * 2) >= 0) {
                int post = lv.clips.s16(at * 2);
                at++;
                if (post >= lv.numPoints) {
                    continue;
                }
                int turn = Fixed.mul(lv.pointZ[post] - from.z(), dx)
                         - Fixed.mul(lv.pointX[post] - from.x(), dz);
                if (turn * side <= 0) {
                    return false;
                }
            }
            at++;                                   // past the marker between them
        }
        return true;
    }

    /** {@code GoThroughZones}: the height of the line at each way out. */
    private boolean throughRooms(Spot from, Spot to) {
        int dx = (short) (to.x() - from.x()), dz = (short) (to.z() - from.z());
        int rise = (short) (to.height() - from.height());
        int zone = from.zone();
        boolean top = from.inTop();
        for (int rooms = 0; rooms < MAX_ROOMS; rooms++) {
            Zone room = lv.zone(zone);
            FloorLine exit = wayOut(room, from, dx, dz);
            if (exit == null || exit.toZone < 0 || exit.toZone >= lv.zones.length) {
                return false;
            }
            int beyond = Fixed.divide(
                    Fixed.mul(to.z() - exit.z1, exit.dx)
                    - Fixed.mul(to.x() - exit.x1, exit.dz), exit.length);
            int before = Fixed.divide(
                    Fixed.mul(from.x() - exit.x1, exit.dz)
                    - Fixed.mul(from.z() - exit.z1, exit.dx), exit.length);
            int across = (short) (beyond + before);
            int up = across == 0 ? before
                    : Fixed.divide(Fixed.mul(rise, before), across);
            int height = (short) (up + from.height()) << 7;

            if (height < (top ? room.upperRoofHeight : room.roofHeight)
                    || height > (top ? room.upperFloorHeight : room.floorHeight)) {
                return false;
            }
            zone = exit.toZone;
            Zone next = lv.zone(zone);
            if (height > next.floorHeight) {
                return false;
            }
            top = height <= next.roofHeight;
            if (top && (height > next.upperFloorHeight
                        || height < next.upperRoofHeight)) {
                return false;
            }
            if (zone == to.zone()) {
                return top == to.inTop();
            }
        }
        return false;
    }

    /** {@code FindWayOut}: the side of a room the line leaves by. */
    private FloorLine wayOut(Zone room, Spot from, int dx, int dz) {
        for (int e : room.exitLines) {
            if (e < 0 || e >= lv.floorLines.length) {
                continue;
            }
            FloorLine line = lv.floorLine(e);
            int x = line.x1 - from.x(), z = line.z1 - from.z();
            if (Fixed.mul(z, dx) - Fixed.mul(x, dz) > 0
                    && Fixed.mul(z + line.dz, dx) - Fixed.mul(x + line.dx, dz) < 0) {
                return line;
            }
        }
        return null;
    }

    /** More rooms than any line crosses, so that a bad level cannot loop for ever. */
    private static final int MAX_ROOMS = 100;

    /** How far it is, by the same integer square root the original takes. */
    public static int distance(int dx, int dz) {
        long square = (long) (short) dx * (short) dx + (long) (short) dz * (short) dz;
        return square == 0 ? 0 : isqrt(square);
    }

    /** What {@code HeadTowardsAng} leaves behind it. */
    public record Approach(int x, int z, boolean gotThere, int facing, int dist) {}

    /**
     * {@code HeadTowardsAng}: close on a point, stopping short of it.
     *
     * The distance is an integer square root by three rounds of Newton's method
     * -- the original starts from the highest set bit and refines, which is why
     * the same block appears three times over. Inside {@code Range} the mover
     * stays put and {@code GotThere} is set; outside it, it steps {@code speed}
     * along the line and stops at {@code Range}.
     *
     * The facing it returns is not exact. It is four rounds of a binary search
     * over the sine table, halving from two thousand and forty-eight, so it
     * lands within a sixteenth of a turn -- enough to pick which of a sprite's
     * four sides shows, which is all it is used for.
     */
    public Approach headTowardsAng(int oldX, int oldZ, int toX, int toZ,
                                   int speed, int range) {
        int xdiff = (short) (toX - oldX);
        int zdiff = (short) (toZ - oldZ);
        long sq = (long) xdiff * xdiff + (long) zdiff * zdiff;
        if (sq == 0) {
            return new Approach(oldX, oldZ, true, 0, 0);
        }
        int dist = isqrt(sq);

        int nx = oldX, nz = oldZ;
        boolean gotThere = dist <= range;
        if (!gotThere) {
            gotThere = speed + range >= dist;
            int step = gotThere ? dist - range : speed;
            nx = (short) (oldX + Fixed.mul(xdiff, step) / dist);
            nz = (short) (oldZ + Fixed.mul(zdiff, step) / dist);
        }
        return new Approach(nx, nz, gotThere, angleOf(xdiff, zdiff, dist), dist);
    }

    /**
     * The square root {@code HeadTowardsAng} uses: the highest set bit, halved,
     * then refined.
     */
    private static int isqrt(long a) {
        int top = 31;
        while (top > 0 && (a & (1L << top)) == 0) {
            top--;
        }
        int root = 1 << (top >> 1);
        for (int i = 0; i < 3; i++) {
            root -= (int) (((long) root * root - a) / 2 / root);
            root = Math.max(1, root);
        }
        return root;
    }

    /** {@code findanglop}: four halvings of the sine table's quarter. */
    private int angleOf(int xdiff, int zdiff, int dist) {
        int d = dist + 1;
        int sinRet = (int) (((long) xdiff << 16) / 2 / d);
        int cosRet = (int) (((long) zdiff << 16) / 2 / d);
        int angle = 0;
        for (int step = SineTable.FULL / 2; step >= SineTable.FULL / 16; step /= 2) {
            long cross = (long) Fixed.mul(sine.cos(angle), sinRet)
                       - Fixed.mul(sine.sin(angle), cosRet);
            angle = (cross >= 0 ? angle + step : angle - step) & (SineTable.FULL - 1);
        }
        return angle * 2;
    }

    /**
     * {@code RunAround}: the sidestep that stops an enemy walking straight in.
     *
     * The target point is pushed sideways by half the distance still to cover,
     * and which side depends on which side of the player's own facing the enemy
     * stands -- so the thing circles rather than charges, and circles the way the
     * player is not looking.
     */
    public Position runAround(int oldX, int oldZ, int toX, int toZ, int objX, int objZ,
                              int playerX, int playerZ, int sinval, int cosval) {
        int halfX = (short) (oldX - toX) >> 1;
        int halfZ = (short) (oldZ - toZ) >> 1;
        long side = (long) Fixed.mul(objX - playerX, cosval)
                  - Fixed.mul(objZ - playerZ, sinval);
        if (side >= 0) {
            halfX = -halfX;
            halfZ = -halfZ;
        }
        return new Position((short) (toX - halfZ), (short) (toZ + halfX));
    }

    /** The zone a graph record belongs to: its first word. */
    public int zoneOfGraph(int graph) {
        if (graph < 0 || graph >= lv.graphics.numZones()) {
            return -1;
        }
        int off = lv.graphics.zoneOffset(graph);
        return lv.graphics.data.inRange(off, 2) ? lv.graphics.data.s16(off) : -1;
    }
}
