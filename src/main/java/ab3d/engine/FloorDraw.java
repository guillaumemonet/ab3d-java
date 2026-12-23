package ab3d.engine;

import ab3d.data.BinReader;
import ab3d.data.FloorTexture;

/**
 * {@code itsafloordraw}, transcribed from source/master.s.
 *
 * A floor or ceiling is a polygon at one height. The routine first decides
 * whether any of it can be seen, then classifies each corner, then walks the
 * edges into span tables, and finally fills those spans from the floor sheet.
 *
 * Two things about it are worth stating up front.
 *
 * The eye height is scaled differently here than for walls: the setup keeps
 * {@code flooryoff = yoff * 4} where the wall path uses {@code wallyoff = yoff &
 * 63}. Mixing the two puts a floor at the wrong distance.
 *
 * The span filler, {@code doacrossline}, is not assembly in the source tree at
 * all -- it is a 960-byte binary blob, and newsource has no readable equivalent.
 * Disassembling it shows straight-line code with no return: 96 entries, one per
 * view column, each reading the byte already at that screen slot, looking it up
 * in a palette and writing back a colour word. The caller jumps in at the entry
 * for its first column and falls through to the end, which is how it draws a run
 * of exactly the right length.
 *
 * Which palette each column uses alternates between three in a fixed pattern --
 * ordered dithering that smooths the brightness gradient along a span. That
 * pattern is data, not logic, so it is captured here rather than invented.
 */
public final class FloorDraw {

    /** Which surface to draw. A mask: water passes as both. */
    public static final int FLOOR = 1, ROOF = 2;

    /** Where the corners of a surface fall on the screen. */
    public static final class Corners {
        /** At least one corner is on screen, or behind the viewer. */
        public boolean anyVisible;
        /** A corner falls off the left. */
        public boolean offLeft;
        /** A corner falls off the right. */
        public boolean offRight;
        /** {@code anyclipping}: something needs clipping. */
        public boolean anyClipping;
    }

    /** What the setup decided before any drawing. */
    public static final class Setup {
        /** False when one of the early tests rejected the surface. */
        public boolean visible;
        /** {@code above}: set when a ceiling is being drawn from below. */
        public boolean above;
        /** {@code bottomline}: rows between the horizon and the clip edge. */
        public int bottomLine;
        /** {@code ypos}: the plane's height above the eye, scaled by 64. */
        public int ypos;
        /** {@code minz}: depth of the furthest visible row. */
        public int minZ;
        /** {@code distaddr}: the unscaled height difference. */
        public int distAddr;
        /** Number of corners the record carries. */
        public int sides;
        /** Bytes the record occupies, so the dispatch can step over it. */
        public int recordBytes;
        /** Which test rejected it, for checking. */
        public String rejectedBy;
    }

    private final EngineState s;

    public FloorDraw(EngineState state) {
        this.s = state;
    }

    /**
     * The opening of the routine: the tests that can reject the surface outright,
     * and the values the rest of it works from.
     *
     * @param kind {@link #FLOOR} or {@link #ROOF}
     * @param at   offset of the record, just past its type word
     */
    public Setup setup(BinReader g, int at, int kind) {
        Setup r = new Setup();
        int height = g.s16(at);
        r.sides = g.s16(at + 2);
        r.recordBytes = 4 + 2 * r.sides + 10;

        // The RTG build rejects a surface outside the room part before doing any
        // other work; master.s has neither test.
        int inRoom = height << 6;
        if (inRoom < s.topOfRoom) {
            return reject(r, "above the room");
        }
        if (inRoom > s.botOfRoom) {
            return reject(r, "below the room");
        }
        if (s.leftClip >= s.rightClip) {
            return reject(r, "no columns to draw");
        }
        int clipRows = s.botClip - EngineState.CENTRE_Y;
        if (clipRows <= 0) {
            return reject(r, "clip leaves no rows below the horizon");
        }

        int below = (short) (height - s.floorYoff);
        if (below == 0) {
            return reject(r, "plane at eye height");
        }
        if (below < 0) {
            // The kind is a mask, not a number, so a surface marked as both floor
            // and roof passes this test as well as the one under it. master.s
            // compares for equality here and would reject it.
            if ((kind & ROOF) == 0) {
                return reject(r, "floor above the eye");
            }
            clipRows = EngineState.CENTRE_Y - s.topClip;
            if (clipRows <= 0) {
                return reject(r, "clip leaves no rows above the horizon");
            }
            r.above = true;
            below = (short) -below;
        } else if ((kind & FLOOR) == 0) {
            return reject(r, "roof below the eye");
        }

        r.distAddr = below;
        r.ypos = below * 64;
        r.minZ = Fixed.divide(r.ypos, clipRows);
        r.bottomLine = clipRows;
        r.visible = true;
        return r;
    }

