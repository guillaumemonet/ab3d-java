package ab3d.engine;

import ab3d.data.Level;
import ab3d.data.Zone;

/**
 * {@code MoveObject}: moves a point through the rooms and keeps it off their walls.
 *
 * The original works in sixteen-bit words almost throughout -- the coordinates,
 * the line's run, every product taken from two words and every quotient kept to a
 * word -- and this follows it step for step, down to what a division that does
 * not fit in a word leaves behind (the dividend, untouched). It was checked call
 * by call against the original routine, run by the development oracle with the
 * same inputs.
 *
 * Three steps, repeated for each room the point crosses into:
 * <ol>
 * <li>{@code checkwalls}: every line of the room's boundary. A point that has
 * gone past a line is tried against the height of the room beyond, and if it
 * cannot go there it is put back on the line -- or, for a shot, stopped where its
 * path met it. A point that comes within thirty-two of a line, either side,
 * leaves {@code wallflags} on it, which is how a door knows it is wanted.</li>
 * <li>{@code checkotherwalls}, for anything with a reach: the room's whole list,
 * in which the height tests really run; a path that crosses a line it may not
 * pass is put back three units short of it.</li>
 * <li>the room the point stands in: the first boundary line it has crossed
 * between its ends takes it into the next room, and the storey there is chosen
 * from the height at the crossing; then the whole is done again from that
 * room.</li>
 * </ol>
 */
public final class MoveObject {

    /** {@code -65536*256}: the heights a solid line has, which nothing passes. */
    private static final int NO_HEIGHT = -65536 * 256;
    /** Nearer a line than this, it is flagged. */
    private static final int TOUCH = 32;
    /**
     * Rooms crossed in one move before it is given up. The original counts two
     * hundred ({@code QUITOUT}) but notes them in {@code RoomPath}, which has
     * room for a hundred: from the hundred and first it writes the room numbers
     * over its own pointer, then over the count, then over its code. A point that
     * shuttles across one line that long is put back where it was, as the
     * original does when it does give up ({@code ERRORINMOVEMENT}).
     */
    private static final int QUIT_OUT = 100;

    private final Level lv;

    /** Set where the move ended up. */
    public int x, z, zone;
    /** {@code hitwall}: true when at least one wall turned the move. */
    public boolean hitWall;
    /**
     * {@code StoodInTop}: which storey the mover is on.
     *
     * Set at a floor-line crossing, from the height at the crossing point
     * against the roof of the room being entered. The caller hands in what it
     * had and gets back what it has.
     */
    public boolean stoodInTop;
    /**
     * {@code RoomPath}: the rooms entered, in order, by the last move -- one
     * entry each time a floor line is crossed. Only {@code FindCloseRoom}
     * reads it.
     */
    public final java.util.List<Integer> roomPath = new java.util.ArrayList<>();
    /**
     * {@code exitfirst}: stop at the first wall met, where the path met it, and
     * enter no further room.
     */
    public boolean exitFirst;
    /**
     * {@code wallbounce}: a shot that bounces. The wall it meets is remembered in
     * {@link #wallX}, {@link #wallZ} and {@link #wallLength} so that its
     * direction can be turned round, and it stops where its path met the wall.
     */
    public boolean bounce;
    /** The wall last met: its run along each axis, and its length. */
    public int wallX, wallZ, wallLength = 1;
    /** {@code wallhitheight}: how high the path was where it last went past a wall it could not pass. */
    public int hitHeight;
    /** Rooms the resolution went through, for checking it settles. */
    public int passes;
    /** Counters kept for the checking tools: lines gone past, let through by height, off the segment, slid along. */
    public static int beyond, byHeight, bySegment, slid;
    /** The second pass: lines looked at, passable, not crossed, crossed. */
    public static int p2seen, p2open, p2notPast, p2noStraddle, p2oldOutside, p2slid;

    public MoveObject(Level level) {
        this.lv = level;
    }

    /**
     * Moves a thing and resolves it against the room's walls.
     *
     * @param extLen      {@code extlen}, the mover's reach; 40 for the player
     * @param thingHeight {@code thingheight}
     * @param stepUp      {@code StepUpVal}
     * @param flags       {@code wallflags}, the bit to leave on lines touched
     */
    public void move(int fromZone, int oldX, int oldZ, int newX, int newZ,
                     int oldY, int newY, int extLen, int thingHeight, int stepUp,
                     int stepDown, int flags) {
        move(fromZone, oldX, oldZ, newX, newZ, oldY, newY, extLen, thingHeight,
             stepUp, stepDown, flags, NO_STANDOFF);
    }

