package ab3d.tools;

import ab3d.engine.Fixed;
import ab3d.data.FloorLine;
import ab3d.data.GameData;
import ab3d.data.Level;

/** Replays one move against one line and prints what each test decides. */
public final class OneMove {

    public static void main(String[] args) throws Exception {
        GameData game = GameData.fromSystemProperty();
        Level lv = Level.load(game, args[0]);
        int line = Integer.parseInt(args[1]);
        int ox = Integer.parseInt(args[2]), oz = Integer.parseInt(args[3]);
        int nx = Integer.parseInt(args[4]), nz = Integer.parseInt(args[5]);
        int extLen = 40;

        FloorLine fl = lv.floorLine(line);
        System.out.printf("line %d: (%d,%d) d(%d,%d) len %d toZone %d%n",
                          line, fl.x1, fl.z1, fl.dx, fl.dz, fl.length, fl.toZone);
        System.out.printf("move (%d,%d) -> (%d,%d)%n", ox, oz, nx, nz);

        int dxl = (short) fl.dx, dzl = (short) fl.dz;
        int cross = Fixed.mul(dzl, nx - fl.x1) - Fixed.mul(dxl, nz - fl.z1);
        int len = (short) (fl.length + extLen);
        System.out.printf("  cross(new) %d, len+ext %d, d = %d%n",
                          cross, len, Fixed.divide(cross, len));

        // first pass: the projection and the segment test
        int past = Fixed.divide(cross, len);
        int px = (short) (-Fixed.divide(Fixed.mul(past, dzl), len) + nx);
        int pz = (short) (Fixed.divide(Fixed.mul(past, dxl), len) + nz);
        int rx = (short) (px - fl.x1), rz = (short) (pz - fl.z1);
        System.out.printf("  pass 1: projected (%d,%d), relative (%d,%d)%n", px, pz, rx, rz);
        System.out.printf("          on the segment? %s  (|dx| %d |dz| %d)%n",
                          onSeg(rx, rz, dxl, dzl), Math.abs(dxl), Math.abs(dzl));
        System.out.printf("          cross after the slide would be %d%n",
                          Fixed.mul(dzl, px - fl.x1)
                        - Fixed.mul(dxl, pz - fl.z1));

        // second pass: the straddle test
        int g = (short) (nx - ox), h = (short) (nz - oz);
        long first = (long) Fixed.mul(fl.x1 - ox, h) - Fixed.mul(fl.z1 - oz, g);
        long second = (long) Fixed.mul(fl.x1 + dxl - ox, h)
                    - Fixed.mul(fl.z1 + dzl - oz, g);
        System.out.printf("  pass 2: straddle first %d (needs <= 0), second %d (needs >= 0)%n",
                          first, second);
        long num = (long) Fixed.mul(h, ox - fl.x1) + Fixed.mul(g, fl.z1 - oz);
        long den = (long) Fixed.mul(h, dxl) - Fixed.mul(g, dzl);
        System.out.printf("          parameter num %d den %d -> %s%n", num, den,
                          den == 0 ? "no crossing"
                                   : (den > 0 ? (num >= 0 && den >= num) : (num <= 0 && den <= num))
                                     ? "crosses" : "outside [0,1]");
    }

    private static boolean onSeg(int rx, int rz, int dx, int dz) {
        int ax = Math.abs(dx), az = Math.abs(dz);
        if (az > ax) {
            return rz > 0 ? (dz >= -4 && rz <= dz + 4) : (dz <= 4 && rz >= dz - 4);
        }
        return rx > 0 ? (dx >= -4 && rx <= dx + 4) : (dx <= 4 && rx >= dx - 4);
    }
}