    private static Setup reject(Setup r, String why) {
        r.rejectedBy = why;
        return r;
    }

    /**
     * {@code cornerprocessloop}: classifies every corner of the polygon.
     *
     * A corner behind the viewer counts as visible and forces clipping; one in
     * front is placed against the clip columns. The surface is drawn when any
     * corner is on screen, or when corners fall off both sides at once, which is
     * the polygon spanning the whole view.
     */
    public Corners classifyCorners(BinReader g, int at, Setup setup) {
        Corners c = new Corners();
        for (int i = 0; i <= setup.sides; i++) {
            int point = g.s16(at + 4 + i * 2);
            if (point < 0 || point >= s.onScreen.length) {
                continue;
            }
            if (s.depth(point) <= 0) {
                c.anyVisible = true;
                c.anyClipping = true;
                continue;
            }
            int column = s.onScreen[point];
            if (column <= s.leftClip) {
                c.offLeft = true;
                c.anyClipping = true;
            } else if (column >= s.rightClip) {
                c.offRight = true;
                c.anyClipping = true;
            } else {
                c.anyVisible = true;
            }
        }
        return c;
    }

    /**
     * Whether a surface with these corners can show at all.
     *
     * The second test draws when the two off-screen flags <em>agree</em>, not
     * only when both are set: corners falling off both sides at once means the
     * polygon spans the view. Requiring both to be true instead would also
     * reject the case where neither is, which the exclusive-or lets through.
     */
    public static boolean shouldDraw(Corners c) {
        return c.anyVisible || c.offLeft == c.offRight;
    }

    /** Span tables: the left and right screen column of each row. */
    public final int[] leftSide = new int[EngineState.VIEW_ROWS + 2];
    public final int[] rightSide = new int[EngineState.VIEW_ROWS + 2];
    /**
     * {@code leftbrighttab} and {@code rightbrighttab}: the interpolated corner
     * brightness at each end of a row, filled alongside the side tables when the
     * Gouraud floor is on.
     */
    public final int[] leftBrightTab = new int[EngineState.VIEW_ROWS + 2];
    public final int[] rightBrightTab = new int[EngineState.VIEW_ROWS + 2];
    /** {@code gourfloor}: whether to carry brightness across the surface. */
    public boolean gouraud;
    /** {@code top} and {@code bottom}: the rows the polygon actually covers. */
    public int top, bottom;
    /** {@code drawit}: set once an edge contributed a span. */
    public boolean drawIt;
    /** Edges dropped because their clipping path is not transcribed yet. */
    public int edgesSkipped;

    /**
     * Where each edge ended up, so a surface that draws nothing can be told
     * apart from one the routine genuinely skips.
     */
    public int edgeBothBehind, edgeBadPoint, edgeOverflow, edgeClipFailed,
            edgeFlat, edgeDrawn;
    /** Smallest and largest corner depth seen against minZ, for scale checking. */
    public int depthMin, depthMax;