    /** Says which storey the mover is on, before a move. */
    public void enterStorey(boolean inTop) {
        stoodInTop = inTop;
    }

    /** {@code awayfromwall} negative: a point held off nothing, as a bullet is. */
    public static final int NO_STANDOFF = -1;

    // what the routine keeps between its steps
    private int oldX, oldZ, oldY, newY, extLen, thingHeight, stepUp, stepDown, flags, away;
    /** {@code a6}: the last line's standoff along z, which the crossing test still uses. */
    private int standZ;

    /**
     * @param awayFromWall {@code awayfromwall}: how far the mover is held off a
     *                     wall, as a shift of the line's own normal. Nought for
     *                     the player, one for the things that walk, and negative
     *                     for a bullet, which is held off nothing.
     */
    public void move(int fromZone, int oldX, int oldZ, int newX, int newZ,
                     int oldY, int newY, int extLen, int thingHeight, int stepUp,
                     int stepDown, int flags, int awayFromWall) {
        this.oldX = (short) oldX;
        this.oldZ = (short) oldZ;
        this.oldY = oldY;
        this.newY = newY;
        this.extLen = (short) extLen;
        this.thingHeight = thingHeight;
        this.stepUp = stepUp;
        this.stepDown = stepDown;
        this.flags = flags;
        this.away = (byte) awayFromWall;
        x = (short) newX;
        z = (short) newZ;
        zone = fromZone;
        hitWall = false;
        passes = 0;
        roomPath.clear();
        hitHeight = newY;

        int xdiff = (short) (x - this.oldX), zdiff = (short) (z - this.oldZ);
        if (xdiff == 0 && zdiff == 0) {
            return;
        }

        int quit = QUIT_OUT;
        while (true) {
            passes++;
            if (zone < 0 || zone >= lv.zones.length) {
                return;
            }
            Zone room = lv.zone(zone);
            for (int e : room.exitLines) {
                if (checkWall(e) && (exitFirst)) {
                    return;                             // stopandleave
                }
            }
            if (this.extLen != 0) {
                for (int e : room.allExitLines) {
                    if (otherWall(e) && exitFirst) {
                        return;
                    }
                }
            }
            int next = crossing(room);
            if (next < 0) {
                return;                                 // the room it is in
            }
            if (quit-- == 0) {
                // ERRORINMOVEMENT: put back where it was
                x = this.oldX;
                z = this.oldZ;
                zone = fromZone;
                return;
            }
            roomPath.add(next);
            zone = next;
        }
    }

    /** The line record's words, read live: a door or a lift may move what is beyond. */
    private int word(int line, int at) {
        return lv.data.s16(lv.floorLine(line).offset + at);
    }

    private void flag(int line) {
        int at = lv.floorLine(line).offset + 14;
        lv.data.setS16(at, lv.data.s16(at) | flags);
    }

    /** {@code a4}, {@code a6}: the line's own normal, shifted by {@code awayfromwall}. */
    private int standX(int line) {
        if (away < 0) {
            return 0;
        }
        return (short) ((byte) lv.data.u8(lv.floorLine(line).offset + 12) << away);
    }

    private int standZ(int line) {
        if (away < 0) {
            return 0;
        }
        return (short) ((byte) lv.data.u8(lv.floorLine(line).offset + 13) << away);
    }

