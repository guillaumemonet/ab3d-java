package ab3d.game;

/**
 * {@code CALCPASSWORD} and {@code PASSLINETOGAME}, from source/CONTROLLOOP.s.
 *
 * The password is the whole of what the game carries between levels: how much
 * energy the player has, which guns, how much ammunition in each, and the
 * furthest level reached. It is sixteen letters because it is eight bytes shown
 * a nibble at a time, and each nibble is written as a letter from A so that
 * nothing in it can be mistyped as a digit.
 *
 * Two things stop a made-up password working. Six of the eight bytes carry a
 * parity bit in bit seven, which {@code GETPARITY} sets and {@code CHECKPARITY}
 * tests; and the byte holding the guns and the level is repeated as a checksum,
 * exclusive-ored with 181, negated and fifty added, all on one byte. Then the eight bytes are interleaved one bit
 * at a time with their own reverse, complemented, so a single letter changed
 * moves bits in two places at once.
 *
 * This matters here for one reason beyond completeness: {@code playgame} copies
 * {@code MAXLEVEL} into {@code PLOPT}, and {@code MAXLEVEL} is only ever set from a
 * password. The menu names the level but cannot choose it -- the password is the
 * choice.
 */
public final class Password {

    /** Eight bytes, sixteen letters. */
    public static final int BYTES = 8, LETTERS = 16;
    /** The checksum: the byte exclusive-ored with 181, negated, fifty added, all in eight bits. */
    private static final int CHECK_EOR = 0xb5, CHECK_ADD = 50;

    /**
     * What a password carries.
     *
     * @param gunFlags which guns are held, as {@code GETSTATS} reads them:
     *                 bits seven to four of the second byte, for guns one,
     *                 two, four and seven -- here bits three to nought
     * @param gunAmmo  the rounds in guns nought, one, two, four and seven
     */
    public record State(int energy, int level, int gunFlags, int[] gunAmmo) {
        public State {
            gunAmmo = gunAmmo.clone();
        }
    }

    private Password() {
    }

    /**
     * {@code GETPARITY}: bit seven made to even out the other seven.
     *
     * The loop runs over bits six down to nought and flips bit seven on each set
     * bit, so bit seven ends up holding the parity of the rest.
     */
    public static int parity(int value) {
        value &= 0xff;
        for (int bit = 6; bit >= 0; bit--) {
            if ((value & (1 << bit)) != 0) {
                value ^= 0x80;                       // bit seven flipped
            }
        }
        return value;
    }

    /** {@code CHECKPARITY}: true when bit seven agrees with the other seven. */
    public static boolean parityOk(int value) {
        int parity = 0;
        for (int bit = 6; bit >= 0; bit--) {
            if ((value & (1 << bit)) != 0) {
                parity ^= 0x80;
            }
        }
        return (value & 0x80) == parity;
    }

    /**
     * {@code CALCPASSWORD}: the eight bytes, before they are mixed.
     *
     * The gun nibble is worked out by {@link #gunBits}, the way the original
     * works it out; it comes to the four guns in bits seven to four, which is
     * where {@code GETSTATS} reads them back.
     */
    public static int[] buffer(State s) {
        int[] b = new int[BYTES];
        b[0] = parity(s.energy() & 0xff);
        b[1] = gunBits(s.gunFlags()) | (s.level() & 0x0f);
        for (int i = 0; i < 5 && i < s.gunAmmo().length; i++) {
            b[2 + i] = parity((s.gunAmmo()[i] >> 3) & 0xff);
        }
        b[7] = check(b[1]);
        return b;
    }

