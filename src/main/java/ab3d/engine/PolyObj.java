package ab3d.engine;

import ab3d.data.GameData;
import ab3d.data.GameObject;
import ab3d.data.SineTable;
import ab3d.data.VectorModel;

import java.io.IOException;

/**
 * {@code PolygonObj}: the second object renderer, for the ones that are models.
 *
 * The byte at offset 6 of the object's entry is the fork: anything but 255
 * there goes to {@code BitMapObj}. Almost everything in the
 * game is a sprite, but a hundred and thirty-nine things across the sixteen
 * levels are not: the exit signs, the gas pipes, and the four coloured
 * indicators that sit beside a locked door and say which key opens it. Without
 * this they simply are not drawn, which is why a red door and a blue one looked
 * the same.
 *
 * <h2>How it draws</h2>
 *
 * The model turns on one axis only -- there is no pitch or roll -- so the
 * rotation is a single sine and cosine, taken at the object's facing less the
 * viewer's. Points become screen columns and rows the same way everything else
 * does, by dividing by depth.
 *
 * Hidden surfaces are handled by sorting, not by a depth buffer: each model is
 * cut into parts, every part has one point that stands for it, and the parts are
 * drawn furthest first. Within a part the faces are back-face culled by the sign
 * of the cross product of the first three corners.
 *
 * A face is then filled <em>by column</em>, not by row. That is not a choice --
 * the copper list this engine draws into is column-major, so
 * {@link #topAt}/{@link #bottomAt} hold, for each screen column the face covers,
 * the row it starts and ends on and the texture position at each end.
 */
public final class PolyObj {

    /** A depth of 50 or less, compared signed, goes to {@code objbehind}. */
    private static final int MIN_DEPTH = 50;
    /** Added to the projected column and row: the middle of the view. */
    private static final int MID_COLUMN = 47, MID_ROW = 40;
    /** The mask {@code 63*256+63}: a texture is sixty-four by sixty-four. */
    private static final int TEXEL_MASK = 0x3f3f;
    /** {@code PolyTopTab}: room for 96*4 words. */
    private static final int COLUMNS = EngineState.VIEW_COLUMNS;
    /** Colours in one row of {@code texturepalscaled}. */
    private static final int PALETTE_ROW = 256;

    /**
     * {@code objscalecols}: how a face's brightness picks a palette row.
     *
     * Two entries of the darkest, then four of each shade up to the thirteenth,
     * then twenty of the brightest -- so the ramp is coarse at both ends and
     * even in the middle. The value is already the row times sixty-four, and the
     * caller shifts it up three more to reach the byte.
     */
    private static final int[] SCALE_COLS = buildScaleCols();

    private static int[] buildScaleCols() {
        int[] out = new int[2 + 4 * 13 + 20];
        int at = 0;
        for (int i = 0; i < 2; i++) {
            out[at++] = 0;
        }
        for (int shade = 1; shade <= 13; shade++) {
            for (int i = 0; i < 4; i++) {
                out[at++] = 64 * shade;
            }
        }
        while (at < out.length) {
            out[at++] = 64 * 14;
        }
        return out;
    }

    private final EngineState s;
    private final SineTable sine;
    private final byte[] textureMaps;
    private final short[] texturePal;
    private final short[] objIntoCop;
    private final VectorModel[] models = new VectorModel[VectorModel.SLOTS.length];

    /** {@code boxrot}: each point turned, then moved to where the object is. */
    private final int[] rotX = new int[MAX_POINTS];
    private final int[] rotY = new int[MAX_POINTS];
    private final int[] rotZ = new int[MAX_POINTS];
    /** {@code boxonscr}: the column and row each point lands on. */
    private final int[] scrX = new int[MAX_POINTS];
    private final int[] scrY = new int[MAX_POINTS];
    /** {@code boxbrights}: how lit each point is, before the face averages them. */
    private final int[] bright = new int[MAX_POINTS];
    private static final int MAX_POINTS = 256;

    /** {@code PolyTopTab} and {@code PolyBotTab}: row, u and v per column. */
    private final int[] topAt = new int[COLUMNS];
    private final int[] topU = new int[COLUMNS];
    private final int[] topV = new int[COLUMNS];
    private final int[] bottomAt = new int[COLUMNS];
    private final int[] bottomU = new int[COLUMNS];
    private final int[] bottomV = new int[COLUMNS];

    /** How much came out, for the checks. */
    public int modelsDrawn, facesDrawn, facesCulled, pixelsWritten;
    /** Why the last object was not drawn, or null. */
    public String rejectedBy;

    private int left, right;
    private boolean anyEdge;
    private int objBright;
    private int objClipT, objClipB;