    /**
     * {@code sideloop}: walks each edge of the polygon into the span tables.
     *
     * An edge running down the screen fills the right table, one running up
     * fills the left after swapping its ends. Each is stepped with the routine's
     * own DDA: x advances by the whole part of {@code dx/dy} every row, and an
     * error accumulator carrying the remainder adds one more step when it goes
     * negative.
     *
     * The two walkers are not mirror images. The right one writes the column
     * before taking its step, the left one after, so a left edge sits one row
     * further on than a right edge would.
     */
    public void buildSpans(BinReader g, int at, Setup setup) {
        top = EngineState.VIEW_ROWS;
        bottom = -1;
        drawIt = false;
        edgesSkipped = 0;
        edgeBothBehind = 0;
        edgeBadPoint = 0;
        edgeOverflow = 0;
        edgeClipFailed = 0;
        edgeFlat = 0;
        edgeDrawn = 0;
        depthMin = Integer.MAX_VALUE;
        depthMax = Integer.MIN_VALUE;
        // The tables are only meaningful where this surface wrote them; the
        // original relies on top and bottom bounding that, but leaving stale
        // values behind makes a partial walk look like a malformed span.
        java.util.Arrays.fill(leftSide, Integer.MIN_VALUE);
        java.util.Arrays.fill(rightSide, Integer.MIN_VALUE);
        java.util.Arrays.fill(leftBrightTab, 0);
        java.util.Arrays.fill(rightBrightTab, 0);

        // The record repeats its first corner after the last, so the corners are
        // read in a line: wrapping modulo the count would quietly assume the
        // polygon closes on its first corner.
        int minZ = setup.minZ;
        for (int i = 0; i <= setup.sides; i++) {
            int a = g.s16(at + 4 + i * 2);
            int b = g.s16(at + 4 + (i + 1) * 2);
            if (a < 0 || a >= s.onScreen.length || b < 0 || b >= s.onScreen.length) {
                edgeBadPoint++;
                continue;
            }
            int depthA = s.depth(a);
            int depthB = s.depth(b);
            depthMin = Math.min(depthMin, Math.min(depthA, depthB));
            depthMax = Math.max(depthMax, Math.max(depthA, depthB));
            if (depthA <= minZ && depthB <= minZ) {
                edgeBothBehind++;
                continue;
            }

            // an end nearer than the nearest visible row is moved along the edge
            // to where that row is, and its brightness with it
            int brightA = cornerBright(a), brightB = cornerBright(b);
            int columnA, rowA, columnB, rowB;
            if (depthA > minZ) {
                columnA = s.onScreen[a];
                rowA = Fixed.divide(setup.ypos, depthA);
            } else {
                columnA = columnAtMinZ(a, b, minZ);
                rowA = setup.bottomLine;
                brightA = interpolate(brightA, brightB, minZ - depthB, depthA - depthB);
            }
            if (depthB > minZ) {
                columnB = s.onScreen[b];
                rowB = Fixed.divide(setup.ypos, depthB);
            } else {
                columnB = columnAtMinZ(b, a, minZ);
                rowB = setup.bottomLine;
                brightB = interpolate(brightB, brightA, minZ - depthA, depthB - depthA);
            }

            if (rowA == rowB) {
                edgeFlat++;
                continue;
            }
            edgeDrawn++;
            drawIt = true;
            // an edge running down the screen is a right-hand one
            if (rowB > rowA) {
                walkEdge(false, columnA, rowA, brightA, columnB, rowB, brightB);
            } else {
                walkEdge(true, columnB, rowB, brightB, columnA, rowA, brightA);
            }
        }
    }

    /**
     * Where an edge crosses the nearest visible depth, as a screen column.
     *
     * The rotated X is interpolated between the two ends in proportion to how far
     * {@code minZ} sits between their depths, shifted down by seven before the
     * multiply and back up after so the product stays in range, then projected.
     *
     * @param behind the end that is too near to draw
     * @param front  the end that is far enough
     */
    private int columnAtMinZ(int behind, int front, int minZ) {
        int depthFront = s.depth(front);
        int dx = (s.rotatedX[behind] - s.rotatedX[front]) >> 7;
        int x = interpolateStep(dx, minZ - depthFront, s.depth(behind) - depthFront);
        return (short) (Fixed.divide((x << 7) + s.rotatedX[front], minZ)
                        + EngineState.CENTRE_X);
    }

    /** {@code to}, plus {@code num / den} of the way from there to {@code from}. */
    private static int interpolate(int from, int to, int num, int den) {
        return (short) (interpolateStep(from - to, num, den) + to);
    }

    private static int interpolateStep(int delta, int num, int den) {
        return Fixed.divide(Fixed.mul(delta, num), den);
    }

    /** {@code PointBrightsPtr}: the corner brightness of the current storey. */
    private int cornerBright(int point) {
        if (point < 0) {
            return 0;
        }
        int[] tab = s.currentPointBright != null
                ? s.currentPointBright
                : (s.doUpper ? s.level.pointBrightUpper : s.level.pointBright);
        return point < tab.length ? tab[point] : 0;
    }

    /**
     * Steps one edge down the screen, from its upper end to its lower one.
     *
     * @param isLeft which of the two span tables it fills
     */
    private void walkEdge(boolean isLeft, int column, int fromRow, int fromBright,
                          int toColumn, int toRow, int toBright) {
        int[] table = isLeft ? leftSide : rightSide;
        int[] brightTab = isLeft ? leftBrightTab : rightBrightTab;
        top = Math.min(top, fromRow);
        bottom = Math.max(bottom, toRow);

        int rows = (short) (toRow - fromRow);
        int dx = (short) (toColumn - column);
        boolean goingLeft = dx < 0;
        int direction = goingLeft ? -1 : 1;
        if (goingLeft) {
            dx = (short) -dx;
        }
        if (isLeft) {
            column = (short) (column - 1);
        }

        // Whether the column is stored before or after it steps. It is not the
        // direction alone: the left table stores first when going right, the
        // right table when going left.
        boolean writeBefore = isLeft != goingLeft;

        int whole = (short) (dx / rows);
        int remainder = (short) (dx % rows);
        int error = rows;

        int bright = fromBright << 16;           // 16.16
        int brightStep = gouraud ? brightStep(toBright - fromBright, rows) : 0;

        for (int row = fromRow; row < fromRow + rows; row++) {
            if (row < 0 || row >= table.length) {
                break;
            }
            if (writeBefore) {
                table[row] = column;
            }
            if (gouraud) {
                brightTab[row] = bright >> 16;
                bright += brightStep;
            }
            int step = whole;
            error = (short) (error - remainder);
            if (error < 0) {
                error = (short) (error + rows);
                step++;
            }
            column = (short) (column + direction * step);
            if (!writeBefore) {
                table[row] = column;
            }
        }
    }

