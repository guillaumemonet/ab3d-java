package ab3d.engine;

import ab3d.data.BinReader;
import ab3d.data.FloorTexture;
import ab3d.data.GameData;
import ab3d.data.GameObject;
import ab3d.data.GunAnims;
import ab3d.data.Level;
import ab3d.data.SbDepacker;
import ab3d.data.SineTable;
import ab3d.data.SpriteBank;
import ab3d.data.SpriteSheet;
import ab3d.data.VectorModel;
import ab3d.data.WadTexture;
import ab3d.data.WallTextures;
import ab3d.data.WaterTexture;

import java.io.IOException;
import java.util.Arrays;

/**
 * The same view drawn finer: ninety-six columns by eighty rows, times a scale.
 *
 * {@link Engine} still decides everything there is to decide -- which rooms, in
 * which order, through which openings -- and hands each wall, surface and object
 * here instead of to the classes that draw the original picture. Those keep
 * their columns and depths in sixteen bits and approximate perspective in
 * steps, which is right for ninety-six columns and falls apart at six hundred.
 * Here every pixel is worked out from the geometry on its own.
 *
 * What is kept is what the game looks like: the textures, the palettes, the
 * shading tables and how brightness falls off with distance. A pixel belongs to
 * a shape when its centre is inside it, for every kind of shape alike, so two
 * that share an edge meet without a gap.
 */
public final class HdView {

    public final int scale, width, height;
    /** One twelve-bit colour per pixel, in plain rows. */
    public final short[] pixels;
    /** What a pixel that nothing draws over holds. */
    public short empty;

    /** The nearest a wall is drawn, in the engine's half units of depth. */
    private static final double NEAR = 1;
    /** What a sprite must be further than. */
    private static final int MIN_OBJECT_DEPTH = 50;
    /** World height covered by one row of a wall texture. */
    private static final double Y_PER_TEXEL = 256;
    /** Six bits of u and six of v, a byte apart. */
    private static final int TILE_MASK = 0x3f3f;
    private static final int MAX_POINTS = 256;

    private final EngineState s;
    private final Level lv;
    private final WallTextures walls;
    private final FloorTexture floors;
    private final WaterTexture water;
    private final SpriteBank sprites;
    private final GunAnims guns;
    private final byte[] sky;
    private final byte[] modelTextures;
    private final byte[] modelPalette;
    private final VectorModel[] models = new VectorModel[VectorModel.SLOTS.length];

    /** Where the two axes of the view cross, in pixels. */
    private final double centreX, centreY;
    private double eyeX, eyeZ, eyeY, angle, sin, cos;

    /** Every point of the level in the viewer's frame, and its pixel column. */
    private final double[] pointX, pointDepth, pointColumn;
    /** The columns drawing is confined to. */
    private double clipLeft, clipRight;

    HdView(int scale, EngineState state, GameData game, WallTextures walls,
           FloorTexture floors, WaterTexture water, SpriteBank sprites,
           GunAnims guns) throws IOException {
        this.scale = scale;
        this.width = EngineState.VIEW_COLUMNS * scale;
        this.height = EngineState.VIEW_ROWS * scale;
        this.pixels = new short[width * height];
        this.centreX = EngineState.CENTRE_X * scale;
        this.centreY = EngineState.CENTRE_Y * scale;
        this.s = state;
        this.lv = state.level;
        this.walls = walls;
        this.floors = floors;
        this.water = water;
        this.sprites = sprites;
        this.guns = guns;
        this.sky = SbDepacker.unpack(game.bytes("backfile"));
        byte[] textures = null, palette = null;
        try {
            textures = game.bytes("Texturemaps");
            palette = game.bytes("texturepalscaled");
            for (int slot = 0; slot < models.length; slot++) {
                models[slot] = loadModel(game, slot);
            }
        } catch (IOException e) {
            // no model textures in this build: the sprites still draw
        }
        this.modelTextures = textures;
        this.modelPalette = palette;
        this.pointX = new double[lv.numPoints];
        this.pointDepth = new double[lv.numPoints];
        this.pointColumn = new double[lv.numPoints];
    }