    public PolyObj(EngineState state, GameData game, SineTable sine)
            throws IOException {
        this.s = state;
        this.sine = sine;
        this.textureMaps = game.bytes("Texturemaps");

        byte[] pal = game.bytes("texturepalscaled");
        this.texturePal = new short[pal.length / 2];
        for (int i = 0; i < texturePal.length; i++) {
            texturePal[i] = (short) (((pal[i * 2] & 0xff) << 8)
                                     | (pal[i * 2 + 1] & 0xff));
        }

        int[] x = ab3d.data.BuiltTables.xToCopX();
        this.objIntoCop = new short[x.length];
        for (int i = 0; i < x.length; i++) {
            objIntoCop[i] = (short) x[i];
        }

        for (int slot = 0; slot < models.length; slot++) {
            try {
                models[slot] = VectorModel.load(game, slot);
            } catch (IOException e) {
                models[slot] = null;     // a model this build does not carry
            }
        }
    }

    /**
     * Draws one model, or says why not.
     *
     * @param facing the object's own {@code Facing}, which is what it turns by
     */
    public boolean draw(GameObject o, int facing, int ty3d, int by3d) {
        rejectedBy = null;
        int before = pixelsWritten;

        if (o.slot < 0 || o.slot >= models.length || models[o.slot] == null) {
            return reject("nomodel");
        }
        VectorModel model = models[o.slot];
        if (model.pointCount() > MAX_POINTS) {
            return reject("toomanypoints");
        }

        int point = o.pointIndex;
        if (point < 0 || point >= s.objRotZ.length) {
            return reject("nopoint");
        }
        // the depth of the point it stands on
        int midZ = s.objRotZ[point];
        if (midZ <= 0) {
            return reject("behind");
        }

        objBright = (short) (o.brightness + (midZ >> 7));

        objClipT = s.topClip;
        objClipB = s.botClip;

        // The X already scaled by 128 and wobbled, the same scale the rotated
        // points come out in. (With the unscaled X every model was drawn a hundred and twenty-eight times too near the middle of the
        // view, off its wall and hanging in the air.)
        if (!rotate(model, o, facing, midZ, s.objScaledX[point])) {
            return reject("allbehind");
        }

        drawParts(model, o);
        modelsDrawn++;
        return pixelsWritten > before;
    }

    /**
     * {@code rotobj} and {@code convtoscr}: turn every point, then project it.
     *
     * The turn is about the upright axis alone. Height needs no rotation at all,
     * only the shift into the same fixed point as everything else, on a value
     * the routine has already doubled.
     */
    private boolean rotate(VectorModel model, GameObject o, int facing,
                           int midZ, int midX) {
        int ang = (facing - 2048 - s.angpos) & 8191;
        int sn = sine.sinByte(ang);
        int cs = sine.cosByte(ang);

        VectorModel.Point[] pts = model.frame(o.frame);
        int n = model.pointCount();

        int height = (o.height << 7) - s.yoff;

        for (int i = 0; i < n; i++) {
            int px = pts[i].x(), py = pts[i].y(), pz = pts[i].z();
            int dx = (short) (px + px);
            int dy = (short) (py + py);
            int dz = (short) (pz + pz);

            rotX[i] = (Fixed.mul(dx, sn) - Fixed.mul(dz, cs)) >> 8;
            rotY[i] = dy << 7;
            // the depth uses the point as written, not the doubled copy
            int z = Fixed.mul(px, cs) + Fixed.mul(pz, sn);
            rotZ[i] = (z << 2) >> 16;

            bright[i] = (short) (rotZ[i] + 20) >> 2;
        }

        // convtoscr
        for (int i = 0; i < n; i++) {
            int x = rotX[i] + midX;
            int y = rotY[i] + height;
            int z = (short) (rotZ[i] + midZ);
            if (z <= 0) {
                return false;
            }
            rotX[i] = x;
            rotY[i] = y;
            rotZ[i] = z;
            scrX[i] = (short) (Fixed.divide(x, z) + MID_COLUMN);
            scrY[i] = (short) (Fixed.divide(y, z) + MID_ROW);
            bright[i] = Math.max(0, Math.min(13, bright[i]));
        }
        return true;
    }