    /**
     * How much the brightness changes a row, as 16.16.
     *
     * The difference is scaled up by eleven bits before the division and by five
     * after. The first of those wraps inside the low sixteen bits with the sign
     * left standing above them, so a large corner difference comes out wrong --
     * which is what the original does and what the levels were lit against.
     */
    private static int brightStep(int difference, int rows) {
        int delta = (short) difference;
        int scaled = (delta & 0xffff0000) | ((delta << 11) & 0xffff);
        return Fixed.divide(scaled, rows) << 5;
    }

    /** One row of a surface, ready for the span filler. */
    public static final class Row {
        /** Row in the span tables, before it is turned into a screen row. */
        public int row;
        /** Screen columns the span covers, already clipped. */
        public int left, right;
        /** Depth at this row: {@code ypos / row}. */
        public int depth;
    }

    /** Rows the last fill produced. */
    public final java.util.List<Row> rows = new java.util.ArrayList<>();
    /**
     * {@code disttobot}: how many rows remain below the current one.
     *
     * {@code pastscale} sets it to {@code 39 - top} and each row drawn takes one
     * off, and the water ripple clamps its displacement against it so the sample
     * never reaches past the bottom of the surface. master.s does not compute it
     * at all.
     */
    public int distToBot;

    /** Rows dropped by the per-row column clip. */
    public int rowsClipped;

    /**
     * {@code pastscale} through {@code dofloor}: clips the row range, then walks
     * it building one span per row.
     *
     * A ceiling and a floor clip against different bounds -- the ceiling works
     * outward from the horizon towards {@code topclip} and walks up the screen,
     * the floor down towards {@code botclip} -- which is why the two branches are
     * kept apart rather than folded into one with a sign.
     *
     * The depth of a row is {@code ypos / row}, the inverse of the projection the
     * edge walk used, and the row is held at a minimum of one so the divide at
     * the horizon cannot blow up.
     */
    public void fillRows(Setup setup, Corners corners) {
        rows.clear();
        rowsClipped = 0;
        if (!drawIt) {
            return;
        }

        // the rows the clip leaves, counted from the horizon outwards
        int nearest, furthest;
        if (setup.above) {
            nearest = EngineState.CENTRE_Y - s.botClip;
            furthest = EngineState.CENTRE_Y - s.topClip;
            if (bottom < nearest) {
                return;
            }
        } else {
            nearest = s.topClip - EngineState.CENTRE_Y;
            furthest = s.botClip - EngineState.CENTRE_Y;
            if (bottom <= nearest) {
                return;
            }
        }
        if (top >= furthest) {
            return;
        }
        int from = Math.max(top, nearest);
        int to = Math.min(bottom, furthest);

        // doneclip: the first row is the divisor, or one if it is nought, then one more a row --
        // starting from the horizon the divisors run 1, 2, 3, otherwise they
        // are the row itself
        int first = Math.max(0, from);
        for (int row = first; row < to && row < leftSide.length; row++) {
            if (leftSide[row] == Integer.MIN_VALUE || rightSide[row] == Integer.MIN_VALUE) {
                rowsClipped++;
                continue;
            }
            // the right edge is exclusive, both ends clipped
            int left = Math.max(leftSide[row], s.leftClip);
            int right = Math.min((short) (rightSide[row] + 1), s.rightClip);
            if (right <= left) {
                rowsClipped++;
                continue;
            }

            Row out = new Row();
            out.row = row;
            out.left = left;
            out.right = right;
            out.depth = Fixed.divide(setup.distAddr * 64, first == 0 ? row + 1 : row);
            rows.add(out);
        }
    }

    /** Bytes per row of {@code floorscalecols}, from the {@code floorbright} table. */
    public static final int FLOOR_PALETTE_ROW_BYTES = 512;
    /** Rows that table can reach: its largest entry is {@code 512 * 14}. */
    public static final int FLOOR_SHADES = 15;