    /**
     * {@code checkwalls}, for one line of the room's boundary.
     *
     * @return true when the line stopped the point
     */
    private boolean checkWall(int e) {
        int x1 = word(e, 0), z1 = word(e, 2), dx = word(e, 4), dz = word(e, 6);
        int to = lv.floorLine(e).toZone, length = word(e, 10);
        // the four heights of the room beyond; a solid line keeps them all at the bottom
        int lowerFloor = NO_HEIGHT, lowerRoof = NO_HEIGHT, upperFloor = NO_HEIGHT, upperRoof = NO_HEIGHT;
        if (to >= 0) {
            Zone t = lv.zone(to);
            lowerFloor = t.floorHeight;
            lowerRoof = t.roofHeight;
            upperFloor = t.upperFloorHeight;
            upperRoof = t.upperRoofHeight;
        }
        int a4 = standX(e), a6 = standZ(e);
        standZ = a6;
        int lineX = (short) (dx - a4 - a6);
        int lineZ = (short) (dz + a4 - a6);
        int cross = muls(lineZ, (short) (x - x1 - a4)) - muls(lineX, (short) (z - z1 - a6));
        int span = (short) (length + extLen);
        if (cross > 0) {
            // inside: within thirty-two, the line is flagged
            if ((short) divs(cross, span) < TOUCH) {
                flag(e);
            }
            return false;
        }
        beyond++;
        // chkhttt: how far past the line, how far it was before, and the height in between
        int past = divs(cross, span);
        int before = divs(muls(lineZ, (short) (oldX - x1 - a4)) - muls(lineX, (short) (oldZ - z1 - a6)), span);
        int travelled = (short) (before - past);
        if (travelled <= 0) {
            travelled = 1;
        }
        int rise = newY - oldY;
        int atWall = rise == 0 ? 0 : muls(divs(rise, travelled), past);
        atWall += newY;
        int feet = atWall + thingHeight - stepUp;
        boolean hit;
        if (feet >= lowerFloor) {
            hit = true;
        } else if (atWall > lowerRoof) {
            hit = false;
        } else if (atWall < upperRoof) {
            hit = true;
        } else {
            hit = feet >= upperFloor;
        }
        if (!hit) {
            byHeight++;
            return false;
        }
        hitHeight = atWall;
        int px, pz;
        if (bounce || exitFirst) {
            if (bounce) {
                wallX = lineX;
                wallZ = lineZ;
                wallLength = span;
            }
            // .calcwherehit: where the path met the line, if it met it between the ends
            px = (short) ((short) divs(muls((short) (x - oldX), past), travelled) + x);
            pz = (short) ((short) divs(muls((short) (z - oldZ), past), travelled) + z);
            int mx = (short) (x - oldX), mz = (short) (z - oldZ);
            if (muls((short) (x1 + a4 - oldX), mz) - muls((short) (z1 + a6 - oldZ), mx) > 0) {
                bySegment++;
                return false;
            }
            if (muls((short) (x1 + a4 + lineX - oldX), mz) - muls((short) (z1 + a6 + lineZ - oldZ), mx) < 0) {
                bySegment++;
                return false;
            }
        } else {
            // .calcalong: the nearest point of the line, if it is on the segment
            px = (short) (-(short) divs(muls(past, lineZ), span) + x);
            pz = (short) ((short) divs(muls(lineX, past), span) + z);
            if (!onSegment((short) (px - x1 - a4), (short) (pz - z1 - a6), lineX, lineZ)) {
                bySegment++;
                return false;
            }
        }
        slid++;
        x = px;
        z = pz;
        flag(e);
        hitWall = true;
        return true;
    }

    /** {@code othercheck}: along the longer run of the line, four units of slack at each end. */
    private static boolean onSegment(int rx, int rz, int lineX, int lineZ) {
        int ax = (short) Math.abs(lineX), az = (short) Math.abs(lineZ);
        if (az > ax) {
            return rz > 0 ? lineZ >= -4 && rz <= (short) (lineZ + 4)
                          : lineZ <= 4 && rz >= (short) (lineZ - 4);
        }
        return rx > 0 ? lineX >= -4 && rx <= (short) (lineX + 4)
                      : lineX <= 4 && rx >= (short) (lineX - 4);
    }