    /** The checksum: exclusive-or with 181, negate, add fifty, each wrapping in a byte. */
    /**
     * {@code CALCPASSWORD}'s guns: the low byte set to all ones if the gun is
     * held, all zeros if not, then the whole 16-bit word shifted left one -- four
     * times, the last without the shift -- then the word shifted right three and
     * only the top four bits of its low byte kept.
     * Each shift carries the earlier answers up into the high byte, so all four
     * survive, the first gun highest -- run as the original runs it.
     *
     * @param flags bit 3 gun one, bit 2 gun two, bit 1 gun four, bit 0 gun seven,
     *              as {@link #decode} gives them back
     */
    static int gunBits(int flags) {
        int word = 0;
        for (int i = 3; i >= 0; i--) {
            word = (word & 0xff00) | ((flags >> i & 1) != 0 ? 0xff : 0);   // low byte all ones or all zeros
            if (i > 0) {
                word = (word << 1) & 0xffff;                                // whole word left one, in 16 bits
            }
        }
        return (word >> 3) & 0xf0;
    }

    public static int check(int value) {
        return (-((value ^ CHECK_EOR) & 0xff) + CHECK_ADD) & 0xff;
    }

    /**
     * {@code mixemup}, then {@code putinpassline}.
     *
     * Four words, each built from one byte taken forwards and one taken
     * backwards and complemented, a bit of each in turn. The first bit shifted
     * out ends highest, which is why the loop reads as reversing them.
     */
    public static String encode(State s) {
        int[] b = buffer(s);
        int[] pass = new int[BYTES];
        for (int i = 0; i < 4; i++) {
            int forwards = b[i] & 0xff;
            int backwards = ~b[7 - i] & 0xff;            // complemented, as a byte
            int mixed = 0;
            for (int k = 0; k < 8; k++) {
                mixed = ((mixed << 1) | (forwards & 1)) & 0xffff;   // one bit shifted out of each byte in turn, into the bottom
                forwards >>= 1;
                mixed = ((mixed << 1) | (backwards & 1)) & 0xffff;
                backwards >>= 1;
            }
            pass[i * 2] = (mixed >> 8) & 0xff;       // the word is stored high byte first
            pass[i * 2 + 1] = mixed & 0xff;
        }
        StringBuilder out = new StringBuilder(LETTERS);
        for (int i = 0; i < BYTES; i++) {
            out.append((char) ('A' + (pass[i] & 0xf)));         // low nibble first
            out.append((char) ('A' + ((pass[i] >> 4) & 0xf)));
        }
        return out.toString();
    }

    /**
     * {@code PASSLINETOGAME}: the letters back to a state, or null.
     *
     * Every one of the six parity bytes and the checksum has to agree; the
     * original answers {@code illega} with {@code -1} and changes nothing.
     */
    public static State decode(String letters) {
        if (letters == null || letters.length() < LETTERS) {
            return null;
        }
        int[] pass = new int[BYTES];
        for (int i = 0; i < BYTES; i++) {
            int low = (letters.charAt(i * 2) - 'A') & 0xf;
            int high = (letters.charAt(i * 2 + 1) - 'A') & 0xf;
            pass[i] = (high << 4) | low;
        }
        int[] b = new int[BYTES];
        for (int i = 0; i < 4; i++) {
            int mixed = (pass[i * 2] << 8) | pass[i * 2 + 1];
            int forwards = 0, backwards = 0;
            for (int k = 0; k < 8; k++) {
                backwards = ((backwards << 1) | (mixed & 1)) & 0xff;   // the complemented stream
                mixed >>= 1;
                forwards = ((forwards << 1) | (mixed & 1)) & 0xff;
                mixed >>= 1;
            }
            b[7 - i] = ~backwards & 0xff;                // complemented, and stored from the end backwards
            b[i] = forwards;
        }

        for (int i : new int[]{0, 2, 3, 4, 5, 6}) {
            if (!parityOk(b[i])) {
                return null;                      // a parity mismatch goes to illega
            }
        }
        if (check(b[1]) != b[7]) {
            return null;
        }
        int[] ammo = new int[5];
        for (int i = 0; i < 5; i++) {
            ammo[i] = (b[2 + i] & 0x7f) << 3;
        }
        // GETSTATS: bits seven, six, five and four into guns 1, 2, 4 and 7
        return new State(b[0] & 0x7f, b[1] & 0x0f, (b[1] >> 4) & 0x0f, ammo);
    }
}