    /**
     * {@code FloorLine}'s shade selection.
     *
     * The brightness is the surface's own {@code lighttype}, a fixed bias of
     * five, and the row's depth divided by 64, clamped to 0..28. That index goes
     * through {@code floorbright}, which steps by {@code 512 * ((i + 1) / 2)} --
     * two brightness levels per palette row, as the wall table does with 64.
     *
     * The ceiling of 28 gives row 14, which is exactly the last row
     * {@code floorpalscaled} holds, so the two agree without clamping twice.
     */
    public static int floorShadeRow(int lightType, int depth) {
        int bright = (short) (lightType + 5) + (depth >> 8);
        bright = Math.max(0, Math.min(28, bright));
        return (bright + 1) / 2;
    }

    /** Where a span starts in the tile, and how far it steps per column. */
    public static final class Walk {
        /** Texture index at the span's first column: v in the high byte, u in the low. */
        public int start;
        /** World step per screen column, already scaled down by 64. */
        public int stepX, stepZ;
        /** The unshifted starting world position, kept for the smooth path. */
        public int smoothX, smoothZ;
    }

    /**
     * {@code pastfloorbright}: the horizontal walk across one span.
     *
     * A row is at a single depth, so one screen column is a fixed step in world
     * space: depth times cosine along x, minus depth times sine along z, shifted
     * by the surface's own scale. The starting point is pulled back by three
     * quarters of a step in one axis and three halves in the other, which is what
     * centres the sampling on the span rather than its edge.
     *
     * The index is built by masking x to 63 and z to 63 rows of 256 and merging
     * them into one word -- a 64 by 64 tile inside a plane 256 texels wide, which
     * is the shape the floor sheet actually has.
     *
     * @param depth the row's depth
     * @param scale the surface's {@code scaleval}
     */
    public Walk walkFor(int depth, int scale, int leftEdge) {
        Walk w = new Walk();
        int acrossX = scaled(Fixed.mul(depth, s.cosval), scale);
        int acrossZ = scaled(-Fixed.mul(depth, s.sinval), scale);
        int startX = -(acrossZ + threeQuarters(acrossX));
        int startZ = acrossX - threeQuarters(acrossZ);

        w.smoothX = (short) startX;
        w.smoothZ = (short) startZ;
        int u = ((startX >> 16) + s.sxoff) & 63;
        int v = ((startZ >> 8) + s.szoff) & (63 << 8);
        w.start = v | u;
        w.stepX = acrossX >> 6;
        w.stepZ = acrossZ >> 6;
        if (leftEdge != 0) {
            w.start = advance(w.start, w.stepX, w.stepZ, leftEdge);
        }
        return w;
    }

    /** The surface's own scale: a shift, up when positive and down when negative. */
    static int scaled(int value, int scale) {
        return scale >= 0 ? value << scale : value >> -scale;
    }

    private static int threeQuarters(int value) {
        return (value + (value >> 1)) >> 1;
    }

    /** Steps a packed index forward, wrapping u at 64 and v at 64 rows of 256. */
    public static int advance(int index, int stepX, int stepZ, int columns) {
        int u = (index & 0xff) + (stepX * columns >> 16);
        int v = ((index >> 8) & 0xff) + (stepZ * columns >> 16);
        return ((v & 63) << 8) | (u & 63);
    }

    /** Texture indices pass one leaves for pass two, one per column slot. */
    private final byte[] indexBuffer =
            new byte[EngineState.VIEW_COLUMNS * EngineState.VIEW_ROWS];
    /** Set where pass one actually wrote, so pass two converts nothing stale. */
    private final boolean[] written =
            new boolean[EngineState.VIEW_COLUMNS * EngineState.VIEW_ROWS];

    /** Columns each pass touched, for checking. */
    public int indicesWritten, coloursWritten;
    /** Colours written that came out black, and the indices behind them. */
    public int coloursBlack, indexZero;

    /**
     * A walk along one row of a surface, a screen column at a time.
     *
     * The position in the tile is whole texels, {@link #u} and {@link #v}, and
     * a sixteen-bit fraction of each. Stepping it is not two plain additions:
     * the whole parts share one sixteen-bit number, {@code v} in the high byte,
     * so a {@code u} that runs past its six bits carries on into {@code v}'s
     * byte; and when the fraction of {@code v} overflows, {@code v} moves on one
     * column late. Both are the original's, and both show in the texture.
     */
    public static final class RowWalk {
        private int uv, uFraction, vFraction;
        private final int uvStep, uFractionStep, vFractionStep;
        private boolean vOverflowed;

