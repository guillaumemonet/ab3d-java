package ab3d.engine;

import ab3d.data.ColBox;
import ab3d.data.Level;

/**
 * {@code Collision}, from source/ObjectMove: things do not walk through each
 * other.
 *
 * The enemies call it before {@code MoveObject}, with {@code CollideFlags}
 * naming which types they may bump into, and the player does the same. It
 * walks the whole object list and takes the first that is in play, alive, on
 * the same storey, of a type the flags name, and inside a box:
 *
 * <ul>
 * <li>vertically, the mover's span -- from {@code newy} down
 *     {@code thingheight} -- has to meet the other's, which {@code ColBoxTable}
 *     puts from its second word below the object's height, its third word
 *     tall;</li>
 * <li>on the ground, the larger of the two distances, less the mover's own
 *     half-width, has to be inside the other's half-width -- a square, not a
 *     circle;</li>
 * <li>and the move has to bring them closer. Moving away from something
 *     already touching is always allowed, which is what stops two things
 *     locking together.</li>
 * </ul>
 *
 * A hit sets {@code hitwall} and the caller stays where it was. The alien
 * asks twice when it attacks: once for the player alone -- touching them is
 * arriving, and it bites from there -- and once for everything else.
 *
 * Without it nothing kept an alien off the player, and one that came within
 * eighty units could not be aimed at: {@code Player1Shot} drops a target whose
 * height difference, over forty-four, is more than twice the distance. They
 * pressed in, bit, and the shots went past them.
 */
public final class Collision {

    private final Level lv;
    private final ColBox boxes;

    /** Moves refused, for checking. */
    public int hits;

    public Collision(Level level, ColBox boxes) {
        this.lv = level;
        this.boxes = boxes;
    }

    /**
     * @param selfPoint   {@code CollId}: the mover's own point, skipped
     * @param selfType    the type whose half-width the mover has
     * @param newY        {@code newy}, the top of the mover, in level units
     * @param thingHeight {@code thingheight}
     * @param flags       {@code CollideFlags}
     * @return {@code hitwall}
     */
    public boolean blocked(int selfPoint, int selfType, boolean inTop, int newY,
                           int thingHeight, int oldX, int oldZ, int newX,
                           int newZ, int flags) {
        int myTop = newY >> 7;                          // arithmetic shift right seven, on the longword
        int myBottom = (newY + thingHeight) >> 7;          // thingheight added, then the same shift
        int own = boxes.width(selfType);             // the mover's own eight-byte ColBoxTable entry
        // Two registers hold the storey and the flags, until the moving-away test
        // overwrites both with its squares (see below)
        int storey = -1;
        for (int base = lv.ptrObjects; lv.data.inRange(base, Obj.SIZE);
             base += Obj.SIZE) {
            int pt = lv.data.s16(base + Obj.POINT);
            if (pt < 0) {
                break;                               // negative point: checkedallcol
            }
            if (pt == selfPoint || pt >= lv.objectPointX.length) {
                continue;                            // the mover itself, CollId
            }
            if (lv.data.s16(base + Obj.ZONE) < 0
                    || lv.data.u8(base + Obj.NUM_LIVES) == 0) {
                continue;
            }
            if (storey < 0 ? (lv.data.u8(base + Obj.IN_TOP) != 0) != inTop
                           : lv.data.u8(base + Obj.IN_TOP) != storey) {
                continue;                            // storey bytes differ (exclusive-or)
            }
            int type = lv.data.s8(base + Obj.TYPE);
            if (type < 0 || (flags & (1 << (type & 31))) == 0) {
                continue;                            // flag bit numbered by type, modulo 32
            }
            // height word less the box's second word, in 16 bits; skipped if our
            // bottom is below it, compared signed
            int low = (short) (lv.data.s16(base + Obj.HEIGHT) - boxes.height(type));
            if (myBottom < low) {
                continue;
            }
            // plus the box's third word, in 16 bits; skipped if our top is past it,
            // compared signed
            if (myTop > (short) (low + boxes.span(type))) {
                continue;
            }
            int ox = lv.objectPointX[pt], oz = lv.objectPointZ[pt];
            int ax = Math.abs((short) (ox - newX));
            int az = Math.abs((short) (oz - newZ));
            // signed 16-bit compare picks the larger of the two, less our own
            int gap = (short) (Math.max(ax, az) - own);
            if (gap > boxes.width(type)) {
                continue;                            // more than the box's first word, signed
            }
            if (az > ax) {
                hits++;                              // mostly along z: hitwall set
                return true;                         // with no moving-away test
            }
            // .checkx: allowed through if moving away. The original works the
            // squares out in the two registers that held the storey and the
            // flags, and goes on round the loop with them: everything
            // further down the list is then tested against those.
            int sqX = (short) (ox - newX) * (short) (ox - newX);
            int dNew = sqX + (short) (oz - newZ) * (short) (oz - newZ);
            int dOld = (short) (ox - oldX) * (short) (ox - oldX)
                     + (short) (oz - oldZ) * (short) (oz - oldZ);
            if (dNew > dOld) {
                storey = sqX & 0xff;                 // x squared into the storey's register; its low byte is compared
                flags = dNew;                        // the sum of squares into the flags' register
                continue;                            // signed longword compare: moving away
            }
            hits++;
            return true;                             // hitwall set
        }
        return false;
    }
}
