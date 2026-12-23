package ab3d.engine;

import ab3d.data.BuiltTables;
import ab3d.data.GameData;
import ab3d.data.WadTexture;

import java.io.IOException;

/**
 * {@code scrdrawlop} and {@code ScreenWallstripdraw}, transcribed from
 * source/wallroutine3.chipmem.
 *
 * This is where a wall finally reaches the buffer. For each column the divider
 * emitted it picks the texture strip, clips the run of rows against the current
 * clip bounds, and walks down writing one colour word per row.
 *
 * Two tables carry the arithmetic:
 *
 * <ul>
 *   <li>{@code xtocopx}, 96 words, turns a column into a byte offset. Its step is
 *       a constant 4, which with the 416-byte row stride makes 104 four-byte
 *       slots per row, of which the view uses 96.</li>
 *   <li>{@code constantfile}, 8191 entries of two longwords indexed by depth,
 *       gives the vertical texture walk. The first is the step per screen row and
 *       the second the value at row zero, and they are built so that
 *       {@code base + 40 * step} comes out at 2^21 whatever the depth: the
 *       texture is anchored at the horizon, and only how fast it runs away from
 *       there depends on distance. The table is a rounded version of that
 *       relation rather than an exact one -- it is off by up to 64 in 2^21, and
 *       exact for about seventy percent of depths -- so the table is read rather
 *       than the relation recomputed.</li>
 * </ul>
 *
 * The texel itself is one of three five-bit fields packed into a word, chosen by
 * the remainder the divide-by-three table yields -- {@code drawwallPACK0},
 * {@code PACK1} and {@code PACK2}.
 */
public final class StripDraw {

    /** Brightness is clamped to this before indexing the shade table. */
    static final int MAX_BRIGHT = 64;

    /**
     * {@code ffscrpickhowbright}, the {@code SCALE} macro's table: a brightness
     * becomes a palette row at {@code 64 * ((i + 1) / 2)}, so two brightness
     * steps share a row, and it saturates at row 31. Reading it as a proportion
     * of the range instead is off by a row over much of the scale.
     */
    static int shadeRowFor(int bright) {
        int row = (bright + 1) / 2;
        return Math.min(row, WadTexture.SHADES - 1);
    }
    /** Row at which the texture walk is anchored, the forty added to every row. */
    private static final int ANCHOR_ROW = EngineState.CENTRE_Y;

    private final EngineState s;
    /** {@code scrintocop}: column to byte offset. */
    private final short[] xToCop;
    /** {@code constantfile}: step and base of the vertical walk, per depth. */
    private final int[] stepByDepth;
    private final int[] baseByDepth;

    /** Rows written by the last run, for checking. */
    public int rowsWritten;
    /** Columns skipped because the clip left nothing to draw. */
    public int columnsClippedAway;
    /** Rows written per screen column, cleared by the caller each frame. */
    public final int[] rowsPerColumn = new int[EngineState.VIEW_COLUMNS];

    public StripDraw(EngineState state, GameData game) throws IOException {
        this.s = state;

        int[] x = BuiltTables.xToCopX();
        xToCop = new short[x.length];
        for (int i = 0; i < xToCop.length; i++) {
            xToCop[i] = (short) x[i];
        }

        byte[] c = game.bytes("constantfile");
        int n = c.length / 8;
        stepByDepth = new int[n];
        baseByDepth = new int[n];
        for (int i = 0; i < n; i++) {
            stepByDepth[i] = readInt(c, i * 8);
            baseByDepth[i] = readInt(c, i * 8 + 4);
        }
    }

    /**
     * Draws every column the divider produced for one strip.
     *
     * @param sd   the per-column list
     * @param tex  the wall's texture
     * @param w    the wall record, for its masks, tile and vertical offset
     */
    public void run(ScreenDivide sd, WadTexture tex, WallDraw.Wall w) {
        rowsWritten = 0;
        columnsClippedAway = 0;
        if (tex == null) {
            return;
        }
        int height = w.valAnd + 1;
        int strips = tex.stripCount(height);
        if (strips <= 0) {
            return;
        }

        for (int i = 0; i < sd.count; i++) {
            int column = sd.columnAt[i];
            if (column < 0 || column >= xToCop.length) {
                continue;
            }

            // the texture column, wrapped and offset by the tile
            int u = (sd.texColumnAt[i] >> 16) & w.horAnd;
            int index = (short) (u + w.fromTile);
            int strip = Math.floorMod(index / 3, strips);
            int sub = Math.floorMod(index, 3);

            int depth = sd.depthAt[i] >> 16;
            int top = sd.topAt[i] >> 16;
            int bottom = sd.bottomAt[i] >> 16;

            // The gouraud term is a signed byte, so it is limited to -128..127
            // and wraps past that; taking the whole word lets a bright wall run
            // away instead of wrapping as it should.
            int bright = (depth >> 7) + (byte) (sd.brightAt[i] >> 16);
            int shadeRow = shadeRowFor(Math.max(0, Math.min(MAX_BRIGHT, bright)));

            drawColumn(column, top, bottom, depth, strip, sub, height, shadeRow, tex, w);
        }
    }

    /**
     * {@code ScreenWallstripdraw}: clips one column's run of rows and walks it.
     */
    private void drawColumn(int column, int top, int bottom, int depth,
                            int strip, int sub, int height, int shadeRow,
                            WadTexture tex, WallDraw.Wall w) {
        if (bottom < s.topClip || top > s.botClip) {
            columnsClippedAway++;
            return;
        }
        int start = Math.max(top, s.topClip);
        int end = Math.min(bottom, s.botClip);
        if (end <= start) {
            columnsClippedAway++;
            return;
        }

        depth = Math.max(0, Math.min(depth, stepByDepth.length - 1));
        int step = stepByDepth[depth];
        int base = baseByDepth[depth];

        // the walk starts at the clipped top row and takes in the bottom one
        int v = base + start * step;

        // the screen pointer steps on by the timeslarge long for the start
        // row: the table starts at one row down, and the counted loop that
        // picks the rows takes one off the count -- so the
        // texture of rows start..end-1 lands on screen rows start+1..end,
        // level with the floor, which is drawn from frompt+104*4*41
        int screen = s.rowStart(start + 1) + (xToCop[column] & 0xffff) / 2;
        for (int row = start; row < end; row++) {
            int texelRow = ((v >> 16) + w.totalYoff) & w.valAnd;
            int texel = tex.texel(strip, texelRow, height, sub);
            if (screen >= 0 && screen < s.screen.length) {
                s.screen[screen] = (short) tex.colour(shadeRow, texel);
                if (column >= 0 && column < rowsPerColumn.length) {
                    rowsPerColumn[column]++;
                }
            }
            screen += EngineState.ROW_WORDS;
            v += step;
            rowsWritten++;
        }
    }

    private static int readInt(byte[] b, int o) {
        return ((b[o] & 0xff) << 24) | ((b[o + 1] & 0xff) << 16)
             | ((b[o + 2] & 0xff) << 8) | (b[o + 3] & 0xff);
    }

    /** Anchor value the table is built around, kept for the check tool. */
    public int anchorAt(int depth) {
        int d = Math.max(0, Math.min(depth, stepByDepth.length - 1));
        return baseByDepth[d] + ANCHOR_ROW * stepByDepth[d];
    }
}