        private RowWalk(int x, int z, int stepX, int stepZ) {
            uv = ((z >> 8) & (63 << 8)) | ((x >> 16) & 63);
            uFraction = x & 0xffff;
            vFraction = z & 0xffff;
            uvStep = (((stepZ >> 8) & (63 << 8)) + (stepX >> 16)) & 0xffff;
            uFractionStep = stepX & 0xffff;
            vFractionStep = stepZ & 0xffff;
        }

        /** Texel across the tile, 0 to 63. */
        public int u() {
            return uv & 63;
        }

        /** Texel down the tile, 0 to 63. */
        public int v() {
            return (uv >> 8) & 63;
        }

        /** Both at once, {@code v} in the high byte. */
        public int packed() {
            return uv;
        }

        /** Moves on one column. */
        public void step() {
            uFraction += uFractionStep;
            int whole = uv + (uFraction >>> 16)
                      + (vOverflowed ? (uvStep + 256) & 0xffff : uvStep);
            uFraction &= 0xffff;
            vFraction += vFractionStep + (whole >>> 16);
            vOverflowed = vFraction > 0xffff;
            vFraction &= 0xffff;
            uv = whole & TILE_MASK;
        }
    }

    /**
     * Where a row starts in the tile, and how it steps: everything in
     * {@code pastfloorbright} before the pixel loop.
     *
     * A row is at a single depth, so the world moves a fixed amount across the
     * whole width of the screen, and a column is a sixty-fourth of that. The
     * start is three quarters of that width back along each axis, which is what
     * puts the sample at the middle of the leftmost texel, not on its corner.
     *
     * Kept apart so a check can drive the real arithmetic rather than a copy of
     * it -- two hand copies of this disagreed with each other once already, and
     * the copy was the one that was wrong.
     */
    public RowWalk rowWalk(int depth, int scaleVal, int leftEdge) {
        int acrossX = scaled(Fixed.mul(depth, s.cosval), scaleVal);
        int acrossZ = scaled(-Fixed.mul(depth, s.sinval), scaleVal);
        int x = s.sxoff - (acrossZ + threeQuarters(acrossX));
        int z = s.szoff + acrossX - threeQuarters(acrossZ);
        x += leftEdge * acrossX >> 6;
        z += leftEdge * acrossZ >> 6;
        return new RowWalk(x, z, acrossX >> 6, acrossZ >> 6);
    }

    /**
     * Pass one: walks each span writing the floor sheet's index for every column.
     *
     * The engine leaves these in the screen slots themselves -- each slot is four
     * bytes, so the index and the colour word that replaces it share the space --
     * and a second pass converts them. Keeping the indices in their own buffer
     * here does the same work without overlaying two meanings on one array.
     */
    public void writeIndices(FloorTexture sheet, Setup setup, int scaleVal, int tile) {
        writeIndices(sheet, setup, scaleVal, tile, null, 0);
    }

    /**
     * The same walk, but storing the water pattern instead of the floor index.
     *
     * {@code texturedwater} adds {@code wateroff} to the packed coordinate before
     * reading, which is what makes the pattern drift across the surface, and
     * reads a word rather than a byte. Only the high byte is kept: it is a level
     * from zero to fifteen.
     */
    public void writeIndices(FloorTexture sheet, Setup setup, int scaleVal, int tile,
                             ab3d.data.WaterTexture water, int waterOff) {
        indicesWritten = 0;
        indexZero = 0;
        java.util.Arrays.fill(written, false);

        for (Row r : rows) {
            RowWalk w = rowWalk(r.depth, scaleVal, r.left);
            int row = screenRow(r.row, setup);
            for (int x = r.left; x < r.right; x++, w.step()) {
                int index;
                if (water != null) {
                    int at = (w.packed() + waterOff) & TILE_MASK;
                    index = (water.pattern(at, waterOff / 8) >> 8) & 0x0f;
                } else {
                    index = sheet.index(w.u(), w.v(), tile);
                }
                if (index == 0) {
                    indexZero++;
                }
                int slot = slotOf(x, row);
                if (slot >= 0) {
                    indexBuffer[slot] = (byte) index;
                    written[slot] = true;
                    indicesWritten++;
                }
            }
        }
    }

