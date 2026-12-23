package ab3d.engine;

import ab3d.data.ColBox;
import ab3d.data.GameObject;
import ab3d.data.GunData;
import ab3d.data.Level;
import ab3d.data.SineTable;

/**
 * {@code Player1Shot} and {@code CalcPLR1InLine}, from source/PLAYERSHOOT.s and
 * source/jg.s.
 *
 * The file is included from {@code anims} rather than from the main, with
 * its name written in capitals, and {@code objmoveanim} calls it
 * before everything else -- before the switches, the doors, the lifts and the
 * object handler. It is easy to miss on a first reading of the include tree and
 * conclude that this build cannot shoot at all.
 *
 * Aiming is not done by pointing. {@code CalcPLR1InLine} works out, for every
 * object, whether it is in front of the player and within its own half-width of
 * the line of sight, and the shot then takes the nearest of those -- so the
 * player aims by turning until something is in the corridor, and the height
 * difference is what the bullet's vertical speed is set from.
 *
 * A gun is either instant -- each pellet is rolled for against the distance, and
 * bursts on the target or on the wall behind it -- or it makes a shot that
 * flies, which {@link Bullets} moves from then on.
 */
public final class PlayerShot {

    /** The type mask, a bit per type: which types may be shot at. */
    private static final int TARGETABLE = 0b1111111111110111000001;
    /** Added to {@code tempyoff}: the gun is held this far below the eye. */
    public static final int MUZZLE_HEIGHT = 20 * 128;
    /** Added, on 32 bits, to the height difference before the vertical aim is worked out. */
    private static final int AIM_RISE = 18 * 256;
    /** The signed divisor of the height difference: how far off vertically still counts, per unit. */
    private static final int AIM_SLOPE = 44;

    /** {@code numlives} is byte eighteen of the record, with the type byte above it. */
    private static final int NUM_LIVES = 18, TYPE = 16, FLAGS = 17;
    private static final int IN_PLAY_ZONE = 12, HEIGHT = 4;

    private final Level lv;
    /** The gun record's byte three is the sample number: each gun has its own noise. */
    public Sound sound = Sound.SILENT;
    private final SineTable sine;
    private final ColBox boxes;
    private final GunData guns;

    /** {@code PLR1_ObsInLine} and {@code PLR1_ObjDists}. */
    public final boolean[] inLine;
    public final int[] dists;

    /** {@code PLR1_TimeToShoot}. */
    public int timeToShoot;
    /** {@code PLR1_GunFrame}: set to the animation's length when a shot goes. */
    public int gunFrame;
    /** Which object the last shot was aimed at, or -1. */
    public int lastTarget = -1;
    /** Shots fired and shots refused for want of ammunition, for checking. */
    public int fired, dryFired;

    public PlayerShot(Level level, SineTable sine, ColBox boxes, GunData guns) {
        this.lv = level;
        this.sine = sine;
        this.boxes = boxes;
        this.guns = guns;
        this.inLine = new boolean[level.objects.size()];
        this.dists = new int[level.objects.size()];
    }

    /**
     * {@code CalcPLR1InLine}, which jg.s runs once a frame before the controls.
     *
     * Each object's position is turned into the player's own frame: one axis
     * along the line of sight, the other across it. Anything at or behind the
     * player is out, and anything further across than its own half-width is out.
     * The along-axis distance is kept, and that is what the shot sorts by.
     */
    public void calcInLine(int px, int pz, int sinval, int cosval) {
        for (int i = 0; i < lv.objects.size(); i++) {
            int base = lv.ptrObjects + i * GameObject.SIZE;
            int pt = lv.data.s16(base);
            if (pt < 0 || pt >= lv.objectPointX.length
                    || lv.data.s16(base + IN_PLAY_ZONE) < 0) {
                inLine[i] = false;                  // a negative zone word: out of play
                dists[i] = 0;
                continue;
            }
            int dx = lv.objectPointX[pt] - px;
            int dz = lv.objectPointZ[pt] - pz;

            // across the line of sight, either way, and along it
            long across = Math.abs((long) Fixed.mul(dx, cosval)
                                   - Fixed.mul(dz, sinval)) >> 16;
            long along = (long) Fixed.mul(dx, sinval) + Fixed.mul(dz, cosval);
            int depth = (short) (along >> 14);

            inLine[i] = depth > 0
                    && across <= boxes.width(lv.data.u8(base + TYPE));
            dists[i] = depth;
        }
    }