    /**
     * {@code PutinParts} then {@code Partloop}: furthest part first.
     *
     * The key is the squared distance of the point that stands for the part, the
     * two horizontal terms taken down by seven first so the sum stays in a
     * longword. Nothing else sorts: within a part the faces are simply in the
     * order the file has them, and the back-facing ones drop out.
     */
    private void drawParts(VectorModel model, GameObject o) {
        VectorModel.Part[] parts = model.parts();
        // PartBuffer: sixteen slots of key and part, emptied so each key's top
        // word is -32767, so that any real key goes in ahead of them
        int[] keys = new int[PART_SLOTS];
        int[] which = new int[PART_SLOTS];
        java.util.Arrays.fill(keys, EMPTY_PART);
        for (int i = 0; i < parts.length; i++) {
            int p = parts[i].pointIndex();
            if (p < 0 || p >= model.pointCount()) {
                continue;
            }
            // arithmetic shift right seven on the longword, then a signed 16-by-16
            // multiply: each term is the low word squared, and the
            // sum is a longword that is allowed to wrap
            int dx = (short) (rotX[p] >> 7);
            int dy = (short) (rotY[p] >> 7);
            int dz = (short) rotZ[p];
            int key = dx * dx + dy * dy + dz * dz;
            // stillfront: past every slot whose key is greater, so a part
            // goes in ahead of an equal one already there
            int at = 0;
            while (at < PART_SLOTS && key < keys[at]) {
                at++;
            }
            if (at >= PART_SLOTS) {
                continue;
            }
            for (int k = PART_SLOTS - 1; k > at; k--) {     // domoreshift
                keys[k] = keys[k - 1];
                which[k] = which[k - 1];
            }
            keys[at] = key;
            which[at] = i;
        }

        for (int slot = 0; slot < PART_SLOTS; slot++) {
            if (keys[slot] < 0) {
                break;                              // negative key: nomoreparts
            }
            for (VectorModel.Polygon face : parts[which[slot]].faces()) {
                if (face.edges() > 0) {
                    face(face, model.pointCount());
                }
            }
        }
    }

    /** Thirty-two longwords cleared (a count of 31, counted down past nought): sixteen eight-byte slots. */
    private static final int PART_SLOTS = 16;
    /** The word -32767 at the start of a slot: an empty slot's key, as negative as any. */
    private static final int EMPTY_PART = 0x80018001;

    /**
     * {@code doapoly}: one face, culled, clipped, and filled.
     *
     * The cull is the cross product of the first three corners on screen. Its
     * sign says which way the face points, and its size is how square-on it is,
     * which is also what lights it: {@code polybright} divided by a number the
     * face carries gives the shade.
     */
    private void face(VectorModel.Polygon f, int points) {
        left = 960;
        right = -10;
        anyEdge = false;

        int[] p = f.point();
        for (int i = 0; i < 3; i++) {
            if (p[i] < 0 || p[i] >= points) {
                return;
            }
        }
        int x0 = scrX[p[0]], y0 = scrY[p[0]];
        int x1 = scrX[p[1]], y1 = scrY[p[1]];
        int x2 = scrX[p[2]], y2 = scrY[p[2]];

        long cross = (long) (short) (y0 - y1) * (short) (x2 - x1)
                   - (long) (short) (y2 - y1) * (short) (x0 - x1);
        if (cross <= 0) {
            facesCulled++;
            return;                               // facing away
        }

        edges(f, points);
        if (!anyEdge) {
            return;
        }

        // Left and Right are both columns drawn: Right less Left, in 16 bits, at
        // nought or below goes to polybehind, which turns away a face one column
        // wide, and the count-down loop at dopoly, which runs that difference
        // plus one times, takes the rest from Left to Right inclusive
        int lo = left, hi = right;
        if (hi <= s.leftClip || lo >= s.rightClip) {
            return;
        }
        lo = Math.max(lo, s.leftClip);
        hi = Math.min(hi, s.rightClip);
        if (hi <= lo) {
            return;
        }
        hi++;

        int shade = shadeOf(cross, f.divisor(), objBright);
        fill(f, lo, hi, shade);
        facesDrawn++;
    }

    /** The more square-on a face is the darker it starts, then the ramp. */
    static int shadeOf(long cross, int divisor, int light) {
        int squareOn = divisor == 0 ? 0 : (int) ((cross << 3) / divisor);
        int bright = (short) (14 - squareOn + light);
        bright = Math.max(0, Math.min(SCALE_COLS.length - 1, bright));
        return SCALE_COLS[bright] * 4;
    }