    /**
     * {@code checkotherwalls}, for one line of the room's whole list.
     *
     * @return true when the line stopped the point
     */
    private boolean otherWall(int e) {
        p2seen++;
        int x1 = word(e, 0), z1 = word(e, 2), dx = word(e, 4), dz = word(e, 6);
        int to = lv.floorLine(e).toZone, length = word(e, 10);
        if (to >= 0) {
            Zone t = lv.zone(to);
            if (fits(t.floorHeight, t.roofHeight) || fits(t.upperFloorHeight, t.upperRoofHeight)) {
                p2open++;
                return false;
            }
        }
        int a4 = standX(e), a6 = standZ(e);
        standZ = a6;
        int lineX = (short) (dx - a4 - a6);
        int lineZ = (short) (dz + a4 - a6);
        int cross = muls(lineZ, (short) (x - x1 - a4)) - muls(lineX, (short) (z - z1 - a6));
        if (cross >= 0) {
            p2notPast++;
            return false;
        }
        // does the path straddle the line between its ends?
        int mx = (short) (x - oldX), mz = (short) (z - oldZ);
        int along = muls(mz, (short) (oldX - x1 - a4)) + muls(mx, (short) (z1 + a6 - oldZ));
        int across = muls(lineX, mz) - muls(lineZ, mx);
        if (across == 0) {
            p2noStraddle++;
            return false;
        }
        if (across > 0 ? along < 0 || across < along : along > 0 || across > along) {
            p2noStraddle++;
            return false;
        }
        // .mighthit: on the line, three units short
        int span = (short) (length + extLen);
        int past = (short) ((short) divs(cross, span) - 3);
        int px = (short) (-(short) divs(muls(lineZ, past), span) + x);
        int pz = (short) ((short) divs(muls(lineX, past), span) + z);
        int was = muls(lineZ, (short) (oldX - x1 - a4)) - muls(lineX, (short) (oldZ - z1 - a6));
        if (was < 0) {
            p2oldOutside++;
            return false;
        }
        p2slid++;
        x = px;
        z = pz;
        flag(e);
        hitWall = true;
        return true;
    }

    /** Whether the mover fits between a floor and a roof, and can step to that floor. */
    private boolean fits(int floor, int roof) {
        if (floor - roof <= thingHeight) {
            return false;
        }
        int d = newY + thingHeight - floor;
        if (d > 0) {
            if (d >= stepUp) {
                return false;
            }
        } else if (-d >= stepDown) {
            return false;
        }
        return newY - roof >= 0;
    }

    /**
     * The room the point stands in: the first boundary line it crossed between
     * its ends, if any, and the storey there.
     *
     * @return the room entered, or -1 when it stays
     */
    private int crossing(Zone room) {
        for (int e : room.exitLines) {
            int to = lv.floorLine(e).toZone;
            if (to < 0) {
                continue;
            }
            int x1 = word(e, 0), z1 = word(e, 2), dx = word(e, 4), dz = word(e, 6), length = word(e, 10);
            int roof = lv.zone(to).roofHeight;
            int now = muls(dz, (short) (x - x1)) - muls(dx, (short) (z - z1));
            if (now >= 0) {
                continue;                                // still on the room's side
            }
            int mx = (short) (x - oldX), mz = (short) (z - oldZ);
            if (muls((short) (x1 - oldX), mz) - muls((short) (z1 - oldZ), mx) > 0) {
                continue;
            }
            if (muls((short) (x1 + dx - oldX), mz) - muls((short) (z1 + dz - oldZ), mx) < 0) {
                continue;
            }
            // the height at the crossing, for the storey. The original takes the old
            // side's distance less two leftovers: the low word of the room record's
            // address (which depends on where the level was loaded, and is left out
            // here) and the last line's standoff along z
            int past = divs(now, length);
            int before = divs(muls(dz, (short) (oldX - x1)) - muls(dx, (short) (oldZ - z1 - standZ)), length);
            int travelled = (short) (before - past);
            if (travelled <= 0) {
                travelled = 1;
            }
            int atCrossing = muls(divs(newY - oldY, travelled), past) + newY;
            stoodInTop = atCrossing < roof;
            return to;
        }
        return -1;
    }

    /** {@code muls}: two words, signed, into a longword. */
    private static int muls(int a, int b) {
        return (short) a * (short) b;
    }

    /**
     * {@code divs}: a longword by a word. The quotient is the low word and the
     * remainder the high one; a quotient too big for a word leaves the dividend as
     * it was, and so does a divisor of nought here.
     */
    private static int divs(int dividend, int divisor) {
        divisor = (short) divisor;
        if (divisor == 0) {
            return dividend;
        }
        int q = dividend / divisor;
        if (q < Short.MIN_VALUE || q > Short.MAX_VALUE) {
            return dividend;
        }
        int r = dividend % divisor;
        return (r << 16) | (q & 0xffff);
    }
}
