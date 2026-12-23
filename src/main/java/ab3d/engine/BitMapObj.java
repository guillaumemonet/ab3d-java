package ab3d.engine;

import ab3d.data.BuiltTables;
import ab3d.data.GameData;
import ab3d.data.GameObject;
import ab3d.data.SpriteBank;
import ab3d.data.SpriteSheet;

import java.io.IOException;

/**
 * {@code BitMapObj}, transcribed from source/objdraw3.chipram.
 *
 * One sprite, from its object record to the view buffer. The routine does its
 * own setup -- projection, brightness, scaling, clipping -- so everything from
 * the label down to {@code objbehind} lives here; only the depth sort that
 * chooses the order belongs to {@link ObjDraw}.
 *
 * Three tables drive it:
 *
 * <ul>
 *   <li>{@code consttab}, which is {@code constantfile} -- the same included file
 *       {@link StripDraw} reads for walls, viewed differently. Here only the
 *       first longword of each eight-byte entry is used, as a 16.16 step, and
 *       the index is not a depth but {@code z * 2 * texels / scale}: how far the
 *       sprite advances through its graphic per screen pixel.</li>
 *   <li>{@code objintocop}, which is {@code XTOCOPX} again: column to byte
 *       offset, step 4.</li>
 *   <li>{@code objscalecols}, seventy-four words mapping a brightness to one of
 *       fifteen palette rows. It is flat at both ends -- the first two entries
 *       share row 0 and the last twenty share row 14 -- with four entries per
 *       row in between.</li>
 * </ul>
 *
 * The pixel fetch is the same three-pixels-per-word packing the walls use, but
 * selected differently: a wall takes the remainder of a divide by three, while a
 * sprite column carries its variant in the top byte of its pointer-table entry.
 * A zero entry is a blank column and index zero is transparent, so a sprite gets
 * its shape from the graphic rather than from a mask.
 */
public final class BitMapObj {

    /** {@code objscalecols}: brightness to palette row. */
    private static final int[] OBJ_SCALE_COLS = buildScaleCols();

    private static int[] buildScaleCols() {
        int[] t = new int[74];
        int at = 0;
        for (int i = 0; i < 2; i++) {
            t[at++] = 0;
        }
        for (int level = 1; level <= 13; level++) {
            for (int i = 0; i < 4; i++) {
                t[at++] = level;
            }
        }
        while (at < t.length) {
            t[at++] = 14;
        }
        return t;
    }

    /** Depth at or below which an object is not drawn. */
    private static final int MIN_DEPTH = 50;

    private final EngineState s;
    private final SpriteBank bank;
    /** {@code objintocop}: column to byte offset. */
    private final short[] objIntoCop;
    /** First longword of each {@code consttab} entry, a 16.16 step. */
    private final int[] constStep;

    /** {@code objclipt} and {@code objclipb}, the vertical window for one sprite. */
    public int objClipT, objClipB;
    /** {@code leftclipb} and {@code rightclipb}, copied from the wall clip. */
    public int leftClipB, rightClipB;

    /** Counters for checking. */
    public int pixelsWritten, columnsDrawn, blankColumns;
    /** Rows whose fetch fell before or past the stored graphic. */
    public int rowsBefore, rowsPast;
    /** Pixel fetches the last call made, whatever came back. */
    public int rowsFetched;
    /** The last call's working values, for probing. */
    public int lastDepth, lastColumn, lastHoriz, lastVert, lastStartRow, lastRows, lastShade;
    /** Why the last call drew nothing, or null when it drew. */
    public String rejectedBy;

    public BitMapObj(EngineState state, SpriteBank bank, GameData game) throws IOException {
        this.s = state;
        this.bank = bank;

        int[] x = BuiltTables.xToCopX();
        objIntoCop = new short[x.length];
        for (int i = 0; i < objIntoCop.length; i++) {
            objIntoCop[i] = (short) x[i];
        }

        byte[] c = game.bytes("constantfile");
        constStep = new int[c.length / 8];
        for (int i = 0; i < constStep.length; i++) {
            int o = i * 8;
            constStep[i] = ((c[o] & 0xff) << 24) | ((c[o + 1] & 0xff) << 16)
                         | ((c[o + 2] & 0xff) << 8) | (c[o + 3] & 0xff);
        }
    }