    private static VectorModel loadModel(GameData game, int slot) {
        try {
            return VectorModel.load(game, slot);
        } catch (IOException e) {
            return null;                         // a model this build does not carry
        }
    }

    /** Starts a frame. The angle is in the sine table's 4096 to the turn. */
    void begin(double x, double z, double y, double angle) {
        Arrays.fill(pixels, empty);
        this.eyeX = x;
        this.eyeZ = z;
        this.eyeY = y;
        this.angle = angle;
        double turn = angle * 2 * Math.PI / SineTable.FULL;
        this.sin = Math.sin(turn);
        this.cos = Math.cos(turn);
        for (int i = 0; i < pointX.length; i++) {
            pointX[i] = across(lv.pointX[i], lv.pointZ[i]);
            pointDepth[i] = depth(lv.pointX[i], lv.pointZ[i]);
            pointColumn[i] = column(pointX[i], pointDepth[i]);
        }
    }

    /** Right of the line of sight, scaled so that dividing by depth projects. */
    private double across(double x, double z) {
        return ((x - eyeX) * cos - (z - eyeZ) * sin) * 128 + s.xwobble;
    }

    private double depth(double x, double z) {
        return ((x - eyeX) * sin + (z - eyeZ) * cos) * 2;
    }

    private double column(double across, double depth) {
        return centreX + across / depth * scale;
    }

    private double row(double worldY, double depth) {
        return centreY + (worldY - eyeY) / depth * scale;
    }