    /**
     * {@code texturedwater}, as far as this build allows.
     *
     * The original reads a word from {@code waterfile}, keeps its high byte,
     * takes the low byte from the screen a few rows away and looks the pair up
     * in {@code brightentab}. The displacement is a sine of the depth whose
     * phase advances every frame, and that is what makes the surface ripple.
     *
     * The tint is left out, and not because it is hard. Every other palette in
     * this build holds twelve-bit colour -- {@code floorpalscaled} and
     * {@code darkenedcols} both do, with 270 and 2028 distinct values -- while
     * {@code brightentab} holds 224 distinct values, each one a single byte
     * repeated into a word. It is an eight-bit index table, so writing it into
     * the view buffer would put chunky indices where everything else puts RGB.
     * The water routine was not converted when the renderer was moved to RTG.
     * Rather than invent a tint, this displaces what is already beneath the
     * surface and leaves the colour alone.
     *
     * @param wtan  the ripple phase, advancing by 640 a frame
     */
    public void rippleWater(Setup setup, int wtan) {
        distToBot = EngineState.CENTRE_Y - 1 - top;
        for (Row r : rows) {
            int row = screenRow(r.row, setup);

            // how many rows away to look: a sine of the depth, weaker further off
            int phase = ((r.depth << 7) + wtan) & 8191;
            int away = (Fixed.divide(sineFor(phase), r.depth + 300) >> 6) + 2;
            // never past the bottom of the surface
            away = Math.min(away, distToBot - 1);
            distToBot--;

            int step = setup.above ? -away : away;
            int from = row + step;
            if (from < 0 || from >= EngineState.VIEW_ROWS) {
                continue;
            }

            int at = s.rowStart(row);
            int src = s.rowStart(from);
            for (int x = r.left; x < r.right; x++) {
                int here = at + EngineState.columnWord(x);
                int there = src + EngineState.columnWord(x);
                if (here < 0 || here >= s.screen.length
                        || there < 0 || there >= s.screen.length) {
                    continue;
                }
                int slot = slotOf(x, row);
                int level = slot >= 0 && written[slot] ? indexBuffer[slot] & 0x0f : 0;
                s.screen[here] = (short) darken(s.screen[there], level);
                coloursWritten++;
            }
        }
    }

    /**
     * Dims a refracted colour by the water pattern's level.
     *
     * This is the one step that is not the original's. Its {@code brightentab}
     * turns the level and the pixel beneath into a palette index, and this build
     * has no palette to put that index through, so the level is applied to the
     * colour directly instead: each nibble is scaled down by up to a half. The
     * pattern and the level are the engine's; only this arithmetic is a stand-in,
     * and {@link #WATER_DEPTH} is the knob for how heavy it looks.
     */
    static int darken(int colour, int level) {
        int scale = 16 - ((level * WATER_DEPTH) / 16);
        int r = (((colour >> 8) & 0xf) * scale) >> 4;
        int g = (((colour >> 4) & 0xf) * scale) >> 4;
        int b = ((colour & 0xf) * scale) >> 4;
        return (r << 8) | (g << 4) | b;
    }

    /** How far the water may dim what is under it, out of sixteen. */
    public static int WATER_DEPTH = 6;

    /** The engine's own sine table, set by the caller once. */
    private ab3d.data.SineTable sine;

    public void setSineTable(ab3d.data.SineTable table) {
        this.sine = table;
    }

    /**
     * The phase counts 8192 to the turn and the table 4096, so it is halved to
     * reach an entry.
     */
    private int sineFor(int phase) {
        return sine == null ? 0 : sine.sin(phase >> 1);
    }

    /** Six bits of u and six of v, a byte apart. */
    private static final int TILE_MASK = 0x3f3f;

    /**
     * Pass two in Gouraud mode: {@code dofloorGOUR} and {@code acrossscrngour}.
     *
     * The flat path picks one palette row for the row; this one picks a row for
     * each end and slides between them, with {@link ShadeSlide}.
     *
     * {@code lighttype} is not added here -- the line is commented out in the
     * original -- so zone brightness reaches a Gouraud floor only through the
     * corner values, and the distance term is a 128th of the depth rather than
     * the flat path's 256th.
     */
    public void convertIndicesGouraud(FloorTexture sheet, Setup setup) {
        coloursWritten = 0;
        coloursBlack = 0;

        for (Row r : rows) {
            int row = screenRow(r.row, setup);
            int tabRow = r.row;
            if (tabRow < 0 || tabRow >= leftBrightTab.length) {
                continue;
            }
            // the width before clipping, and how much of it the left clip took
            int span = (short) (rightSide[tabRow] - leftSide[tabRow]) + 1;
            if (span <= 0) {
                continue;
            }
            int cut = leftSide[tabRow] < s.leftClip
                    ? (short) (s.leftClip - 1 - leftSide[tabRow]) : 0;

            int far = r.depth >> 7;
            ShadeSlide shade = new ShadeSlide(shadeRowOf(leftBrightTab[tabRow] + far),
                                              shadeRowOf(rightBrightTab[tabRow] + far),
                                              span, cut);

            int rowAt = s.rowStart(row);
            for (int x = r.left; x < r.right; x++) {
                shade.step();
                int slot = slotOf(x, row);
                if (slot < 0 || !written[slot]) {
                    continue;
                }
                int screen = rowAt + EngineState.columnWord(x);
                if (screen >= 0 && screen < s.screen.length) {
                    int c = sheet.colour(shade.row(), indexBuffer[slot] & 0xff);
                    s.screen[screen] = (short) c;
                    coloursWritten++;
                    if (c == 0) {
                        coloursBlack++;
                    }
                }
            }
        }
    }

