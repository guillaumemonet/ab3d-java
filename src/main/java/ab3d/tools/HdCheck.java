package ab3d.tools;

import ab3d.data.GameData;
import ab3d.data.Level;
import ab3d.data.Zone;
import ab3d.engine.Engine;
import ab3d.engine.EngineState;
import ab3d.engine.HdView;
import ab3d.game.Player;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Draws the same views at the original resolution and finer, and compares them.
 *
 * The finer picture is brought back to ninety-six by eighty by taking the pixel
 * in the middle of each block. The two never agree exactly -- one has rounded
 * columns and stepped perspective -- but a wall, a room or an object that one
 * draws and the other does not stands out as a large part of a view being a
 * different colour; pixels nothing drew over are counted as holes.
 *
 * Arguments: scale, output directory for the worst view of each level.
 * {@code -Dab3d.at=x,z,angle,zone} draws that one view of {@code -Dab3d.level}.
 */
public final class HdCheck {

    private static final int W = EngineState.VIEW_COLUMNS, H = EngineState.VIEW_ROWS;
    /** No colour has its top four bits set. */
    private static final short HOLE = (short) 0xf000;

    public static void main(String[] args) throws Exception {
        int scale = args.length > 0 ? Integer.parseInt(args[0]) : 6;
        File out = new File(args.length > 1 ? args[1] : "build/hd");
        out.mkdirs();
        GameData game = GameData.fromSystemProperty();
        String at = System.getProperty("ab3d.at");
        if (at != null) {
            String name = System.getProperty("ab3d.level", "level_a");
            String[] v = at.split(",");
            Level lv = Level.load(game, name);
            int zone = Integer.parseInt(v[3].trim());
            compare(new Engine(lv, game), new Engine(lv, game), scale, zone,
                    Integer.parseInt(v[0].trim()), Integer.parseInt(v[1].trim()),
                    lv.zone(zone).floorHeight - Player.EYE_HEIGHT,
                    Integer.parseInt(v[2].trim()), new File(out, name + "_at.png"));
            return;
        }
        for (String name : Levels.all()) {
            Level lv = Level.load(game, name);
            Engine low = new Engine(lv, game), high = new Engine(lv, game);
            double worst = -1, sum = 0;
            int views = 0, holes = 0, most = 0;
            long nanos = 0;
            String where = "", holeAt = "";
            int[] worstView = null;
            high.setResolution(scale);
            high.hd().empty = HOLE;
            for (int z = 0; z < lv.zones.length; z++) {
                Zone zone = lv.zone(z);
                if (zone == null || zone.exitLines.length < 3
                        || zone.floorHeight - zone.roofHeight < Player.EYE_HEIGHT + 1024) {
                    continue;
                }
                long x = 0, y = 0;
                int n = 0;
                for (int e : zone.exitLines) {
                    if (e >= 0 && e < lv.floorLines.length) {
                        x += lv.floorLine(e).x1;
                        y += lv.floorLine(e).z1;
                        n++;
                    }
                }
                for (int a = 0; a < 4096; a += 512) {
                    int[] v = {z, (int) (x / n), (int) (y / n),
                               zone.floorHeight - Player.EYE_HEIGHT, a + 100};
                    low.render(v[0], v[1], v[2], v[3], v[4]);
                    long t0 = System.nanoTime();
                    high.render(v[0], v[1], v[2], v[3], v[4]);
                    nanos += System.nanoTime() - t0;
                    double d = difference(low.state(), high.hd());
                    int black = holes(high.hd());
                    views++;
                    sum += d;
                    if (black > 0) {
                        most = Math.max(most, black);
                        holes++;
                        holeAt = v[1] + "," + v[2] + "," + v[4] + "," + z;
                    }
                    if (d > worst) {
                        worst = d;
                        worstView = v;
                        where = v[1] + "," + v[2] + "," + v[4] + "," + z;
                    }
                }
            }
            System.out.printf("%s: %d views, %.2f ms each, mean difference %.2f of 15, "
                            + "worst %.2f at %s; %d with holes, at most %d pixels %s%n", name, views,
                    nanos / 1e6 / views, sum / views, worst, where, holes, most, holeAt);
            int[] v = worstView;
            compare(low, high, scale, v[0], v[1], v[2], v[3], v[4],
                    new File(out, name + "_worst.png"));
        }
    }

    private static void compare(Engine low, Engine high, int scale, int zone, int x,
                                int z, int y, int angle, File file) throws Exception {
        high.setResolution(scale);
        low.render(zone, x, z, y, angle);
        high.render(zone, x, z, y, angle);
        HdView hd = high.hd();
        BufferedImage im = new BufferedImage(hd.width * 2 + 8, hd.height,
                                             BufferedImage.TYPE_INT_RGB);
        for (int r = 0; r < hd.height; r++) {
            for (int c = 0; c < hd.width; c++) {
                im.setRGB(c, r, rgb(low(low.state(), c / scale, r / scale)));
                im.setRGB(hd.width + 8 + c, r, rgb(hd.pixels[r * hd.width + c]));
            }
        }
        ImageIO.write(im, "png", file);
        System.out.printf("   difference %.2f -> %s%n", difference(low.state(), hd), file);
    }

    private static int low(EngineState s, int column, int row) {
        return s.screen[s.rowStart(row) + EngineState.columnWord(column)];
    }

    private static int high(HdView hd, int column, int row) {
        int half = hd.scale / 2;
        return hd.pixels[(row * hd.scale + half) * hd.width + column * hd.scale + half];
    }

    private static double difference(EngineState s, HdView hd) {
        long sum = 0;
        for (int r = 0; r < H; r++) {
            for (int c = 0; c < W; c++) {
                int a = low(s, c, r), b = high(hd, c, r);
                sum += Math.abs((a >> 8 & 15) - (b >> 8 & 15))
                     + Math.abs((a >> 4 & 15) - (b >> 4 & 15))
                     + Math.abs((a & 15) - (b & 15));
            }
        }
        return sum / 3.0 / (W * H);
    }

    private static int holes(HdView hd) {
        int n = 0;
        for (short p : hd.pixels) {
            if (p == HOLE) {
                n++;
            }
        }
        return n;
    }

    private static int rgb(int v) {
        return (v >> 8 & 15) * 17 << 16 | (v >> 4 & 15) * 17 << 8 | (v & 15) * 17;
    }
}