    /** The first pixel whose centre is at or past an edge, between two bounds. */
    private static int first(double edge, int low, int high) {
        double at = Math.ceil(edge - 0.5);
        return at <= low ? low : at >= high ? high : (int) at;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    // ------------------------------------------------------------------ clips

    void openClip() {
        clipLeft = 0;
        clipRight = width;
    }

    void clipLeftAt(int point) {
        clipLeft = Math.max(clipLeft, pointColumn[point]);
    }

    void clipRightAt(int point) {
        clipRight = Math.min(clipRight, pointColumn[point]);
    }

    double columnOf(int point) {
        return pointColumn[point];
    }

    boolean inFront(int point) {
        return pointDepth[point] > 0;
    }

    boolean clipIsOpen() {
        return clipLeft < clipRight;
    }

    // ------------------------------------------------------------------ walls

    /** One wall, from its record in the level's graphics. */
    void wall(BinReader g, int at) {
        int a = g.s16(at), b = g.s16(at + 2);
        double top = g.s32(at + 18), bottom = g.s32(at + 22);
        WadTexture tex = walls.get(g.s16(at + 12));
        if (a < 0 || a >= pointX.length || b < 0 || b >= pointX.length
                || top >= bottom || tex == null) {
            return;
        }
        int tile = (short) (g.s16(at + 8) << 4);
        int yOffset = g.s16(at + 10);
        int vMask = g.u8(at + 14), uMask = g.u16(at + 16);
        int strips = tex.stripCount(vMask + 1);
        double da = pointDepth[a], db = pointDepth[b];
        if (strips <= 0 || da < NEAR && db < NEAR) {
            return;
        }

        double xa = pointX[a], ua = g.s16(at + 4);
        double xb = pointX[b], ub = g.s16(at + 6);
        int brightOff = g.s16(at + 26);
        double la = 2 * (byte) (pointBright(a) + brightOff);
        double lb = 2 * (byte) (pointBright(b) + brightOff);
        if (da < NEAR) {
            double t = (NEAR - da) / (db - da);
            xa += (xb - xa) * t;
            ua += (ub - ua) * t;
            la += (lb - la) * t;
            da = NEAR;
        } else if (db < NEAR) {
            double t = (NEAR - db) / (da - db);
            xb += (xa - xb) * t;
            ub += (ua - ub) * t;
            lb += (la - lb) * t;
            db = NEAR;
        }
        double ca = column(xa, da), cb = column(xb, db);
        if (ca >= cb) {
            return;                              // seen from behind
        }

        // divided by depth, everything along the wall is linear across the screen
        double wa = 1 / da, wb = 1 / db;
        int to = first(Math.min(cb, clipRight), 0, width);
        for (int x = first(Math.max(ca, clipLeft), 0, width); x < to; x++) {
            double t = (x + 0.5 - ca) / (cb - ca);
            double depth = 1 / (wa + (wb - wa) * t);
            double u = (ua * wa + (ub * wb - ua * wa) * t) * depth;
            double light = (la * wa + (lb * wb - la * wa) * t) * depth;

            int index = (short) ((floor(u) & uMask) + tile);
            int strip = Math.floorMod(index / 3, strips);
            int sub = Math.floorMod(index, 3);
            int bright = ((int) depth >> 7) + (byte) floor(light);
            int shade = StripDraw.shadeRowFor(Math.max(0, Math.min(StripDraw.MAX_BRIGHT, bright)));

            int y = first(row(top, depth), 0, height);
            int end = first(row(bottom, depth), 0, height);
            double vStep = depth / scale / Y_PER_TEXEL;
            double v = yOffset + eyeY / Y_PER_TEXEL + (y + 0.5 - centreY) * vStep;
            int last = Integer.MIN_VALUE;
            short colour = 0;
            for (int out = y * width + x; y < end; y++, out += width, v += vStep) {
                int texel = floor(v);
                if (texel != last) {
                    last = texel;
                    colour = (short) tex.colour(shade,
                            tex.texel(strip, texel & vMask, vMask + 1, sub));
                }
                pixels[out] = colour;
            }
        }
    }

    private int pointBright(int point) {
        return s.currentPointBright[point];
    }

    // --------------------------------------------------------------- surfaces

    /**
     * A floor, a ceiling or a water surface.
     *
     * A row of the screen meets a level surface at one depth, so each row is
     * one span: its ends are where the polygon's edges reach that depth.
     *
     * @param lit whether brightness runs between the corners, or is one value
     */
    void surface(BinReader g, int at, boolean roof, boolean isWater, boolean lit,
                 int wtan, int waterOff) {
        int corners = g.s16(at + 2) + 1;
        double worldY = g.s16(at) * 64.0;
        double drop = worldY - eyeY;
        if (isWater) {
            roof = drop < 0;                        // the original's mode three: both ways up
        }
        if (worldY < s.topOfRoom || worldY > s.botOfRoom
                || drop == 0 || (drop < 0) != roof) {
            return;
        }
        int after = at + 4 + 2 * (corners + 1);
        double texels = Math.scalb(1.0, g.s16(after));
        int tile = g.s16(after + 2);
        int flatLight = (short) (g.s16(after + 4) + s.zoneBright);

        // from the horizon outwards, which the water relies on
        int step = roof ? -1 : 1;
        for (int y = roof ? (int) centreY - 1 : (int) centreY;
             y >= 0 && y < height; y += step) {
            double depth = drop * scale / (y + 0.5 - centreY);
            double left = Double.POSITIVE_INFINITY, right = Double.NEGATIVE_INFINITY;
            double leftLight = 0, rightLight = 0;
            for (int i = 0; i < corners; i++) {
                int a = g.s16(at + 4 + i * 2), b = g.s16(at + 6 + i * 2);
                if (a < 0 || a >= pointX.length || b < 0 || b >= pointX.length) {
                    continue;
                }
                double da = pointDepth[a], db = pointDepth[b];
                if ((da < depth) == (db < depth)) {
                    continue;
                }
                double t = (depth - da) / (db - da);
                double x = column(pointX[a] + (pointX[b] - pointX[a]) * t, depth);
                double light = pointBright(a) + (pointBright(b) - pointBright(a)) * t;
                if (x < left) {
                    left = x;
                    leftLight = light;
                }
                if (x > right) {
                    right = x;
                    rightLight = light;
                }
            }
            int from = first(Math.max(left, clipLeft), 0, width);
            int to = first(Math.min(right, clipRight), 0, width);
            if (from >= to) {
                continue;
            }

            // the world under the first pixel, and how far a pixel moves on it
            double side = ((from + 0.5 - centreX) / scale * depth - s.xwobble) / 128;
            double ahead = depth / 2;
            double sideStep = depth / scale / 128;
            double u = (eyeX + side * cos + ahead * sin) * texels;
            double v = (eyeZ - side * sin + ahead * cos) * texels;
            double uStep = sideStep * cos * texels, vStep = -sideStep * sin * texels;
            int out = y * width + from;

            if (isWater) {
                int under = out + (refraction(y, depth, step, wtan) - y) * width;
                for (int x = from; x < to; x++, out++, under++, u += uStep, v += vStep) {
                    int packed = (floor(v) & 63) << 8 | floor(u) & 63;
                    int level = (water.pattern((packed + waterOff) & TILE_MASK,
                                               waterOff / 8) >> 8) & 0x0f;
                    pixels[out] = (short) FloorDraw.darken(pixels[under], level);
                }
                continue;
            }

            int distance = (int) Math.min(depth, Short.MAX_VALUE);
            double lightStep = (rightLight - leftLight) / Math.max(1e-6, right - left);
            double light = leftLight + (distance >> 7) + lightStep * (from + 0.5 - left);
            int shade = FloorDraw.floorShadeRow(flatLight, distance);
            for (int x = from; x < to; x++, out++, u += uStep, v += vStep) {
                if (lit) {
                    shade = FloorDraw.shadeRowOf(floor(light));
                    light += lightStep;
                }
                pixels[out] = (short) floors.colour(shade,
                        floors.index(floor(u) & 63, floor(v) & 63, tile));
            }
        }
    }

    /** The row a water surface shows at a row: one further out, and swaying. */
    private int refraction(int y, double depth, int step, int wtan) {
        double phase = (depth * 128 + wtan) * 2 * Math.PI / 8192;
        double away = Math.sin(phase) * 512 / (depth + 300) + 2;
        return Math.max(0, Math.min(height - 1, y + step * (int) (away * scale)));
    }

    // ---------------------------------------------------------------- objects

    /** A sprite, in a room part that runs from one height to another. */
    boolean sprite(GameObject o, double roomTop, double roomBottom) {
        int point = o.pointIndex;
        if (o.slot < 0 || point < 0 || point >= lv.objectPointX.length
                || o.widthScale == 0 || o.heightScale == 0) {
            return false;
        }
        double depth = depth(lv.objectPointX[point], lv.objectPointZ[point]);
        SpriteSheet sheet = sprites.sheet(o.slot);
        SpriteBank.Frame frame = sheet == null ? null : sprites.frame(o.slot, o.frame);
        if (depth <= MIN_OBJECT_DEPTH || frame == null) {
            return false;
        }
        double halfWidth = o.widthScale * 128 / depth * scale;
        double halfHeight = o.heightScale * 128 / depth * scale;
        double left = column(across(lv.objectPointX[point], lv.objectPointZ[point]), depth)
                    - halfWidth;
        // the original sets a sprite one of its rows higher than it projects
        double top = row(o.height * 128, depth) - scale - halfHeight;

        int shade = BitMapObj.shadeRowFor(Math.max(0, ((int) depth >> 7) + o.brightness));
        int y0 = first(Math.max(top, row(roomTop, depth)), 0, height);
        int y1 = first(Math.min(top + halfHeight * 2, row(roomBottom, depth)), 0, height);
        int to = first(Math.min(left + halfWidth * 2, clipRight), 0, width);
        double columnStep = o.spriteWidth / halfWidth;
        double rowStep = o.spriteHeight / halfHeight;
        int firstColumn = (short) frame.ptrOffset() / 4;
        boolean drawn = false;
        for (int x = first(Math.max(left, clipLeft), 0, width); x < to; x++) {
            int column = firstColumn + (int) ((x + 0.5 - left) * columnStep);
            if (sheet.isBlank(column)) {
                continue;
            }
            for (int y = y0, out = y0 * width + x; y < y1; y++, out += width) {
                int texel = frame.downStrip() + (int) ((y + 0.5 - top) * rowStep);
                int pixel = sheet.pixel(column, texel);
                int colour = pixel == SpriteSheet.TRANSPARENT ? -1
                           : sheet.colour(shade, pixel);
                if (colour >= 0) {
                    pixels[out] = (short) colour;
                    drawn = true;
                }
            }
        }
        return drawn;
    }

    /** A model's points in the viewer's frame, then on the screen. */
    private final double[] modelX = new double[MAX_POINTS], modelY = new double[MAX_POINTS],
            modelDepth = new double[MAX_POINTS], modelColumn = new double[MAX_POINTS],
            modelRow = new double[MAX_POINTS];

    /**
     * A model, turned about its upright axis alone.
     *
     * @param facing which way it has been turned, 8192 to the turn
     */
    boolean model(GameObject o, int facing) {
        VectorModel model = o.slot < 0 || o.slot >= models.length ? null : models[o.slot];
        int point = o.pointIndex;
        if (model == null || model.pointCount() > MAX_POINTS
                || point < 0 || point >= lv.objectPointX.length) {
            return false;
        }
        double midX = across(lv.objectPointX[point], lv.objectPointZ[point]);
        double midDepth = depth(lv.objectPointX[point], lv.objectPointZ[point]);
        double turn = (facing - 2048 - s.angpos) * 2 * Math.PI / 8192;
        double sn = Math.sin(turn), cs = Math.cos(turn);
        VectorModel.Point[] points = model.frame(o.frame);
        for (int i = 0; i < model.pointCount(); i++) {
            VectorModel.Point p = points[i];
            modelX[i] = midX + (p.x() * sn - p.z() * cs) * 256;
            modelY[i] = (o.height + 2 * p.y()) * 128;
            modelDepth[i] = midDepth + (p.x() * cs + p.z() * sn) * 2;
            if (modelDepth[i] <= NEAR) {
                return false;
            }
            modelColumn[i] = column(modelX[i], modelDepth[i]);
            modelRow[i] = row(modelY[i], modelDepth[i]);
        }

        // no depth buffer here either: the furthest part goes down first
        VectorModel.Part[] parts = model.parts();
        double[] far = new double[parts.length];
        Integer[] order = new Integer[parts.length];
        for (int i = 0; i < parts.length; i++) {
            int p = parts[i].pointIndex();
            order[i] = i;
            far[i] = p < 0 || p >= model.pointCount() ? -1
                   : sq(modelX[p] / 128) + sq((modelY[p] - eyeY) / 128) + sq(modelDepth[p]);
        }
        Arrays.sort(order, (a, b) -> Double.compare(far[b], far[a]));
        int light = o.brightness + ((int) midDepth >> 7);
        for (int i : order) {
            for (VectorModel.Polygon face : parts[i].faces()) {
                if (face.edges() > 0) {
                    face(face, model.pointCount(), light);
                }
            }
        }
        return true;
    }

    private static double sq(double v) {
        return v * v;
    }

    private void face(VectorModel.Polygon f, int points, int light) {
        int[] p = f.point(), t = f.texel();
        int edges = Math.min(f.edges() + 1, p.length - 1);
        for (int i = 0; i <= edges; i++) {
            if (p[i] < 0 || p[i] >= points) {
                return;
            }
        }
        // its sign says which way the face points, its size how square-on it is
        double cross = (modelRow[p[0]] - modelRow[p[1]]) * (modelColumn[p[2]] - modelColumn[p[1]])
                     - (modelRow[p[2]] - modelRow[p[1]]) * (modelColumn[p[0]] - modelColumn[p[1]]);
        if (cross <= 0) {
            return;
        }
        int shade = PolyObj.shadeOf((long) (cross / (scale * scale)), f.divisor(), light);

        double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
        for (int i = 0; i <= edges; i++) {
            low = Math.min(low, modelColumn[p[i]]);
            high = Math.max(high, modelColumn[p[i]]);
        }
        // row, one over depth, and u and v over depth, where an edge meets a column
        double[] top = new double[4], bottom = new double[4], hit = new double[4];
        int to = first(Math.min(high, clipRight), 0, width);
        for (int x = first(Math.max(low, clipLeft), 0, width); x < to; x++) {
            double centre = x + 0.5;
            top[0] = Double.POSITIVE_INFINITY;
            bottom[0] = Double.NEGATIVE_INFINITY;
            for (int e = 0; e < edges; e++) {
                int a = p[e], b = p[e + 1];
                if ((modelColumn[a] < centre) == (modelColumn[b] < centre)) {
                    continue;
                }
                double k = (centre - modelColumn[a]) / (modelColumn[b] - modelColumn[a]);
                double wa = (1 - k) / modelDepth[a], wb = k / modelDepth[b];
                hit[0] = modelRow[a] + (modelRow[b] - modelRow[a]) * k;
                hit[1] = wa + wb;
                hit[2] = ((t[e] >> 8) & 0xff) * wa + ((t[e + 1] >> 8) & 0xff) * wb;
                hit[3] = (t[e] & 0xff) * wa + (t[e + 1] & 0xff) * wb;
                if (hit[0] < top[0]) {
                    System.arraycopy(hit, 0, top, 0, hit.length);
                }
                if (hit[0] > bottom[0]) {
                    System.arraycopy(hit, 0, bottom, 0, hit.length);
                }
            }
            int end = first(bottom[0], 0, height);
            for (int y = first(top[0], 0, height); y < end; y++) {
                double k = (y + 0.5 - top[0]) / (bottom[0] - top[0]);
                double w = top[1] + (bottom[1] - top[1]) * k;
                int u = (int) ((top[2] + (bottom[2] - top[2]) * k) / w);
                int v = (int) ((top[3] + (bottom[3] - top[3]) * k) / w);
                int from = f.textureAt() + ((v << 8 | u) & TILE_MASK) * 4;
                if (from < 0 || from >= modelTextures.length) {
                    continue;
                }
                int colour = (shade + (modelTextures[from] & 0xff)) * 2;
                if (colour + 1 < modelPalette.length) {
                    pixels[y * width + x] = word(modelPalette, colour);
                }
            }
        }
    }

    private static short word(byte[] b, int at) {
        return (short) ((b[at] & 0xff) << 8 | b[at + 1] & 0xff);
    }

    // ------------------------------------------------- what is flat on the view

    /** The sky, which turns with the viewer and does nothing else. */
    void backdrop() {
        int tall = Backdrop.HEIGHT, wide = Backdrop.WIDTH;
        if (sky.length < wide * tall * 2) {
            return;
        }
        double turned = angle * wide / SineTable.FULL;
        int rows = Math.min(height, (Backdrop.TOP_ROW + tall) * scale);
        for (int x = 0; x < width; x++) {
            int from = Math.floorMod(floor(turned + (double) x / scale), wide) * tall;
            for (int y = 0; y < rows; y++) {
                int down = Math.max(0, y / scale - Backdrop.TOP_ROW);
                pixels[y * width + x] = word(sky, (from + down) * 2);
            }
        }
    }

    /** The weapon in hand, its own pixels made larger. */
    void gun(int gun, int step) {
        int[] steps = guns.frames(gun);
        SpriteSheet sheet = sprites.sheet(GunDraw.SLOT);
        if (gun < 0 || steps.length == 0 || sheet == null) {
            return;
        }
        SpriteBank.Frame f = sprites.frame(GunDraw.SLOT,
                gun * 4 + steps[Math.floorMod(step, steps.length)]);
        if (f == null) {
            return;
        }
        int topRow = guns.yOffset(gun), firstColumn = f.ptrOffset() / 4;
        for (int x = 0; x < width; x++) {
            int column = firstColumn + x / scale;
            if (sheet.isBlank(column)) {
                continue;
            }
            for (int y = Math.max(0, topRow * scale);
                 y < (GunDraw.LAST_ROW + 1) * scale; y++) {
                int pixel = sheet.pixel(column, y / scale - topRow);
                if (pixel != SpriteSheet.TRANSPARENT) {
                    pixels[y * width + x] = (short) sheet.colour(0, pixel);
                }
            }
        }
    }
}