    /**
     * Draws one sprite.
     *
     * @param o    the object record
     * @param ty3d the top of the room part the object stands in, and
     * @param by3d its bottom; {@link ObjDraw} picks the pair before calling
     * @return true when something reached the buffer
     */
    public boolean draw(GameObject o, int ty3d, int by3d) {
        pixelsWritten = 0;
        columnsDrawn = 0;
        blankColumns = 0;
        rowsBefore = 0;
        rowsPast = 0;
        rowsFetched = 0;
        rejectedBy = null;

        leftClipB = s.leftClip;
        rightClipB = s.rightClip;

        // slot and frame read as one number, whose sign marks a glass object
        if (o.slot < 0) {
            return reject("glassobj");
        }

        int point = o.pointIndex;
        if (point < 0 || point >= s.objRotZ.length) {
            return reject("nopoint");
        }
        int depth = s.objRotZ[point];
        if (depth <= MIN_DEPTH) {
            return reject("tooclose");
        }

        // The room top and bottom, projected, then clamped to the wall clip
        int roomTop = (short) (Fixed.divide(ty3d - s.yoff, depth) + EngineState.CENTRE_Y);
        if (roomTop >= s.botClip) {
            return reject("toplow");
        }
        objClipT = Math.max(roomTop, s.topClip);
        int roomBottom = (short) (Fixed.divide(by3d - s.yoff, depth) + EngineState.CENTRE_Y);
        if (roomBottom <= s.topClip) {
            return reject("bothigh");
        }
        objClipB = Math.min(roomBottom, s.botClip);

        // Past the end of its table the original reads its own code; the tail is
        // flat at row 14, so clamping gives the same answer for every depth the
        // projection can actually produce.
        int bright = Math.max(0, (short) ((depth >> 7) + o.brightness));
        int shade = shadeRowFor(bright);

        // the middle of the sprite, its size, and so its top left corner
        int midRow = (short) (Fixed.divide((o.height << 7) - s.yoff, depth)
                              + EngineState.CENTRE_Y - 1);
        int midColumn = (short) (Fixed.divide(s.objScaledX[point], depth)
                                 + EngineState.CENTRE_X);
        int halfWidth = (o.widthScale << 7) / depth;
        int halfHeight = (o.heightScale << 7) / depth;
        int left = (short) (midColumn - halfWidth);
        int top = (short) (midRow - halfHeight);
        if (left >= rightClipB) {
            return reject("offright");
        }
        if (top >= objClipB) {
            return reject("offbottom");
        }
        int width = halfWidth * 2;
        int height = halfHeight * 2;

        SpriteSheet sheet = bank.sheet(o.slot);
        if (sheet == null) {
            return reject("nosheet");
        }
        SpriteBank.Frame frame = bank.frame(o.slot, o.frame);
        if (frame == null) {
            return reject("noframe");
        }
        int firstColumn = (short) frame.ptrOffset() / 4;

        // how far the graphic moves per screen pixel, each way, as 16.16
        int columnStep = stepFor(depth, o.spriteWidth, o.widthScale);
        int rowStep = stepFor(depth, o.spriteHeight, o.heightScale);

        // Clip to the top and bottom of what is visible
        int rowsSkipped = 0;
        if (top < objClipT) {
            rowsSkipped = objClipT - top;
            height -= rowsSkipped;
            if (height <= 0) {
                return reject("clippedout");
            }
            top = objClipT;
        }
        height = Math.min(height, objClipB - top);
        if (height <= 0) {
            return reject("noheight");
        }

        // Left edge: the columns skipped still move through the graphic
        if (left < leftClipB) {
            int skipped = leftClipB - left;
            width -= skipped;
            if (width <= 0) {
                return reject("clippedleft");
            }
            firstColumn += (short) ((long) skipped * columnStep >> 16);
            left = leftClipB;
        }

        // Right edge. A sprite that stops short of it is drawn a column wider
        // than its width, which is how the original counts.
        int past = left + width - rightClipB;
        int columns = past >= 0 ? width - past : width + 1;

        // The row the graphic starts at: what was clipped off the top, plus the
        // frame's own offset, plus half a texel
        int firstRow = (short) (((long) rowsSkipped * rowStep >> 16) + frame.downStrip());

        lastDepth = depth;
        lastColumn = firstColumn;
        lastHoriz = columnStep;
        lastVert = rowStep;
        lastStartRow = firstRow;
        lastRows = height;
        lastShade = shade;

        int topRow = s.rowStart(top + 1);      // ontoscr starts at 104*4: a row down
        int across = 0;                        // 16.16
        for (int c = left; c < left + columns && c < objIntoCop.length; c++) {
            int column = firstColumn + (across >> 16);
            across += columnStep;
            if (sheet.isBlank(column)) {
                blankColumns++;
                continue;
            }
            drawStrip(sheet, column, topRow + objIntoCop[c] / 2, firstRow, rowStep,
                      height, shade);
            columnsDrawn++;
        }
        return pixelsWritten > 0;
    }

    /** One column of the graphic, walked down in 16.16 from half a texel in. */
    private void drawStrip(SpriteSheet sheet, int column, int screen,
                           int firstRow, int rowStep, int rows, int shade) {
        int at = (firstRow << 16) + 0x8000;
        for (int r = 0; r < rows; r++) {
            int row = at >> 16;
            at += rowStep;
            int where = sheet.rowPlacement(column, row);
            if (where < 0) {
                rowsBefore++;
            } else if (where > 0) {
                rowsPast++;
            }
            rowsFetched++;
            int pixel = sheet.pixel(column, row);
            int colour = pixel == SpriteSheet.TRANSPARENT ? -1
                         : sheet.colour(shade, pixel);
            // -1 is "no colour for this", not a colour: written as it stood it
            // was white, every colour bit set, and a sheet without its palette drew solid white
            if (colour >= 0 && screen >= 0 && screen < s.screen.length) {
                s.screen[screen] = (short) colour;
                pixelsWritten++;
            }
            screen += EngineState.ROW_WORDS;
        }
    }

    /**
     * How far a graphic moves for one screen pixel along one axis, as 16.16.
     *
     * The table is indexed by how many half texels of the graphic there are to a
     * unit of its size on screen.
     */
    private int stepFor(int depth, int texels, int scale) {
        if (scale == 0) {
            return 0;
        }
        int index = (texels * 2 * depth / scale) & 0xffff;
        return constStep[Math.min(index, constStep.length - 1)];
    }

    /** The palette row for a brightness of nought or more. */
    static int shadeRowFor(int bright) {
        return OBJ_SCALE_COLS[Math.min(bright, OBJ_SCALE_COLS.length - 1)];
    }

    private boolean reject(String why) {
        rejectedBy = why;
        return false;
    }
}