    /**
     * {@code Player1Shot}, as far as the shot itself.
     *
     * @param fire    {@code p1_fire}, held
     * @param clicked {@code p1_clicked}, this frame only
     * @param frames  {@code TempFrames}
     * @return true when a shot went
     */
    /** The shots that fly, and where the player stands for them. */
    public Bullets bullets;
    public int playerZone;
    public boolean playerInTop;
    /** {@code tempxdir} and {@code tempzdir}: the way the player faces. */
    public int dirX, dirZ;

    public boolean fire(int gun, boolean fire, boolean clicked, int frames,
                        int px, int pz, int playerY, int playerHeight,
                        int maxFrame) {
        lastTarget = -1;
        lastHits = 0;

        if (timeToShoot != 0) {
            timeToShoot = Math.max(0, timeToShoot - frames);
            return false;                           // PLR1_nofire
        }
        if (gun < 0 || gun >= GunData.GUNS) {
            return false;
        }
        // the gun's hold word: nought means it waits for a click, not a hold
        boolean wants = guns.word(gun, GunData.HOLD) == 0 ? clicked : fire;
        if (!wants) {
            return false;
        }

        // findclosestinline: the nearest thing in the corridor that can be shot
        int best = 0x7fff;
        int target = -1;
        long targetYDiff = 0;
        for (int i = 0; i < lv.objects.size(); i++) {
            int base = lv.ptrObjects + i * GameObject.SIZE;
            if (lv.data.s16(base) < 0) {
                break;                              // a negative point ends the list
            }
            if (!inLine[i]) {
                continue;
            }
            if ((lv.data.u8(base + FLAGS) & 1) == 0) {
                continue;                           // bit nought of the flags byte
            }
            if (lv.data.s16(base + IN_PLAY_ZONE) < 0) {
                continue;
            }
            int type = lv.data.u8(base + TYPE);
            if (type > 21 || (TARGETABLE & (1 << type)) == 0) {
                continue;                           // the type's bit is not in the mask
            }
            if (lv.data.u8(base + NUM_LIVES) == 0) {
                continue;                           // no lives left
            }
            int dist = dists[i];
            long dy = ((long) lv.data.s16(base + HEIGHT) << 7) - playerY;
            long rise = Math.abs(dy) / AIM_SLOPE;
            if (rise > dist) {
                continue;                           // signed word compare: too far off vertically
            }
            if (dist > best) {
                continue;                           // signed word compare: not the nearest so far
            }
            best = dist;
            target = i;
            targetYDiff = dy;
        }

        // the ammunition, which is spent whether or not anything was lined up
        int have = guns.unsigned(gun, GunData.AMMO);
        int perShot = guns.byteAt(gun, GunData.PER_SHOT);
        if (have < perShot) {
            dryFired++;
            // sample twelve at volume 300: the empty click
            sound.play(Sound.NO_AMMO, 0, 0, 300, 0xfb, false);
            return false;
        }

        aimRise = target < 0 ? 0 : verticalSpeed(best, targetYDiff, playerHeight,
                                                 guns.word(gun, GunData.SPEED));
        // the gun's own sample at volume 300
        sound.play(guns.byteAt(gun, GunData.NOISE), 0, 0, 300, 0xfb, false);
        timeToShoot = guns.word(gun, GunData.DELAY);   // the gun's delay word into PLR1_TimeToShoot
        gunFrame = maxFrame;                        // the gun animation restarts from MaxFrame
        guns.setWord(gun, GunData.AMMO, have - perShot);
        lastTarget = target;
        fired++;

        // the gun's instant byte: an instant gun does its damage now, a visible one makes a
        // bullet that flies. FIREBULLETS rolls once per pellet against the
        // distance -- the further away, the more of them miss -- and each hit
        // does the gun's damage byte.
        if (guns.byteAt(gun, GunData.INSTANT) == 0) {
            // PLR1FIREBULLET: a shot that flies, whether or not anything was
            // lined up -- an unaimed rocket still goes where the player looks.
            // The drop from the eye to the gun is added twice over.
            if (bullets != null) {
                bullets.firePlayer(guns, gun, px, pz, playerY + 2 * MUZZLE_HEIGHT,
                                   playerZone, playerInTop, dirX, dirZ,
                                   aimRise, TARGETABLE);
            }
        } else if (target >= 0) {
            int pellets = guns.word(gun, GunData.BULLET);
            int hit = 0;
            for (int i = 0; i < pellets; i++) {
                if (!hits(target, px, pz)) {
                    missed(gun, target, px, pz, playerY + MUZZLE_HEIGHT);
                } else if (hitTarget(gun, target)) {
                    hit++;
                }
            }
            pelletsFired += pellets;
            pelletsHit += hit;
            lastHits = hit;
        } else if (bullets != null) {
            // nothingtoshoot: straight ahead, a little high or low, into the wall
            int wander = ((next() >>> 16) & 0xfff) - 0x800;
            bullets.shootWall(gun, playerZone, playerInTop, px, pz,
                              playerY + MUZZLE_HEIGHT, dirX >> 7, dirZ >> 7, wander);
        }

        return true;
    }

