package ab3d.engine;

import ab3d.data.BinReader;
import ab3d.data.FloorLine;
import ab3d.data.Level;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code LiftRoutine}, transcribed from source/anims.
 *
 * A lift is built exactly like a door -- same record, same speed-driven height,
 * same flag on a floor line to trigger it -- and differs in four ways that all
 * follow from one: it moves the <em>floor</em> rather than the roof.
 *
 * So it writes {@code ToZoneFloor} instead of {@code ToZoneRoof}, its walls take
 * the height at their top edge rather than their bottom, it clamps at the bottom
 * of its travel as well as the top (a door only needs the top), and it notices
 * whether the player is standing on it: that turns the trigger mask into one
 * that always matches, which is how pressing the action key while aboard moves
 * the lift rather than merely calling it.
 */
public final class Lifts {

    /** A 16-bit 999: the value that ends the list. */
    private static final int END = 999;
    /** Minus four going up and four going down, a word each. */
    private static final int RAISE_SPEED = -4, LOWER_SPEED = 4;
    /** The bit the routine writes back every frame, so it always matches. */
    private static final int RESET = 0x8000;

    /** One lift, as the record holds it. */
    public static final class Lift {
        public int at;
        public int bottom, top;
        public int height;
        public int speed;
        public int facePtr;
        public int zone;
        public int conditions;
        /** The two trigger bytes: raising and lowering are chosen separately. */
        public int raiseKind, lowerKind;
        public final List<int[]> walls = new ArrayList<>();

        public boolean atBottom() {
            return height == bottom;
        }

        public boolean atTop() {
            return height == top;
        }
    }

    private final Level lv;
    /** Sample 5 ({@code Samplenum}) at volume 50 ({@code Noisevol}). */
    public Sound sound = Sound.SILENT;
    private final BinReader g;
    public final List<Lift> lifts = new ArrayList<>();

    public Lifts(Level level) {
        this.lv = level;
        this.g = level.graphics.data;
        read();
    }

    private void read() {
        int at = lv.graphics.liftDataOffset;
        while (g.inRange(at, 18)) {
            int bottom = g.s16(at);
            if (bottom == END) {
                break;
            }
            Lift l = new Lift();
            l.at = at;
            l.bottom = bottom;
            l.top = g.s16(at + 2);
            l.height = g.s16(at + 4);
            l.speed = g.s16(at + 6);
            l.facePtr = g.s32(at + 8);
            l.zone = g.s16(at + 12);
            l.conditions = g.s16(at + 14);
            l.raiseKind = g.u8(at + 16);
            l.lowerKind = g.u8(at + 17);

            int p = at + 18;
            while (g.inRange(p, 10) && g.s16(p) >= 0) {
                l.walls.add(new int[]{g.s16(p), g.s32(p + 2), g.s32(p + 6)});
                p += 10;
            }
            lifts.add(l);
            at = p + 2;
            if (lifts.size() > 64) {
                break;
            }
        }
    }

    /**
     * Moves every lift by one frame's worth.
     *
     * @param frames      {@code TempFrames}
     * @param viewerZone  which zone the player is in, for {@code PLR1_stoodonlift}
     * @param spaceTapped {@code p1_spctap}
     */
    public void update(int frames, int viewerZone, boolean spaceTapped) {
        update(frames, viewerZone, spaceTapped, 0);
    }

    /** @param conditions {@code Conditions}, as the door routine tests it */
    public void update(int frames, int viewerZone, boolean spaceTapped,
                       int conditions) {
        for (Lift l : lifts) {
            int height = (short) (l.height + Fixed.mul(l.speed, Math.max(1, frames)));
            int speed = l.speed;

            boolean atBottom = height >= l.bottom;
            if (atBottom) {
                speed = 0;
                height = l.bottom;                // a lift is held to both ends
            }
            boolean atTop = height <= l.top;
            if (atTop) {
                speed = 0;
                height = l.top;
            }
            l.height = height;
            g.setS16(l.at + 4, height);

            boolean aboard = l.zone == viewerZone;   // PLR1_stoodonlift, all ones when equal
            boolean satisfied = (l.conditions & conditions) == l.conditions;

            int mask;
            int newSpeed;
            if (atTop) {
                mask = triggerMask(l.lowerKind, spaceTapped, aboard);
                newSpeed = LOWER_SPEED;
            } else if (atBottom) {
                mask = triggerMask(l.raiseKind, spaceTapped, aboard);
                newSpeed = RAISE_SPEED;
            } else {
                mask = 0;                         // mid-travel
                newSpeed = 0;
            }
            if (!satisfied) {
                mask = 0;
            }

            boolean hit = false;
            for (int[] w : l.walls) {
                int line = w[0];
                if (line < 0 || line >= lv.floorLines.length) {
                    continue;
                }
                int flagAt = lv.floorLine(line).offset + 14;
                int flags = lv.data.s16(flagAt);
                lv.data.setS16(flagAt, satisfied ? RESET : 0);
                if ((flags & mask) != 0) {
                    hit = true;
                    // every line that hits makes the noise: sample 5 at 50
                    sound.play(Sound.DOOR, 0, 0, 50, 0xfe, true);
                }
            }
            if (hit) {
                speed = newSpeed;
            }
            l.speed = speed;
            g.setS16(l.at + 6, speed);

            apply(l, height, satisfied);
        }
    }

    /**
     * {@code tstliftlower} and {@code tstliftraise}: which flag bits move a lift
     * of each kind.
     *
     * <ul>
     *   <li>0 ({@code lift0}), and anything from 4 up or negative, which the
     *       chain of signed byte comparisons lets fall through to it: the action key,
     *       on one of its lines, or anywhere while standing on it.</li>
     *   <li>1: touching one of its lines (bits eight and eleven), or standing
     *       on it.</li>
     *   <li>2: always -- it goes by itself as soon as its conditions hold.</li>
     *   <li>3: never; the lift does not go back that way.</li>
     * </ul>
     */
    static int triggerMask(int kind, boolean spaceTapped, boolean aboard) {
        int k = (byte) kind;
        if (k == 1) {
            return aboard ? RESET : 0x900;
        }
        if (k == 2) {
            return RESET;
        }
        if (k == 3) {
            return 0;
        }
        if (!spaceTapped) {
            return 0;
        }
        return aboard ? RESET : Doors.PLAYER1;
    }

    /**
     * Writes a lift's height where the drawing and the movement read it.
     *
     * Offset 2 is {@code ToZoneFloor}; the door routine writes offset 6 instead.
     * The lift's walls take the height at offset 20 of their record, which is the
     * top edge, where a door's take offset 24, the bottom.
     */
    private void apply(Lift l, int height, boolean satisfied) {
        int offset = height & ~3;
        if (l.facePtr > 0) {
            g.setS16(l.facePtr + 2, offset);
        }
        int floor = (height >> 2) * 256;
        if (l.zone >= 0 && l.zone < lv.zones.length) {
            lv.data.setS32(lv.zone(l.zone).offset + 2, floor);
            lv.zone(l.zone).floorHeight = floor;
        }
        // height shifted right two and negated in 16 bits; masked to its low byte only on the satisfied path
        int texOff = (short) -(short) (height >> 2);
        if (satisfied) {
            texOff &= 255;
        }
        for (int[] w : l.walls) {
            if (w[1] > 0) {
                g.setS32(w[1] + 10, w[2] + texOff);
                g.setS32(w[1] + 20, floor);
            }
        }
    }
}
