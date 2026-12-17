package ab3d.tools;

import ab3d.data.GameData;
import ab3d.data.SineTable;
import ab3d.engine.Fixed;

/**
 * Compares the floor's per-column step with the step the geometry asks for.
 *
 * The engine carries the step in two pieces: a whole number of texels in bits 8
 * to 13 of the packed word, and a fraction that accumulates in the high half and
 * adds one more texel whenever it carries. The effective step is therefore the
 * integer plus the carry rate, and that is what this compares -- a drift along
 * the row means these two disagree, while a mere phase difference does not.
 */
public final class StepCheck {

    public static void main(String[] args) throws Exception {
        SineTable sine = SineTable.load(GameData.fromSystemProperty());
        int ypos = 12288;
        System.out.println("  angle  row    v step (engine)   v step (geometry)   error");
        double worst = 0;
        for (int a = 0; a < 4096; a += 128) {
            int sinv = sine.sin(a), cosv = sine.cos(a);
            for (int row = 8; row <= 32; row += 8) {
                int depth = ypos / row;
                int across = -Fixed.mul(depth, sinv);

                int scaled = (across >> 6);
                int fraction = (short) scaled;                 // the fraction
                int whole = ((short) (scaled >> 8) & 0x3f00) >> 8;
                if (whole > 31) {
                    whole -= 64;                         // the field is six bits
                }
                // carries per column, as a signed rate
                // The fraction is carried into the whole part, so it is
                // unsigned: 0xffe8 is 0.9996 of a texel, not minus a thousandth.
                double carry = (fraction & 0xffff) / 65536.0;
                double engine = whole + carry;

                double z = depth / 2.0;
                double geometry = -(z / 64.0) * (sinv / 32768.0);

                double err = Math.abs(engine - geometry);
                worst = Math.max(worst, err);
                if (a == 3072 && row == 8) {
                    System.out.printf("    depth=%d sinv=%d across=%d scaled=%d "
                                    + "asr8=%d masked=%04x whole=%d fraction=%d%n",
                                      depth, sinv, across, scaled,
                                      (scaled >> 8),
                                      (short) (scaled >> 8) & 0x3f00,
                                      whole, fraction);
                }
                if (a % 1024 == 0) {
                    System.out.printf("  %5d %4d   %14.4f   %17.4f   %6.4f%n",
                                      a, row, engine, geometry, err);
                }
            }
        }
        System.out.printf("  worst disagreement over the sweep: %.4f texels a column%n",
                          worst);
    }
}