    /**
     * {@code putinlines}: every edge, walked across the columns it spans.
     *
     * An edge going right fills the top table, one going left the bottom -- the
     * routine swaps its ends and changes table rather than testing which way
     * round the face was wound. A vertical edge fills nothing, which is why a
     * face needs no special case for its flat sides.
     */
    private void edges(VectorModel.Polygon f, int points) {
        int[] p = f.point();
        int[] t = f.texel();
        for (int e = 0; e < f.edges() + 1 && e + 1 < p.length; e++) {
            int a = p[e], b = p[e + 1];
            if (a < 0 || a >= points || b < 0 || b >= points) {
                continue;
            }
            int ax = scrX[a], ay = scrY[a];
            int bx = scrX[b], by = scrY[b];
            int au = (t[e] >> 8) & 0xff, av = t[e] & 0xff;
            int bu = (t[e + 1] >> 8) & 0xff, bv = t[e + 1] & 0xff;

            boolean top = bx > ax;
            if (bx == ax) {
                continue;
            }
            if (!top) {                           // walk it left to right
                int tx = ax; ax = bx; bx = tx;
                int ty = ay; ay = by; by = ty;
                int tu = au; au = bu; bu = tu;
                int tv = av; av = bv; bv = tv;
            }
            walk(top, ax, ay, au, av, bx, by, bu, bv);
        }
    }

    /** One edge into one of the two tables, a column at a time. */
    private void walk(boolean top, int ax, int ay, int au, int av,
                      int bx, int by, int bu, int bv) {
        if (ax >= s.rightClip || bx <= s.leftClip) {
            return;
        }
        int span = bx - ax;
        if (span <= 0) {
            return;
        }
        int dy = ((by - ay) << 16) / span;
        int du = ((bu - au) << 16) / span;
        int dv = ((bv - av) << 16) / span;

        int from = ax;
        int y = ay << 16, u = au << 16, v = av << 16;
        if (from < s.leftClip) {                  // offleftby: step past, do not draw
            int skip = s.leftClip - from;
            y += dy * skip;
            u += du * skip;
            v += dv * skip;
            from = s.leftClip;
        }
        // the count-down loop at .putinline runs dx plus one times: both ends of the edge go in, the right
        // one clipped to rightclipb-1
        int to = Math.min(bx, s.rightClip - 1) + 1;
        if (to <= from) {
            return;
        }

        anyEdge = true;
        if (from < left) {
            left = from;
        }
        if (to - 1 > right) {
            right = to - 1;
        }

        int[] rowTab = top ? topAt : bottomAt;
        int[] uTab = top ? topU : bottomU;
        int[] vTab = top ? topV : bottomV;
        for (int col = from; col < to; col++) {
            if (col >= 0 && col < COLUMNS) {
                rowTab[col] = y >> 16;
                uTab[col] = u >> 16;
                vTab[col] = v >> 16;
            }
            y += dy;
            u += du;
            v += dv;
        }
    }

    /**
     * {@code dopoly} and {@code drawpol}: down each column, a texel a row.
     *
     * The texture is sixty-four by sixty-four and its two coordinates share one
     * index, a byte apart, so one mask wraps both.
     */
    private void fill(VectorModel.Polygon f, int lo, int hi, int shade) {
        int texture = f.textureAt();
        for (int col = lo; col < hi; col++) {
            int y0 = topAt[col];
            int y1 = bottomAt[col];
            if (y1 <= y0) {
                continue;
            }
            int rows = y1 - y0;

            int u = topU[col] << 16;
            int v = topV[col] << 16;
            int du = ((bottomU[col] - topU[col]) << 16) / rows;
            int dv = ((bottomV[col] - topV[col]) << 16) / rows;

            int from = y0;
            if (from < objClipT) {                // clipped off the top
                int skip = objClipT - from;
                u += du * skip;
                v += dv * skip;
                from = objClipT;
            }
            int to = Math.min(y1, objClipB);
            if (to <= from || col >= objIntoCop.length) {
                continue;
            }

            // the starting row's ontoscr entry added to the screen pointer: one row down, as for the sprites
            int screen = (objIntoCop[col] & 0xffff) / 2 + (from + 1) * EngineState.ROW_WORDS;
            for (int row = from; row < to; row++) {
                int texel = (((v >> 16) << 8) | ((u >> 16) & 0xff)) & TEXEL_MASK;
                int at = texture + texel * 4;
                if (at >= 0 && at < textureMaps.length
                        && screen >= 0 && screen < s.screen.length) {
                    int colour = shade + (textureMaps[at] & 0xff);
                    if (colour >= 0 && colour < texturePal.length) {
                        s.screen[screen] = texturePal[colour];
                        pixelsWritten++;
                    }
                }
                screen += EngineState.ROW_WORDS;
                u += du;
                v += dv;
            }
        }
    }

    private boolean reject(String why) {
        rejectedBy = why;
        return false;
    }

    /** Whether a slot has a model at all, for the checks. */
    public boolean has(int slot) {
        return slot >= 0 && slot < models.length && models[slot] != null;
    }
}
