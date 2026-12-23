package ab3d.engine;

import ab3d.data.SpriteBank;
import ab3d.data.SpriteSheet;

/**
 * {@code DRAWINGUN} and {@code DRAWCHUNK}, transcribed from source/jg.s.
 *
 * The weapon in hand is drawn last of all, after every room, straight over
 * whatever the world left behind. It is not a sprite in the {@code BitMapObj}
 * sense: there is no projection, no depth and no scaling. It occupies the whole
 * width of the view and each column is read one word per row from the top of the
 * graphic, which is why it is a separate routine.
 *
 * The column walk is worth noting because it confirms the view's shape from a
 * second direction: {@code DRAWCHUNK} advances four bytes a column and is called
 * three times with thirty-two columns each, with the destination moved four bytes on between
 * the calls. That extra slot is the gap {@code xtocopx} steps over.
 *
 * master.s has none of this -- its {@code jumpoutofrooms} returns at once.
 */
public final class GunDraw {

    /** {@code Objects+9*16}: the weapon graphics always come from slot nine. */
    public static final int SLOT = 9;
    /** {@code DRAWCHUNK} is called three times with 32 columns each. */
    private static final int CHUNKS = 3, PER_CHUNK = 32;
    /** 78 less the gun's offset, in 16 bits: the last row a column reaches. */
    static final int LAST_ROW = 78;


    private final EngineState s;
    private final SpriteBank bank;
    /**
     * {@code GunAnims}: the frame each step of a weapon's animation shows.
     *
     * Read from the source rather than written out here, because two of the
     * six lists are made of runs of a repeated word -- the shotgun's is sixty-four
     * entries from four of them -- and a hand copy of those is a guess.
     */
    private final ab3d.data.GunAnims anims;

    /** Counters for checking. */
    public int columnsDrawn, pixelsWritten, blankColumns;

    public GunDraw(EngineState state, SpriteBank bank,
                   ab3d.data.GunAnims anims) {
        this.s = state;
        this.bank = bank;
        this.anims = anims;
    }

    /** Byte seven of the gun's eight-byte entry, into {@code MaxFrame}: where a shot starts the count. */
    public int animLength(int gun) {
        return anims.maxFrame(gun);
    }

    /**
     * Draws the weapon in hand.
     *
     * @param gun   {@code PLR1_GunSelected}
     * @param frame {@code PLR1_GunFrame}, a step within that weapon's animation
     */
    public void draw(int gun, int frame) {
        columnsDrawn = 0;
        pixelsWritten = 0;
        blankColumns = 0;

        int[] steps = anims.frames(gun);
        if (gun < 0 || steps.length == 0) {
            return;                                   // an empty entry, two null longs: no weapon here
        }
        SpriteSheet sheet = bank.sheet(SLOT);
        if (sheet == null) {
            return;
        }

        // a word per step: the frame this step of the animation shows
        int step = steps[Math.floorMod(frame, steps.length)];
        // a word per gun from GUNYOFFS, read from the source like the
        // animations: a hand copy here once had the shotgun at row 0, twenty
        // rows too high
        int yoff = anims.yOffset(gun);

        // gun times four plus the frame, 16-bit, into a table of four-byte entries
        SpriteBank.Frame f = bank.frame(SLOT, gun * 4 + step);
        if (f == null) {
            return;
        }
        int column = f.ptrOffset() / 4;               // the graphic pointer moved on by it

        int rows = LAST_ROW - yoff;                   // the countdown loop runs rows + 1 times
        if (rows < 0) {
            return;
        }

        for (int c = 0; c < CHUNKS * PER_CHUNK; c++) {
            if (sheet.isBlank(column + c)) {
                blankColumns++;                       // a null column pointer: skipped
                continue;
            }
            columnsDrawn++;
            int at = s.rowStart(yoff) + EngineState.columnWord(c);
            for (int r = 0; r <= rows; r++) {
                // The graphic is read straight down, one word a row
                int pixel = sheet.pixel(column + c, r);
                if (pixel != SpriteSheet.TRANSPARENT
                        && at >= 0 && at < s.screen.length) {
                    s.screen[at] = (short) sheet.colour(0, pixel);
                    pixelsWritten++;
                }
                at += EngineState.ROW_WORDS;          // one row on: 104 longs
            }
        }
    }
}
