package ab3d.engine;

import ab3d.data.BinReader;
import ab3d.data.Level;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code SwitchRoutine}, transcribed from source/anims.
 *
 * Eight switches a level, fourteen bytes each, and each one owns a bit of
 * {@code Conditions} -- the bit four above its own index, so the eight of them
 * cover bits four to eleven. That is what the locked doors are waiting on.
 *
 * A switch is pressed by standing within sixty units of it with the action key,
 * where "it" is the midpoint of two consecutive level points. Pressing toggles
 * the bit and the graphic together: the wall record it names has its texture set
 * to eleven and one bit of its tile flipped, which is how the lever is seen up
 * or down.
 *
 * Some switches let go on their own. When the record's auto byte is set, a
 * counter runs down by four times the frames elapsed, and on reaching zero the
 * bit is cleared and the graphic returns -- so those doors stay open only while
 * the timer lasts.
 *
 * Bits zero to three are not reachable from here. Doors in the shipped levels
 * ask for those too, and they must come from somewhere else, most likely the
 * keys the pickup sheet carries.
 */
public final class Switches {

    /** Eight of them, walked with a counted loop. */
    public static final int COUNT = 8;
    /** The size of one switch record, in bytes. */
    private static final int RECORD = 14;
    /** Sixty squared, against the squared distance as a long: how close the player must stand. */
    private static final int REACH = 60;
    /** Four added to the switch's index: the first bit of Conditions a switch owns. */
    public static final int FIRST_BIT = 4;
    /** The word at four of the wall record: the texture a pressed switch takes. */
    private static final int SWITCH_TEXTURE = 11;
    /** The tile word keeps only bits two to five, and bit one is set when on. */
    private static final int TILE_KEEP = 0x3c, TILE_ON = 2;

    /** One switch, as the record holds it. */
    public static final class Switch {
        public int at;
        /** Negative in the first word means there is no switch here. */
        public int present;
        /** Whether it lets go on its own, and the counter that does it. */
        public boolean auto;
        public int timer;
        /** The point pair it sits between. */
        public int point;
        /** The graphics record whose tile and texture it changes. */
        public int facePtr;
        /** Whether it is on. */
        public boolean on;
        /** Which bit of {@code Conditions} it owns. */
        public int bit;
    }

    private final Level lv;
    /** Sample ten, at volume fifty. */
    public Sound sound = Sound.SILENT;
    private final BinReader g;
    public final List<Switch> switches = new ArrayList<>();

    public Switches(Level level) {
        this.lv = level;
        this.g = level.graphics.data;
        int at = lv.graphics.switchDataOffset;
        for (int i = 0; i < COUNT; i++, at += RECORD) {
            if (!g.inRange(at, RECORD)) {
                break;
            }
            Switch sw = new Switch();
            sw.at = at;
            sw.present = g.s16(at);
            sw.auto = g.u8(at + 2) != 0;
            sw.timer = g.u8(at + 3);
            sw.point = g.s16(at + 4);
            sw.facePtr = g.s32(at + 6);
            sw.on = g.u8(at + 10) != 0;
            sw.bit = FIRST_BIT + i;
            switches.add(sw);
        }
    }

    /**
     * Runs every switch for one frame.
     *
     * @param conditions the current {@code Conditions}
     * @return what it becomes
     */
    public int update(int conditions, int frames, int px, int pz, boolean spaceTapped) {
        for (Switch sw : switches) {
            // p1_SpaceIsPressed: only this half looks at whether the switch is
            // there (a negative first word goes to .NotCloseEnough)
            if (spaceTapped && sw.present >= 0 && within(sw, px, pz)) {
                // the state byte inverted: the press toggles the state, the bit and the tile
                sw.on = !sw.on;
                paint(sw);
                conditions ^= 1 << sw.bit;         // the bit flipped
                sw.timer = 0;                      // the counter byte cleared
                g.setU8(sw.at + 3, 0);
                g.setU8(sw.at + 10, sw.on ? 0xff : 0);
                sound.play(Sound.SWITCH, 0, 0, 50, 0xfc, true);
                // and on to backtoend: the release countdown starts this pass
            }

            // backtoend: the auto-release
            if (!sw.auto || !sw.on) {
                continue;                          // not auto, or not on
            }
            int step = (short) (Math.max(1, frames) * 4);   // doubled twice, as a word
            sw.timer = (sw.timer - step) & 0xff;   // a byte subtraction that wraps
            g.setU8(sw.at + 3, sw.timer);
            if (sw.timer != 0) {
                continue;                          // not nought: nobutt
            }
            sw.on = false;                         // the state byte cleared
            g.setU8(sw.at + 10, 0);
            paint(sw);
            conditions &= ~(1 << sw.bit);          // the bit cleared
            sound.play(Sound.SWITCH, 0, 0, 50, 0xfc, true);
        }
        return conditions;
    }

    /**
     * Sixty squared, as a long: the player against the switch's own position.
     *
     * The switch sits at the midpoint of two consecutive points, and the test is
     * on the squared distance so no root is taken.
     */
    private boolean within(Switch sw, int px, int pz) {
        int i = sw.point;
        if (i < 0 || i + 1 >= lv.numPoints) {
            return false;
        }
        int mx = (short) (lv.pointX[i] + lv.pointX[i + 1]) >> 1;
        int mz = (short) (lv.pointZ[i] + lv.pointZ[i + 1]) >> 1;
        long dx = (short) (mx - px);
        long dz = (short) (mz - pz);
        return dx * dx + dz * dz < (long) REACH * REACH;
    }

    /** The lever's own graphic: texture eleven, and one bit of the tile. */
    private void paint(Switch sw) {
        if (sw.facePtr <= 0 || !g.inRange(sw.facePtr, 6)) {
            return;
        }
        g.setS16(sw.facePtr + 4, SWITCH_TEXTURE);
        int tile = g.s16(sw.facePtr) & TILE_KEEP;
        g.setS16(sw.facePtr, sw.on ? tile | TILE_ON : tile);
    }
}