    /**
     * The palette row sliding from one end of a span to the other.
     *
     * The row is eight bits and the fraction sixteen, and the fraction's carry
     * goes into the row in the same step while the row's goes into the fraction:
     * stepping down is adding a number just short of 256 and wrapping.
     */
    private static final class ShadeSlide {
        private int row, fraction;
        private final int rowStep, fractionStep;

        /**
         * @param span columns between the two ends, before clipping
         * @param cut  columns of it that the clip took off the left
         */
        ShadeSlide(int leftRow, int rightRow, int span, int cut) {
            // the step in 2048ths of a row, rounded toward nought either way
            int slope = Fixed.divide((rightRow - leftRow) << 11, span);
            int skipped = (short) (Fixed.mul(slope, cut) + 256 * 8) >> 3;
            int start = (short) ((leftRow << 8) + (skipped & 0xff00));
            row = (start >> 8) & 0xff;
            fraction = start < 0 ? 0xffff : 0;

            int step = slope << 5;               // 16.16
            rowStep = (step >> 16) & 0xff;
            fractionStep = step & 0xffff;
        }

        int row() {
            return row;
        }

        void step() {
            row += rowStep;
            fraction += fractionStep + (row >> 8);
            row = (row + (fraction >> 16)) & 0xff;
            fraction &= 0xffff;
        }
    }

    /** A brightness as a row of the floor palette, two levels to a row. */
    static int shadeRowOf(int bright) {
        return Math.min(Math.max(0, (short) bright) >> 1, FLOOR_SHADES - 1);
    }

    /**
     * Pass two: the palette lookup of {@code acrossscrn}.
     *
     * One palette row for the whole span, chosen by {@link #floorShadeRow}, and
     * one word written every four bytes -- the column slot the 416-byte stride
     * gives. There is no dithering here. The dithered variant does exist in
     * master.s, at {@code pcli}, where three offsets into {@code brightentab} are
     * handed to the unrolled {@code doacrossline} blob, but nothing reaches it:
     * its only caller is {@code WaterFloorLine}, and {@code LineToUse} is never
     * set to that -- {@code itswater} installs {@code FloorLine} like the others
     * and merely sets the {@code usewater} flag, which the inner loop tests.
     */
    public void convertIndices(FloorTexture sheet, Setup setup, int lightType) {
        coloursWritten = 0;
        coloursBlack = 0;
        for (Row r : rows) {
            // FloorLine is entered once per row with that row's depth, so the
            // palette row is chosen per row and not once for the surface. Using
            // the surface's nearest depth throughout saturates the shade at the
            // darkest row and the whole floor comes out black.
            int shadeRow = floorShadeRow(lightType, r.depth);
            int row = screenRow(r.row, setup);
            int rowAt = s.rowStart(row);
            for (int x = r.left; x < r.right; x++) {
                int slot = slotOf(x, row);
                if (slot < 0 || !written[slot]) {
                    continue;
                }
                int screen = rowAt + EngineState.columnWord(x);
                if (screen >= 0 && screen < s.screen.length) {
                    int c = sheet.colour(shadeRow, indexBuffer[slot] & 0xff);
                    s.screen[screen] = (short) c;
                    coloursWritten++;
                    if (c == 0) {
                        coloursBlack++;
                    }
                }
            }
        }
    }

    /** A span row is measured from the horizon; the two surfaces walk opposite ways. */
    private static int screenRow(int row, Setup setup) {
        return setup.above ? EngineState.CENTRE_Y - row : EngineState.CENTRE_Y + 1 + row;
    }

    private static int slotOf(int column, int row) {
        if (column < 0 || column >= EngineState.VIEW_COLUMNS
                || row < 0 || row >= EngineState.VIEW_ROWS) {
            return -1;
        }
        return row * EngineState.VIEW_COLUMNS + column;
    }

}