    /** The bullet's vertical speed, for when a flying shot is ported. */
    public int aimRise;
    /** Pellets thrown and pellets that landed, for checking the spread. */
    public int pelletsFired, pelletsHit;
    /** How many of the last shot's pellets landed on {@link #lastTarget}. */
    public int lastHits;
    /** A fixed sequence, so a run can be repeated when checking. */
    private int rand = 0x1234567;

    /**
     * {@code FIREBULLETS}: one pellet against the squared distance.
     *
     * A random number under fifteen bits is doubled and compared against the
     * squared distance shifted down six. So the chance of a hit falls off with
     * the square of the range, and at close quarters every pellet lands.
     */
    private boolean hits(int target, int px, int pz) {
        int pt = lv.data.s16(lv.ptrObjects + target * GameObject.SIZE);
        if (pt < 0 || pt >= lv.objectPointX.length) {
            return false;
        }
        long dx = (short) (lv.objectPointX[pt] - px);
        long dz = (short) (lv.objectPointZ[pt] - pz);
        long needed = (dx * dx + dz * dz) >> 6;
        long rolled = ((next() >>> 16) & 0x7fff) * 2L;
        return rolled > needed;
    }

    private int next() {
        rand = rand * 1103515245 + 12345;
        return rand;
    }

    /**
     * {@code PLR1HITINSTANT}: a burst on the target, the damage, and a push.
     *
     * The damage is written after a free record is found for the burst, so with
     * the pool full the shot does nothing.
     */
    private boolean hitTarget(int gun, int target) {
        int base = lv.ptrObjects + target * GameObject.SIZE;
        int pt = lv.data.s16(base);
        if (bullets != null && !bullets.puff(gun, lv.objectPointX[pt], lv.objectPointZ[pt],
                lv.data.s16(base + HEIGHT) << 7, lv.data.s16(base + IN_PLAY_ZONE),
                lv.data.u8(base + Obj.IN_TOP) != 0)) {
            return false;
        }
        int damage = guns.byteAt(gun, GunData.DAMAGE);
        int at = base + Obj.DAMAGE_TAKEN;
        lv.data.setU8(at, (lv.data.u8(at) + damage) & 0xff);   // a byte add: wraps
        lv.data.setS16(base + Obj.IMPACT_X, (dirX << 3) >> 16);
        lv.data.setS16(base + Obj.IMPACT_Z, (dirZ << 3) >> 16);
        damageDealt += damage;
        return true;
    }

    /**
     * {@code PLR1MISSINSTANT}: past the target and into the wall behind it.
     *
     * The original takes the height to aim at from whatever follows the list of
     * objects; here it is the target's own.
     */
    private void missed(int gun, int target, int px, int pz, int y) {
        int base = lv.ptrObjects + target * GameObject.SIZE;
        int pt = lv.data.s16(base);
        if (bullets != null) {
            bullets.shootWall(gun, playerZone, playerInTop, px, pz, y,
                              (short) (lv.objectPointX[pt] - px) >> 1,
                              (short) (lv.objectPointZ[pt] - pz) >> 1,
                              ((lv.data.s16(base + HEIGHT) << 7) - y) >> 1);
        }
    }

    /** Total damage handed out, for checking. */
    public int damageDealt;

    /**
     * How fast the bullet must rise to meet the target.
     *
     * The distance is shifted right by the bullet's speed rather than divided by
     * it, so the speed field is a shift count, and a distance that shifts down
     * to nothing is treated as one.
     */
    private static int verticalSpeed(int dist, long yDiff, int playerHeight,
                                     int speed) {
        int time = Math.max(1, dist >> (speed & 15));
        return (int) ((yDiff - playerHeight + AIM_RISE) / time);
    }

    /** Counts the gun's animation down, after the draw: one more than the frames. */
    public void ageGunFrame(int frames) {
        gunFrame = Math.max(0, gunFrame - frames - 1);
    }

    /** The sine table, kept so the caller need not pass it twice. */
    public SineTable sine() {
        return sine;
    }
}
