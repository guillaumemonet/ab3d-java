package ab3d.tools;

import ab3d.data.GameData;
import ab3d.data.Level;
import ab3d.data.SineTable;
import ab3d.engine.EngineState;
import ab3d.engine.FloorDraw;

/** Prints v column by column, engine against geometry, for one row. */
public final class ColStep {

    public static void main(String[] args) throws Exception {
        GameData game = GameData.fromSystemProperty();
        Level lv = Level.load(game, "level_c");
        SineTable sine = SineTable.load(game);
        int a = Integer.getInteger("angle", 1792), row = 10, ypos = 12288;
        int xoff = 0, zoff = 0;

        EngineState es = new EngineState(lv);
        es.sinval = sine.sin(a);
        es.cosval = sine.cos(a);
        es.sxoff = xoff << 16;
        es.szoff = zoff << 16;
        FloorDraw fd = new FloorDraw(es);

        int depth = ypos / row;
        FloorDraw.RowWalk w = fd.rowWalk(depth, 0, 0);
        double z = depth / 2.0;
        double s = es.sinval / 32768.0, c = es.cosval / 32768.0;
        double wz = zoff + z * c + 0.75 * z * s;
        double vstep = -(z / 64.0) * s;

        System.out.printf("depth %d, v step %.4f, start u %d v %d%n",
                          depth, vstep, w.u(), w.v());
        for (int k = 0; k <= 80; k++) {
            int ev = w.v();
            int fv = ((int) Math.floor(wz + k * vstep)) & 63;
            if (k % 20 == 0) {
                System.out.printf("  col %2d  engine v %2d  float v %2d  %s%n",
                                  k, ev, fv, ev == fv ? "" : "<<<");
            }
            w.step();
        }
    }
}
