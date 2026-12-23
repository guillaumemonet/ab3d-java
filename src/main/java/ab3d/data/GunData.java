package ab3d.data;

import java.io.IOException;

/**
 * {@code PLR1_GunData}, from source/jg.s: eight guns of thirty-two bytes.
 *
 * jg.s writes the layout out above the table:
 *
 * <pre>
 *   0 (w)  ammo left
 *   2 (b)  ammo per shot
 *   3 (b)  gun noise
 *   4 (b)  ammo in a clip -- what a pickup adds, shifted up three
 *   5 (b)  visible or instant: nought for a bullet that flies, 255 for a hit
 *   6 (b)  damage
 *   7 (b)  got gun
 *   8 (w)  delay between shots
 *  10 (w)  how long a bullet lives, or -1
 *  12 (w)  click or hold down
 *  14 (w)  bullet speed
 *  22 (w)  which bullet it fires
 * </pre>
 *
 * Only five of the eight are reachable. {@code pickweap} in PLR1CONTROL.s reads
 * the number keys one to five and puts them through {@code GUNVALS}, which is
 * {@code 0, 7, 1, 4, 2} -- so the pulse rifle, shotgun, plasma gun, grenade
 * launcher and rocket launcher are slots nought, seven, one, four and two, and
 * slots three, five and six are never selected. That is why two entries of
 * {@code GunAnims} are two zero longwords.
 *
 * Reading the table out of the assembly keeps the one copy, and the one
 * expression in it -- {@code 90*8} for the flame thrower's ammunition -- is
 * worked out rather than rounded to whatever it looked like.
 */
public final class GunData {

    public static final int GUNS = 8, RECORD = 32;

    /** Offsets jg.s names above the table. */
    public static final int AMMO = 0, PER_SHOT = 2, NOISE = 3, CLIP = 4;
    public static final int INSTANT = 5, DAMAGE = 6, GOT_GUN = 7;
    public static final int DELAY = 8, LIFETIME = 10, HOLD = 12, SPEED = 14;
    public static final int BULLET = 22;
    /**
     * The three words the bullet takes from the gun that fired it.
     *
     * jg.s does not name them above the table -- they are three zero words
     * for every gun but one -- and what they are only shows in
     * {@code PLR1FIREBULLET}, which copies sixteen to {@code shotgrav} and
     * eighteen to {@code shotflags} and adds twenty to the aim. The grenade
     * launcher is the gun that uses them: sixty, three, and minus a thousand,
     * which is a shot lobbed upward that falls and bounces.
     */
    public static final int SHOT_GRAV = 16, SHOT_FLAGS = 18, SHOT_RISE = 20;

    /** {@code GUNVALS}: which slot each of the number keys one to five picks. */
    public static final int[] GUNVALS = {0, 7, 1, 4, 2};
    /** {@code 80*8}, what the ammunition word is compared with: an ammunition clip will not go past this. */
    public static final int AMMO_MAX = 80 * 8;
    /** {@code AmmoInGuns}: what picking a gun up gives it. */
    public static final int[] AMMO_IN_GUNS = {0, 5, 1, 0, 1, 0, 0, 5};

    private final byte[] data = new byte[GUNS * RECORD];

    public static GunData load(GameData game) throws IOException {
        return fromExe(game.exe());
    }

    /** Les huit fiches du joueur 1, telles qu'assemblées, lues dans l'exécutable. */
    public static GunData fromExe(ShippedExe x) {
        ShippedExe.Span at = ShippedExe.struct("PLR1_GunData");
        int[] d = new int[GUNS * RECORD];
        for (int i = 0; i < d.length; i++) {
            d[i] = x.u8(at.hunk(), at.at() + i);
        }
        return new GunData(d);
    }

    GunData(int[] saved) {
        for (int i = 0; i < data.length && i < saved.length; i++) {
            data[i] = (byte) saved[i];
        }
    }

    public int word(int gun, int offset) {
        int at = gun * RECORD + offset;
        return (short) (((data[at] & 0xff) << 8) | (data[at + 1] & 0xff));
    }

    public void setWord(int gun, int offset, int value) {
        int at = gun * RECORD + offset;
        data[at] = (byte) (value >> 8);
        data[at + 1] = (byte) value;
    }

    public int unsigned(int gun, int offset) {
        return word(gun, offset) & 0xffff;
    }

    public int byteAt(int gun, int offset) {
        return data[gun * RECORD + offset] & 0xff;
    }

    public void setByte(int gun, int offset, int value) {
        data[gun * RECORD + offset] = (byte) value;
    }

    /**
     * {@code DEFAULTGAME}: the state a new game starts from.
     *
     * The table as assembled is not it. A fresh game gives the pistol a hundred
     * and sixty rounds and its {@code gotgun}, then clears both fields on every
     * other gun it can reach -- including the flame thrower, whose ninety clips
     * in the table are wiped before anyone sees them. So the assembled values
     * are defaults for the fields the routine does not touch, and the ammunition
     * and ownership come from here.
     */
    public void defaultGame() {
        setWord(0, AMMO, 160);                     // 160 in the first gun's ammunition word
        setByte(0, GOT_GUN, 0xff);                 // its got-gun byte set to 255
        for (int slot : new int[]{1, 2, 3, 4, 7}) {
            setByte(slot, GOT_GUN, 0);
            setWord(slot, AMMO, 0);
        }
    }

    /** The got-gun byte, offset 7 of the gun's record, non-zero: whether the player has this one at all. */
    public boolean has(int gun) {
        return byteAt(gun, GOT_GUN) != 0;
    }

    /** The ammunition word, taken as signed, shifted right three keeping its sign: what the ammunition bar shows. */
    public int shownAmmo(int gun) {
        return word(gun, AMMO) >> 3;
    }
}
