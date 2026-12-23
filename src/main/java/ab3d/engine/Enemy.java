package ab3d.engine;

import ab3d.data.Level;

/**
 * The enemy routines, from the files source/aliencontrol.s pulls in.
 *
 * Those files are near-copies of one another. Running a diff over
 * NormalAlien.s and MutantMarine.s -- nine hundred and fifty lines each --
 * turns up about thirty lines that genuinely differ, and all of them are
 * numbers: how tall the thing is, how far above its floor it stands, which
 * graphic slot it draws from, the frames it dies through, how close it comes
 * before attacking, and whether it circles or walks straight in. So one routine
 * with a table of those numbers says what eleven files say, and says it once.
 *
 * The shape is the same for all of them. Each has three states and the top of
 * the routine chooses: dead and playing out its dying frames, attacking because
 * it can see the player, or prowling. Prowling is not a search -- it walks in
 * whatever direction it faces until it hits something or a timer runs out, then
 * picks a new direction at random. The line-of-sight test at the end of the
 * prowl is what turns it into a threat, and the same bit is what lets the player
 * shoot it: {@code Player1Shot} skips anything that has not noticed the player.
 */
public final class Enemy {

    /**
     * The numbers one kind of enemy differs by.
     *
     * @param slot      the graphic slot, which the original adds as the high
     *                  word of the longword at eight
     * @param dying     the frames it dies through, counted down
     * @param range     what {@code Range} is set to: how close it comes
     * @param circles   whether {@code RunAround} is called, so it arrives at an
     *                  angle rather than head-on
     * @param bite      damage at touching distance, or nought for none
     * @param shoot     damage at a distance, or nought for none
     * @param projectile whether its ranged attack is a bullet that flies rather
     *                  than an instant hit -- a call to {@code FireAtPlayer1} with
     *                  {@code NastyShotData}, which needs {@code ItsABullet}
     * @param falls     whether it dies by dropping to the floor and bursting
     *                  instead of playing a list of frames
     * @param turns     whether a new direction is a turn from the present one
     *                  rather than a fresh angle
     */
    public record Kind(String name, int type, int spriteSize, int extLen,
                       int thingHeight, int standOff, int deadOff, int slot,
                       int[] dying, int range, boolean circles,
                       int bite, int biteGap, int shoot,
                       boolean projectile, boolean falls, boolean turns,
                       int shotType, int shotSpeed, int shotShift,
                       Traits traits) {

        /** For a kind that behaves as the first two files do. */
        Kind(String name, int type, int spriteSize, int extLen,
             int thingHeight, int standOff, int deadOff, int slot,
             int[] dying, int range, boolean circles,
             int bite, int biteGap, int shoot,
             boolean projectile, boolean falls, boolean turns,
             int shotType, int shotSpeed, int shotShift) {
            this(name, type, spriteSize, extLen, thingHeight, standOff, deadOff,
                 slot, dying, range, circles, bite, biteGap, shoot, projectile,
                 falls, turns, shotType, shotSpeed, shotShift, new Traits());
        }
    }

    /** {@code ItsANasty}: the red scurrying alien, forty-two of them placed. */
    public static final Kind NASTY = new Kind(
            "nasty", 0, 0x1f1f, 80, 80 * 128, 40, 64, 0,
            run(11, 33, 15, 32), 160, true, 2, 20, 0, false, false, false, 0, 0, 0);

    /** {@code ItsAMutantMarine}: seventy-seven of them, and it shoots back. */
    public static final Kind MARINE = new Kind(
            "marine", 12, 0x1f1f, 80, 128 * 128, 64, 64, 10,
            run(6, 18, 10, 17, 10, 16), 80, false, 0, 0, 4,
            false, false, false, 0, 0, 0, new Traits().staticAttack());

    /**
     * {@code ItsAToughMarine}: the same again from a different graphic slot.
     *
     * Its shot is not an instant hit. It sets {@code SHOTTYPE} to six and
     * {@code SHOTPOWER} to seven and calls {@code FireAtPlayer1}, which puts a
     * bullet into the shot pool for {@code ItsABullet} to fly -- so the power is
     * carried on the bullet, not applied here.
     */
    public static final Kind TOUGH_MARINE = new Kind(
            "tough", 18, 0x1f1f, 80, 128 * 128, 64, 64, 16,
            run(6, 18, 10, 17, 10, 16), 80, false, 0, 0, 7,
            true, false, false, 6, 32, 4,
            new Traits().scale(0x4545).holdsGround().cool(0, 31, 50)
                    .gun(Sound.FIRE, -10));

    /**
     * {@code ItsAFlameMarine}, which carries a shotgun whatever its name says.
     *
     * Five pellets at two damage each, every one rolled for, and then a wait of
     * two hundred ticks or more.
     */
    public static final Kind FLAME_MARINE = new Kind(
            "flame", 19, 0x1f1f, 80, 128 * 128, 64, 64, 17,
            run(6, 18, 10, 17, 10, 16), 80, false, 0, 0, 2,
            false, false, false, 0, 0, 0,
            new Traits().scale(0x4545).holdsGround().cool(0, 255, 200)
                    .attackWait(30).gun(Sound.SHOTGUN, -100).pellets(5));

    /**
     * {@code ItsAFlyingScalyBall}: the one that is built differently.
     *
     * It flies: it drifts up and down between floor and roof, turning as it goes,
     * and picks a new climb and a new turn every so often instead of a new
     * direction. It has no list of dying frames. Killed, it falls -- sixteen
     * units a tick -- until it reaches the floor, and only then bursts. Its shot
     * is a bullet like the tough marine's.
     */
    public static final Kind FLYING = new Kind(
            "flying", 8, 0x1f1f, 160, 96 * 128, 64, 64, 4,
            new int[0], 120, false, 0, 0, 5, true, true, true, 0, 16, 3,
            new Traits().scale(0x6060).holdsGround().cool(0, 0, 50)
                    .attackWait(30).wait(31, 10).frames(16, 17).walksInAttack()
                    .gun(Sound.WHOOSH, -10).scream(Sound.LOW_SCREAM).flies());

    /** What becomes of a thing once its lives run out. */
    public enum Death {
        /** {@code ThirdTimer} set to 25: it plays its dying frames and lies there. */
        BODY,
        /** The zone word at offset 12 set to -1 whatever hit it: it comes apart and is gone. */
        VANISH,
        /**
         * The type byte at offset 16 set to 4 and the byte at 17 to 8: it turns
         * into a key.
         *
         * The record is rewritten in place -- type four, granting condition
         * bit three, drawn as frame three of the keys sheet at sixteen by
         * sixteen -- so from the next frame {@code ItsAKey} looks after it.
         */
        KEY
    }

    /**
     * What the files differ by beyond the numbers of a {@link Kind}.
     *
     * The defaults are what the red alien and the mutant marine do, the only two
     * that come for the player. Everything else turns to face them and fires from
     * where it stands: it writes {@code oldx} back as its position where the
     * marine writes {@code newx}. Some fire in bursts, some wear armour, two of them fly.
     */
    public static final class Traits {
        int scale = -1;
        /** How many times each hit is halved. */
        public int armour;
        /** Whether a hit that small still takes one. */
        public boolean armourFloor;
        Death death = Death.BODY;
        int goneAt = 40, pieces = -1;
        int attackWait = 25, walkTime = 50, waitMask = 63, waitBase = 20;
        boolean holdsGround, flies, staticAttack, walksInAttack, spawnsEye;
        int burst, coolShift, coolMask = 255, coolBase = 50;
        int frontFrame = -1, fireFrame = -1, walkBase = -1;
        int shotOffMult, shotYOff;
        int scream = Sound.SCREAM, fireSound = Sound.ENEMY_SHOT;
        int fireLight = -100, pellets = 1;

        /** The width and height it is drawn at, a byte each. */
        Traits scale(int size) {
            scale = size;
            return this;
        }

        /** Takes a quarter of every hit. */
        Traits armour(boolean alwaysHurts) {
            armour = 2;
            armourFloor = alwaysHurts;
            return this;
        }

        /** What it leaves, the damage that leaves nothing, and how many pieces. */
        Traits dies(Death how, int nothingLeftAt, int bits) {
            death = how;
            goneAt = nothingLeftAt;
            pieces = bits;
            return this;
        }

        /** How long it takes aim, counted while it prowls. */
        Traits attackWait(int ticks) {
            attackWait = ticks;
            return this;
        }

        /** How long it walks one way. */
        Traits walkTime(int ticks) {
            walkTime = ticks;
            return this;
        }

        /** How long it takes to notice the player: a random part and a fixed one. */
        Traits wait(int mask, int base) {
            waitMask = mask;
            waitBase = base;
            return this;
        }

        Traits holdsGround() {
            holdsGround = true;
            return this;
        }

        Traits flies() {
            flies = true;
            return this;
        }

        /** It does not move its legs while it attacks. */
        Traits staticAttack() {
            staticAttack = true;
            return this;
        }

        Traits walksInAttack() {
            walksInAttack = true;
            return this;
        }

        Traits spawnsEye() {
            spawnsEye = true;
            return this;
        }

        /** Shots to a burst; one at a time when it is not given. */
        Traits burst(int shots) {
            burst = shots;
            return this;
        }

        /** The wait after firing: a random number shifted, masked, and added to. */
        Traits cool(int shift, int mask, int base) {
            coolShift = shift;
            coolMask = mask;
            coolBase = base;
            return this;
        }

        /** The frame that faces the player square on, and the one that fires. */
        Traits frames(int front, int fire) {
            frontFrame = front;
            fireFrame = fire;
            return this;
        }

        /** It has no sides: only this frame and the walk cycle after it. */
        Traits walkBase(int frame) {
            walkBase = frame;
            return this;
        }

        /** How far to the side and up its shots leave from. */
        Traits muzzle(int side, int up) {
            shotOffMult = side;
            shotYOff = up;
            return this;
        }

        /** The noise it fires with and how it lights up. */
        Traits gun(int noise, int light) {
            fireSound = noise;
            fireLight = light;
            return this;
        }

        Traits pellets(int each) {
            pellets = each;
            return this;
        }

        Traits scream(int sample) {
            scream = sample;
            return this;
        }
    }

    /**
     * {@code ItsAHalfWorm}: forty-nine of them, from the sixth level on.
     *
     * It turns to face the player and stays put, then fires four plasma bolts
     * thirty frames apart from a point to its left -- {@code SHOTOFFMULT} of
     * seven hundred -- and waits a hundred frames or more before the next four.
     * Its armour takes a quarter of every hit, and the test that would let a
     * hard enough hit leave no body compares the quartered damage against
     * eighty, which it never reaches: a worm always leaves its body.
     */
    public static final Kind WORM = new Kind(
            "worm", 13, 44 * 256 + 49, 80, 200 * 128, 100, 100, 13,
            run(6, 20, 10, 19, 10, 18), 80, false, 0, 0, 10,
            true, false, false, 5, 16, 3,
            new Traits().scale(90 * 256 + 100).armour(true).dies(Death.BODY, 80, -1)
                    .attackWait(30).holdsGround().burst(4).cool(4, 255, 100)
                    .frames(16, 17).muzzle(700, -10 * 128)
                    .gun(Sound.BADDIE_GUN, -100).scream(Sound.WORM_PAIN));

    /**
     * {@code ItsABigRedThing}: the one at the end of the last level.
     *
     * Twice the reach of anything else, four hundred and fifty-six units tall,
     * and it fires rockets two at a time from its right. Killed, it bursts and
     * leaves a key behind in its own record: that key is condition bit three,
     * which is what opens the way out of the level.
     */
    public static final Kind BIG_RED = new Kind(
            "wellhard", 14, 63 * 256 + 63, 160, 456 * 128, 256, 128, 14,
            new int[0], 80, false, 0, 0, 10,
            true, false, false, 2, 32, 4,
            new Traits().scale(0xfefe).armour(true).dies(Death.KEY, 256, 7)
                    .attackWait(70).walkTime(150).holdsGround().burst(2)
                    .cool(0, 127, 100).frames(16, 17).muzzle(-700, -10 * 128)
                    .gun(Sound.BADDIE_GUN, -100).scream(Sound.WORM_PAIN));

    /**
     * {@code ItsATree}: it does not shoot, it sows.
     *
     * Where the worm would fire, the tree takes a free record from
     * {@code OtherNastyData} and starts an eyeball in it, then waits three
     * hundred frames or more. Its armour has no floor: anything under four
     * damage does nothing at all, not even a cry. Killed, it is gone.
     */
    public static final Kind TREE = new Kind(
            "tree", 16, 31 * 256 + 31, 80, 200 * 128, 100, 64, 15,
            new int[0], 80, false, 0, 0, 0,
            false, false, false, 0, 0, 0,
            new Traits().scale(128 * 256 + 128).armour(false).dies(Death.VANISH, 0, 7)
                    .attackWait(30).holdsGround().cool(0, 127, 300).frames(16, 17)
                    .spawnsEye().scream(Sound.WORM_PAIN));

    /**
     * {@code ItsAEyeBall}: what a tree sows, and nothing places directly.
     *
     * EyeBall.s is FlyingScalyBall.s drawn from the tree's sheet: frames
     * eighteen onward with the walk cycle added and no sides at all, a range of
     * eighty rather than a hundred and twenty, and no dying fall -- whatever
     * kills it, it bursts into ten pieces and is gone.
     */
    public static final Kind EYE = new Kind(
            "eyeball", 17, 0x0f1f, 160, 96 * 128, 64, 64, 15,
            new int[0], 80, false, 0, 0, 5, true, false, true, 0, 16, 3,
            new Traits().scale(0x1020).dies(Death.VANISH, 0, 9).holdsGround()
                    .attackWait(30).wait(31, 10).cool(0, 0, 50).frames(-1, 18)
                    .walkBase(18).gun(Sound.WHOOSH, -10).scream(Sound.LOW_SCREAM)
                    .flies());

    public static final Kind[] KINDS = {NASTY, MARINE, TOUGH_MARINE,
                                        FLAME_MARINE, FLYING, WORM, BIG_RED,
                                        TREE, EYE};

    /** Runs of one repeated word, count then value, in the order the source writes them. */
    private static int[] run(int... pairs) {
        int total = 0;
        for (int i = 0; i < pairs.length; i += 2) {
            total += pairs[i];
        }
        int[] a = new int[total];
        int at = 0;
        for (int i = 0; i < pairs.length; i += 2) {
            for (int k = 0; k < pairs[i]; k++) {
                a[at++] = pairs[i + 1];
            }
        }
        return a;
    }

    public static final int STEP_UP = 20 * 256, STEP_DOWN = 20 * 256;
    /** {@code wallflags}: bit nine alone. */
    public static final int WALL_FLAGS = 0b1000000000;
    /** {@code awayfromwall} set to one: twice the player's standoff. */
    public static final int AWAY_FROM_WALL = 1;
    /** {@code FourthTimer} above 20, compared signed, goes to {@code .cantshoot}. */
    private static final int SHOOT_AT = 20;
    /** A drop limit of two to the twenty-fourth: a flyer may drop as far as it likes. */
    private static final int ANY_DROP = 0x1000000;

    private final Level lv;
    private final AlienControl alien;
    private final MoveObject mover;
    private final Rand rand;
    /** The screams, the hisses and the shots. */
    public Sound sound = Sound.SILENT;
    /** The shot pool, for the kinds that fire something that flies. */
    public Bullets bullets;
    public ab3d.data.GunData guns;
    public ab3d.data.SineTable sine;
    /** The light of each room, which is the light of whatever stands in it. */
    public Lights lights;
    /** Where the player is, and {@code yoff} in full. */
    private AlienControl.Spot player;
    private int playerY;

    /** Times sixteen (a 16-bit shift left four) and added to the height word at offset 4: how fast a dead flyer drops. */
    private static final int FALL_SPEED = 16;

    /** Counters for checking. */
    public int prowled, killed, sawPlayer, charged, bites, shots, unported;
    /**
     * A byte add to {@code damagetaken} in {@code PLR1_Obj}.
     *
     * The player is an object like any other -- a 5 in the byte at offset 16 gives
     * their record the type byte for player one -- and an enemy hurts them by
     * writing into it. {@code USEPLR1} reads it back at the top of the next
     * frame and takes it off {@code PLR1_energy}.
     */
    public int playerDamage;

    /**
     * {@code alan}: a walk cycle shared by every enemy on the screen.
     *
     * Thirty-two longwords, eight each of nought to three, advanced one every
     * fiftieth of a second by the vertical blank, not once a pass: the step an
     * enemy shows depends on the time gone by. Every enemy adds the same step to
     * its own side, which is why a room full of them moves in time.
     */
    private int walk;

    public Enemy(Level level, AlienControl alien, MoveObject mover, Rand rand) {
        this.lv = level;
        this.alien = alien;
        this.mover = mover;
        this.rand = rand;
    }

    /** {@code alframe} takes the next longword of its table once for each tick gone by. */
    public void tickWalk(int ticks) {
        walk = (walk + ticks) & 31;
    }

    /** Puts the cycle where another run of the game has it: the next tick takes entry {@code next}. */
    public void seedWalk(int next) {
        walk = (next - 1) & 31;
    }

    private int walkFrame() {
        return walk >> 3;                           // eight longwords each of 0, 1, 2 and 3
    }

    /** Which kind a type byte names, or null when it has no routine here. */
    public static Kind kindOf(int type) {
        // anims: 15 is not 16, and a type byte below 18, signed, goes to
        // JUMPEYEBALL
        if (type == 15) {
            type = EYE.type();
        }
        for (Kind k : KINDS) {
            if (k.type() == type) {
                return k;
            }
        }
        return null;
    }

    /** One frame of one enemy. */
    public void update(Kind k, int base, int frames, int px, int pz, int py,
                       int playerZone, boolean playerInTop,
                       int sinval, int cosval) {
        routine(k, base, frames, px, pz, py, playerZone, playerInTop, sinval,
                cosval);
        // FindCloseRoom with a distance of 80: on the way out of nearly every
        // path of halfworm.s and FlyingScalyBall.s, and of none of the others
        if (closeRoom != null && (k == WORM || k == FLYING)
                && lv.data.s16(base + Obj.ZONE) >= 0) {
            lv.data.setS16(base + Obj.GRAPHIC_ROOM,
                           closeRoom.find(base, CLOSE_ROOM, k.extLen(), px, pz));
        }
    }

    /** Things bumped into instead of moving, for checking. */
    public int bumped;
    /** {@code Collision}, which keeps things out of each other. */
    public Collision collision;

    /** {@code CollideFlags} with bit five alone: player one alone. */
    private static final int PLAYER1_ONLY = 0b100000;
    /** The longword {@code CollideFlags} set to this mask: the alien's second ask. */
    private static final int NASTY_ATTACK = 0b11111111110111000001;

    /** The longword {@code CollideFlags} is set to before the prowl's move, file by file. */
    /** {@code CollideFlags} as the last prowling caller left it. */
    private static int lastFlags;

    private static int remember(int flags) {
        lastFlags = flags;
        return flags;
    }

    private static int prowlMask(Kind k) {
        if (k == NASTY) {
            return 0b111111110111100001;
        }
        if (k == WORM) {
            return 0b1111111110111100001;
        }
        if (k == TREE) {
            return 0b11011111110111100001;
        }
        if (k == BIG_RED) {
            // a word written into CollideFlags, a longword: the word is the high half, and
            // the low half keeps the last long anyone wrote there
            return (0b110111100001 << 16) | (lastFlags & 0xffff);
        }
        return 0b11111111110111100001;             // the marines, the flyers
    }

    /**
     * The height word at offset 4, less a lift in 16 bits, sign-extended to a
     * longword, shifted left seven and stored in {@code newy}: the top of the thing, which is what it moves and
     * collides with. It was the player's height here once, so every enemy
     * took its steps as if it stood where the player does.
     */
    private int topOf(Kind k, int base) {
        int lift = k == BIG_RED ? 200 : k.traits().flies ? 48 : k.standOff();
        return (short) (lv.data.s16(base + Obj.HEIGHT) - lift) << 7;
    }

    /** The distance handed to {@code FindCloseRoom}. */
    private static final int CLOSE_ROOM = 80;
    /** Which room a wide sprite is drawn in. */
    public CloseRoom closeRoom;

    private void routine(Kind k, int base, int frames, int px, int pz, int py,
                         int playerZone, boolean playerInTop,
                         int sinval, int cosval) {
        player = new AlienControl.Spot(playerZone, playerInTop, px, pz, py >> 7);
        playerY = py;
        lv.data.setS16(base + Obj.SPRITE_SIZE, k.spriteSize());
        Traits t = k.traits();
        if (t.scale >= 0) {
            lv.data.setS16(base + Obj.SCALE, t.scale);   // the scale word at offset 6
        }

        // worry is counted down but its top bit kept, so a thing stays awake a
        // little after it leaves view rather than freezing on the spot
        int w = lv.data.u8(base + Obj.WORRY);
        lv.data.setU8(base + Obj.WORRY, (w & 128) + Math.max(0, (w & 127) - 1));

        int zone = lv.data.s16(base + Obj.ZONE);
        if (zone < 0 || zone >= lv.zones.length) {
            lv.data.setS16(base + Obj.GRAPHIC_ROOM, zone);
            return;                                 // .notthisone
        }
        boolean inTop = lv.data.u8(base + Obj.IN_TOP) != 0;

        if (lv.data.u8(base + Obj.NUM_LIVES) == 0) {
            dying(k, base, frames, zone, inTop);
            return;
        }

        // .notdying: seeing the player and having waited long enough is an attack
        boolean sees = (lv.data.u8(base + Obj.FLAGS) & Obj.SEES_PLAYER1) != 0;
        int third = lv.data.s16(base + Obj.THIRD_TIMER);
        if (sees) {
            if (third <= 0) {
                if (t.holdsGround) {
                    standAndFire(k, base, frames, zone, inTop, px, pz);
                } else {
                    attack(k, base, frames, zone, inTop, px, pz, sinval, cosval);
                }
                return;
            }
            third = (short) (third - frames);
            // held at nought, so that a burst always starts from the top
            if (third < 0) {
                third = 0;
            }
            lv.data.setS16(base + Obj.THIRD_TIMER, third);
        } else {
            // .cantseeplayer: a fresh wait, twenty to eighty-three for most
            lv.data.setS16(base + Obj.THIRD_TIMER,
                           ((rand.next() >>> 4) & t.waitMask) + t.waitBase);
        }
        lv.data.setS16(base + Obj.FOURTH_TIMER, t.attackWait);

        prowl(k, base, frames, zone, inTop, px, pz);
    }

    /**
     * The dying frames.
     *
     * {@code ThirdTimer} counts down to nothing and indexes the animation, so it
     * runs backwards through the list, and the body settles lower than it stood.
     */
    private void dying(Kind k, int base, int frames, int zone, boolean inTop) {
        if (k.falls()) {
            dropDead(base, frames, floorOf(zone, inTop) - k.deadOff());
            return;
        }
        if (k.dying().length == 0) {
            // the tree and the big red thing never get here -- one is gone and
            // the other is a key by the time its lives read nought -- but
            // their files still count a frame up to nine and stop
            settle(base, zone, inTop, k.deadOff());
            lv.data.setS16(base + Obj.GRAPHIC_ROOM, lv.data.s16(base + Obj.ZONE));
            return;
        }
        int left = Math.max(0, lv.data.s16(base + Obj.THIRD_TIMER) - frames);
        lv.data.setS16(base + Obj.THIRD_TIMER, left);
        lv.data.setS16(base + Obj.FRAME,
                       k.dying()[Math.min(left, k.dying().length - 1)]);
        lv.data.setU8(base + Obj.NUM_LIVES, 0);
        settle(base, zone, inTop, k.deadOff());
        lv.data.setS16(base + Obj.GRAPHIC_ROOM, lv.data.s16(base + Obj.ZONE));
    }

    /** The frames a dead flyer falls through, and the one it lies in. */
    private static final int FALLING = 18, FALLEN = 19, SPLASHED = 20;
    /** {@code ThirdTimer} set to 20: ticks to a falling frame. */
    private static final int FALL_FRAME = 20;

    /**
     * A dead flyer: it drops to the floor and comes apart there.
     *
     * {@code FourthTimer} adds up how far it fell, and the further the more
     * pieces it makes.
     */
    private void dropDead(int base, int frames, int lying) {
        int height = lv.data.s16(base + Obj.HEIGHT);
        if (lying > height) {
            int by = frames * FALL_SPEED;
            lv.data.setS16(base + Obj.HEIGHT, (short) (height + by));
            lv.data.setS16(base + Obj.FOURTH_TIMER,
                           (short) (lv.data.s16(base + Obj.FOURTH_TIMER) + by));
            int third = lv.data.s16(base + Obj.THIRD_TIMER) - frames;
            if (third < 0) {
                third = FALL_FRAME;
                int frame = lv.data.s16(base + Obj.FRAME);
                if (frame < FALLEN) {
                    lv.data.setS16(base + Obj.FRAME, frame + 1);
                }
            }
            lv.data.setS16(base + Obj.THIRD_TIMER, third);
            return;
        }
        lv.data.setS16(base + Obj.HEIGHT, lying);
        if (lv.data.s16(base + Obj.FRAME) != SPLASHED) {
            if (bullets != null && sine != null) {
                bullets.explodeIntoBits(base,
                        (lv.data.s16(base + Obj.FOURTH_TIMER) >> 4) + 1, rand, sine);
            }
            lv.data.setS16(base + Obj.FRAME, SPLASHED);
        }
    }

    /** {@code CollideFlags} with its low nineteen bits all set. */
    private static final int ANYTHING = 0b1111111111111111111;

    /**
     * {@code CheckTeleport}: a thing standing on a teleporter goes through it,
     * unless something stands at the other end.
     *
     * @return whether it went, its zone and place already changed
     */
    private boolean teleport(Kind k, int base, int top) {
        ab3d.data.Zone from = lv.zone(lv.data.s16(base + Obj.ZONE));
        if (from.teleportZone < 0 || from.teleportZone >= lv.zones.length) {
            return false;
        }
        int drop = lv.zone(from.teleportZone).floorHeight - from.floorHeight;
        int pt = lv.data.s16(base + Obj.POINT);
        // from far off, so that nothing counts as being walked away from
        if (collision != null && collision.blocked(pt, k.type(),
                lv.data.u8(base + Obj.IN_TOP) != 0, top + drop, k.thingHeight(),
                from.teleportX + 16000, from.teleportZ, from.teleportX,
                from.teleportZ, ANYTHING)) {
            return false;
        }
        lv.objectPointX[pt] = from.teleportX;
        lv.objectPointZ[pt] = from.teleportZ;
        lv.data.setS16(base + Obj.ZONE, from.teleportZone);
        lv.data.setS16(base + Obj.HEIGHT,
                       (short) (lv.data.s16(base + Obj.HEIGHT) + (drop >> 7)));
        teleported++;
        return true;
    }

    /** Things that went through a teleporter, for checking. */
    public int teleported;

    /** The call to {@code MoveObject}, with what each file sets before it. */
    private void move(Kind k, int base, int zone, boolean inTop, int oldX, int oldZ,
                      int newX, int newZ, int top) {
        boolean flies = k.traits().flies;
        int step = flies ? 0 : k == BIG_RED ? 2 * STEP_UP : STEP_UP;
        mover.enterStorey(inTop);
        mover.move(zone, oldX, oldZ, newX, newZ, top, top, k.extLen(), k.thingHeight(),
                   step, flies ? ANY_DROP : step, WALL_FLAGS,
                   flies || k == BIG_RED ? 2 * AWAY_FROM_WALL : AWAY_FROM_WALL);
        int pt = lv.data.s16(base + Obj.POINT);
        lv.objectPointX[pt] = mover.x;
        lv.objectPointZ[pt] = mover.z;
        lv.data.setS16(base + Obj.ZONE, mover.zone);
        lv.data.setU8(base + Obj.IN_TOP, mover.stoodInTop ? 0xff : 0);
    }

    /** Takes its light from the room, and its height from the floor or its wings. */
    private void stand(Kind k, int base) {
        int zone = lv.data.s16(base + Obj.ZONE);
        boolean inTop = lv.data.u8(base + Obj.IN_TOP) != 0;
        if (lights != null) {
            lv.data.setS16(base + Obj.BRIGHT, lights.of(zone, inTop));
        }
        if (k.traits().flies) {
            hover(base, zone, inTop);
        } else {
            settle(base, zone, inTop, k.standOff());
        }
    }

    /** {@code 48*256}: how near a flyer's middle comes to the floor or the roof. */
    private static final int WINGS = 48 * 256;

    /** {@code objyvel}: up or down a little, and back at the floor and the roof. */
    private void hover(int base, int zone, boolean inTop) {
        if (zone < 0 || zone >= lv.zones.length) {
            return;
        }
        ab3d.data.Zone room = lv.zone(zone);
        int floor = inTop ? room.upperFloorHeight : room.floorHeight;
        int roof = inTop ? room.upperRoofHeight : room.roofHeight;
        int climb = lv.data.s16(base + Obj.OBJ_YVEL);
        int top = ((short) (lv.data.s16(base + Obj.HEIGHT) + climb) << 7) - WINGS;
        if (top + 2 * WINGS >= floor) {
            top = floor - 2 * WINGS;
            climb = -climb;
        }
        if (top <= roof) {
            top = roof;
            climb = -climb;
        }
        lv.data.setS16(base + Obj.OBJ_YVEL, climb);
        lv.data.setS16(base + Obj.HEIGHT, (short) ((top + WINGS) >> 7));
    }

    /** Looks for the player, and remembers whether it found them. */
    private boolean look(int base) {
        boolean sees = alien.canItBeSeen(alien.spotOf(base), player);
        lv.data.setU8(base + Obj.FLAGS, sees ? Obj.SEES_PLAYER1 : 0);
        return sees;
    }

    /** {@code .waitandsee} onward: walk, take what has been done, and look. */
    private void prowl(Kind k, int base, int frames, int zone, boolean inTop,
                       int px, int pz) {
        int pt = lv.data.s16(base + Obj.POINT);
        if (pt < 0 || pt >= lv.objectPointX.length) {
            return;
        }
        int oldX = lv.objectPointX[pt];
        int oldZ = lv.objectPointZ[pt];
        int facing = lv.data.s16(base + Obj.FACING) & 8190;

        drawAs(k, base, alien.viewpointToDraw(oldX, oldZ, facing, px, pz));
        if (k.turns()) {
            facing = (facing + lv.data.s16(base + Obj.TURN_SPEED)) & 8190;
            lv.data.setS16(base + Obj.FACING, facing);
        }

        // a signed 16-by-16 multiply by TempFrames: a step is its top speed times the frames elapsed
        int speed = Fixed.mul(lv.data.s16(base + Obj.MAX_SPEED), frames);
        AlienControl.Position step = alien.goInDirection(oldX, oldZ, facing, speed);

        int top = topOf(k, base);
        int nx = step.x(), nz = step.z();
        // CollideFlags set, then Collision; hitwall clear goes to .canmove:
        // bumping into something is the same as a wall -- stay, and choose a
        // new direction
        if (teleport(k, base, top)) {
            zone = lv.data.s16(base + Obj.ZONE);
        } else if (collision != null && collision.blocked(pt, k.type(), inTop, top,
                k.thingHeight(), oldX, oldZ, nx, nz, remember(prowlMask(k)))) {
            if (!k.turns()) {
                // commented out in flyingscalyball.s and eyeball.s: a flyer
                // keeps its turn until its timer runs out
                lv.data.setS16(base + Obj.OBJ_TIMER, -1);
            }
            bumped++;
        } else {
            move(k, base, zone, inTop, oldX, oldZ, nx, nz, top);
            zone = mover.zone;
            if (mover.hitWall && !k.turns()) {
                lv.data.setS16(base + Obj.OBJ_TIMER, -1);
            }
        }
        prowled++;
        stand(k, base);

        if (takeDamage(k, base, zone, false)) {
            return;                                 // .noexplode, then return
        }

        // .keepsamedir: the walk timer, and a new direction when it runs out
        int timer = (short) (lv.data.s16(base + Obj.OBJ_TIMER) - frames);
        if (timer < 0) {
            if (k.turns()) {
                // a turn to keep making, and a climb or a dive to keep to
                lv.data.setS16(base + Obj.TURN_SPEED,
                               (((rand.next() >>> 4) & 255) - 128) * 2);
                lv.data.setS16(base + Obj.OBJ_YVEL, ((rand.next() >>> 4) & 7) - 3
                        - ((rand.next() >>> 5) & 1));
            } else {
                lv.data.setS16(base + Obj.FACING, rand.next() & 8190);
            }
            lv.data.setS16(base + Obj.OBJ_TIMER, k.traits().walkTime);
        } else {
            lv.data.setS16(base + Obj.OBJ_TIMER, timer);
        }

        hiss(base, frames, k.traits().flies ? Sound.HISS : 0, 100);
        if (look(base)) {
            sawPlayer++;
        }
        lv.data.setS16(base + Obj.GRAPHIC_ROOM, zone);
    }

    /**
     * The attack: close on the player, then bite or shoot.
     *
     * The alien circles -- {@code RunAround} pushes the point it heads for
     * sideways, so it arrives at an angle and on the side the player is not
     * facing -- and stops at a hundred and sixty units to bite. The marine walks
     * straight in, stops at eighty, and shoots from wherever it is: a roll
     * against the squared distance, four damage on a hit, and then a cooldown of
     * between fifty and three hundred and five frames before it may attack
     * again.
     */
    private void attack(Kind k, int base, int frames, int zone, boolean inTop,
                        int px, int pz, int sinval, int cosval) {
        int pt = lv.data.s16(base + Obj.POINT);
        if (pt < 0 || pt >= lv.objectPointX.length) {
            return;
        }
        int oldX = lv.objectPointX[pt];
        int oldZ = lv.objectPointZ[pt];
        charged++;

        int side = alien.viewpointToDraw(
                oldX, oldZ, lv.data.s16(base + Obj.FACING) & 8190, px, pz);
        if (k.traits().staticAttack) {
            lv.data.setS32(base + Obj.SLOT, (k.slot() << 16) | side << 2);
        } else {
            drawAs(k, base, side);
        }

        int aimX = px, aimZ = pz;
        if (k.circles()) {
            AlienControl.Position aim = alien.runAround(oldX, oldZ, px, pz, oldX, oldZ, px, pz,
                                       sinval, cosval);
            aimX = aim.x();
            aimZ = aim.z();
        }
        int speed = Fixed.mul(lv.data.s16(base + Obj.MAX_SPEED), frames);
        AlienControl.Approach a = alien.headTowardsAng(oldX, oldZ, aimX, aimZ,
                                                       speed, k.range());
        int top = topOf(k, base);
        boolean there = a.gotThere();
        boolean stay = false;
        if (k == NASTY && teleport(k, base, top)) {
            stay = true;
            there = false;
            zone = lv.data.s16(base + Obj.ZONE);
        } else if (collision != null && k == NASTY) {
            // CollideFlags with player one alone: the player first, and touching
            // them is arriving -- GotThere set, and it bites from where it stands
            if (collision.blocked(pt, k.type(), inTop, top, k.thingHeight(),
                                  oldX, oldZ, a.x(), a.z(), PLAYER1_ONLY)) {
                stay = true;
                there = true;
                bumped++;
            } else if (collision.blocked(pt, k.type(), inTop, top,
                    k.thingHeight(), oldX, oldZ, a.x(), a.z(), NASTY_ATTACK)) {
                stay = true;
                bumped++;
            }
        }
        if (!stay) {
            move(k, base, zone, inTop, oldX, oldZ, a.x(), a.z(), top);
            zone = mover.zone;
            lv.data.setS16(base + Obj.FACING, a.facing());   // AngRet into Facing
        }
        stand(k, base);

        int wait = lv.data.s16(base + Obj.FOURTH_TIMER);
        if (k.bite() != 0 && there) {
            // .OKtomunch: within range, and the bite timer run out
            if (wait <= 0) {
                lv.data.setS16(base + Obj.FOURTH_TIMER, k.biteGap());
                playerDamage += k.bite();
                bites++;
            } else {
                lv.data.setS16(base + Obj.FOURTH_TIMER, (short) (wait - frames));
            }
        } else if (k.shoot() != 0) {
            wait = (short) (wait - frames);
            lv.data.setS16(base + Obj.FOURTH_TIMER, wait);
            if (wait <= 0) {
                lv.data.setS16(base + Obj.THIRD_TIMER, GIVE_UP);
            }
        }

        if (takeDamage(k, base, zone, true)) {
            return;
        }

        if (k.shoot() != 0 && lv.data.s16(base + Obj.FOURTH_TIMER) <= SHOOT_AT) {
            lv.data.setS16(base + Obj.THIRD_TIMER,
                           (rand.next() & k.traits().coolMask) + k.traits().coolBase);
            shootAt(k, base, a.dist());
        }
        if (k == NASTY) {
            hiss(base, frames, 0, 800);
        } else {
            hiss(base, frames, Sound.HISS, 100);
        }
        look(base);
        lv.data.setS16(base + Obj.GRAPHIC_ROOM, zone);
    }

    /** {@code FourthTimer} at 20 or more, compared signed, goes to {@code .cantshoot}; and what it is reset to. */
    private static final int FIRE_BELOW = 20, FIRE_GAP = 30;
    /** {@code ThirdTimer} set to 50 when the attack timer runs right out. */
    private static final int GIVE_UP = 50;

    /**
     * {@code HalfWormAttack} and its two copies: turn, stand, fire.
     *
     * The thing turns to face the player but stays where it is. Every thirty
     * frames it fires -- or, for the tree, sows an eyeball -- and each shot of
     * a burst counts {@code ThirdTimer} one further below nought, which keeps
     * the routine choosing this branch. When the count passes the burst's
     * length the timer is set to a long positive wait and the thing goes back
     * to prowling until it runs out.
     *
     * The original does call {@code MoveObject} here, towards the player as
     * the marine would, and then writes the old position back -- but takes the
     * zone from where the move ended. That would leave the thing standing in
     * one room while listed in the next, so this keeps both the position and
     * the zone it had.
     */
    private void standAndFire(Kind k, int base, int frames, int zone,
                              boolean inTop, int px, int pz) {
        Traits t = k.traits();
        // the frames come off FourthTimer in 16 bits; above nought goes to
        // .oktoshoot, otherwise ThirdTimer is set to 50 first
        int wait = (short) (lv.data.s16(base + Obj.FOURTH_TIMER) - frames);
        lv.data.setS16(base + Obj.FOURTH_TIMER, wait);
        if (wait <= 0) {
            lv.data.setS16(base + Obj.THIRD_TIMER, GIVE_UP);
        }
        int pt = lv.data.s16(base + Obj.POINT);
        if (pt < 0 || pt >= lv.objectPointX.length) {
            return;
        }
        int x = lv.objectPointX[pt];
        int z = lv.objectPointZ[pt];
        charged++;

        // ViewpointToDraw's side times four, as a longword; non-zero goes to
        // .notflfl, nought becomes frame sixteen:
        // square on, it shows the frame it fires from instead of its front
        int side = alien.viewpointToDraw(x, z,
                lv.data.s16(base + Obj.FACING) & 8190, px, pz);
        int frame = side << 2;
        if (t.walkBase >= 0) {
            frame = t.walkBase;
        } else if (frame == 0 && t.frontFrame >= 0) {
            frame = t.frontFrame;
        } else if (t.walksInAttack) {
            frame += walkFrame();
        }
        lv.data.setS32(base + Obj.SLOT, (k.slot() << 16) | frame);

        int speed = Fixed.mul(lv.data.s16(base + Obj.MAX_SPEED), frames);
        AlienControl.Approach a = alien.headTowardsAng(x, z, px, pz, speed,
                                                       k.range());
        lv.data.setS16(base + Obj.FACING, a.facing());  // AngRet into Facing
        stand(k, base);

        if (takeDamage(k, base, zone, true)) {
            return;
        }

        if (lv.data.s16(base + Obj.FOURTH_TIMER) < FIRE_BELOW) {
            if (t.burst > 0 || t.spawnsEye) {
                lv.data.setS16(base + Obj.FOURTH_TIMER, FIRE_GAP);
            }
            int third;
            if (t.burst == 0) {
                third = (rand.next() & t.coolMask) + t.coolBase;
            } else {
                // one less, in 16 bits; -3 or above, compared signed, goes to .noreset
                third = lv.data.s16(base + Obj.THIRD_TIMER) - 1;
                if (third < -(t.burst - 1)) {
                    third = ((rand.next() >>> t.coolShift) & t.coolMask)
                            + t.coolBase;
                }
            }
            lv.data.setS16(base + Obj.THIRD_TIMER, third);
            if (t.fireFrame >= 0) {
                lv.data.setS16(base + Obj.FRAME, t.fireFrame);
            }
            if (t.spawnsEye) {
                spawnEye(base);
            } else {
                shootAt(k, base, a.dist());
            }
        }

        // .cantshoot: a hiss now and then, three hundred frames or more apart
        hiss(base, frames, Sound.HISS, 100);
        look(base);
        lv.data.setS16(base + Obj.GRAPHIC_ROOM, zone);
    }

    /**
     * The frames come off {@code SecTimer} in 16 bits, and nought or above,
     * compared signed, goes to {@code .nohiss}: the noise a thing makes
     * to itself, then a wait of three hundred to five hundred and fifty-five.
     *
     * @param sample which, or nought for one of the two howls
     */
    private void hiss(int base, int frames, int sample, int volume) {
        int sec = (short) (lv.data.s16(base + Obj.SEC_TIMER) - frames);
        if (sec >= 0) {
            lv.data.setS16(base + Obj.SEC_TIMER, sec);
            return;
        }
        if (sample == 0) {
            sample = Sound.HOWL1 + ((rand.next() >>> 6) & 1);
        }
        sound.play(sample, 0, 0, volume, lv.data.u8(base + 1), false);
        lv.data.setS16(base + Obj.SEC_TIMER, ((rand.next() >>> 6) & 255) + 300);
    }

    /**
     * The tree's {@code .findonefree} in {@code OtherNastyData}.
     *
     * The third pool of twenty records, straight after the enemy shots --
     * jg.s finds it {@code 64*20} bytes on from the start of those and the level header does not
     * name it. The record is made an eyeball where the tree stands, facing the
     * way it faces, with ten lives, a top speed of five and all three timers at
     * a hundred. Its storey byte is not written, so it keeps whatever the
     * record last held; and with no free record there is simply no eyeball.
     */
    public static final int EYE_POOL = 20;

    private void spawnEye(int tree) {
        int pool = lv.ptrEnemyShots + Obj.SIZE * Bullets.POOL;
        for (int i = 0; i < EYE_POOL; i++) {
            int at = pool + i * Obj.SIZE;
            if (!lv.data.inRange(at, Obj.SIZE)) {
                return;
            }
            if (lv.data.s16(at + Obj.ZONE) >= 0) {
                continue;
            }
            lv.data.setS16(at + Obj.FOURTH_TIMER, 100);
            lv.data.setS16(at + Obj.THIRD_TIMER, 100);
            lv.data.setS16(at + Obj.OBJ_TIMER, 100);
            lv.data.setS16(at + Obj.MAX_SPEED, 5);
            lv.data.setU8(at + Obj.TYPE, EYE.type());
            lv.data.setS16(at + Obj.HEIGHT, lv.data.s16(tree + Obj.HEIGHT));
            lv.data.setU8(at + Obj.NUM_LIVES, 10);
            lv.data.setU8(at + Obj.DAMAGE_TAKEN, 0);
            lv.data.setS16(at + Obj.FACING, lv.data.s16(tree + Obj.FACING));
            int from = lv.data.s16(tree + Obj.POINT);
            int to = lv.data.s16(at + Obj.POINT);
            if (from >= 0 && from < lv.objectPointX.length
                    && to >= 0 && to < lv.objectPointX.length) {
                lv.objectPointX[to] = lv.objectPointX[from];
                lv.objectPointZ[to] = lv.objectPointZ[from];
            }
            lv.data.setS16(at + Obj.ZONE, lv.data.s16(tree + Obj.ZONE));
            lv.data.setU8(at + Obj.WORRY, 0xff);       // worry byte set to 255
            eyesSown++;
            return;
        }
    }

    /** Eyeballs a tree has started, for checking. */
    public int eyesSown;

    /**
     * One shot, or one blast of pellets.
     *
     * A shot that flies goes into the pool and is aimed ahead of the player. The
     * rest are rolled for like the player's own -- a random number against the
     * squared distance, so the further away it stands the more often it misses --
     * and one that misses bursts on the wall behind the player.
     */
    /** {@code ObjRotated}: each object as the last view saw it. */
    public short[] objRotX, objRotZ;

    private void shootAt(Kind k, int base, int dist) {
        Traits t = k.traits();
        lv.data.setS16(base + Obj.BRIGHT, t.fireLight);
        shots++;
        // FireAtPlayer1 makes its noise only once it has found a free record
        if (!k.projectile() || bullets == null || bullets.enemyShotFree()) {
            sound.play(t.fireSound, 0, 0, k.projectile() ? 100 : 200,
                       lv.data.u8(base + 1), false);
        }
        if (k.projectile()) {
            if (bullets == null || guns == null) {
                unported++;
                return;
            }
            AlienControl.Spot from = alien.spotOf(base);
            bullets.fireEnemy(guns, k.shotType(), k.shoot(), k.shotSpeed(),
                              k.shotShift(), t.shotOffMult, from.x(), from.z(),
                              (from.height() << 7) + t.shotYOff, from.zone(),
                              from.inTop(), player.x(), player.z(),
                              bullets.playerAimHeight());
            return;
        }
        // ObjRotated, not the plain distance: across in whole units, along in
        // half units (one is multiplied by four where the other is doubled), so standing in front of
        // the marine counts four times over and it misses far more often
        int pt = lv.data.s16(base + Obj.POINT);
        long needed = ((long) dist * dist) >> 6;
        if (objRotX != null && pt >= 0 && pt < objRotX.length) {
            int rx = objRotX[pt], rz = objRotZ[pt];
            needed = (rx * rx + rz * rz) >> 6;      // signed multiplies, a longword sum, shifted right six
        }
        for (int i = 0; i < t.pellets; i++) {
            if ((rand.next() & 0x7fff) << 2 > needed) {
                playerDamage += k.shoot();
            } else if (bullets != null) {
                bullets.missPlayer(base, player.x(), player.z(), playerY);
            }
        }
    }

    /**
     * The side times four, plus {@code alframe}, as longwords, written as the
     * longword at offset 8.
     *
     * One longword holds the graphic slot in its high word and the frame in its
     * low one, so the side times four, plus the shared walk step, plus the slot,
     * is a single write.
     */
    private void drawAs(Kind k, int base, int side) {
        int base4 = k.traits().walkBase;
        // alframe plus slot fifteen in the high word and eighteen in the low:
        // the eyeball has no sides, only
        // the walk cycle added to frame eighteen
        int frame = base4 >= 0 ? base4 + walkFrame() : (side << 2) + walkFrame();
        lv.data.setS32(base + Obj.SLOT, (k.slot() << 16) | frame);
    }

    /**
     * {@code damagetaken}, which the shot adds to and this takes off the lives.
     *
     * @return true when it has just died, which ends the frame for it
     */
    private boolean takeDamage(Kind k, int base, int zone, boolean attacking) {
        int raw = lv.data.u8(base + Obj.DAMAGE_TAKEN);
        if (raw == 0) {
            return false;
        }
        Traits t = k.traits();
        int hurt = raw;
        if (t.armour > 0) {
            // the damage byte shifted right as a signed byte, so a hit of a hundred and
            // twenty-eight or more would come out negative -- no gun does that
            hurt = ((byte) raw) >> t.armour;
            if (hurt == 0) {
                if (!t.armourFloor) {
                    // nought goes to .noscream, and damagetaken is not cleared: hits too
                    // small to count add up until together they do
                    return false;
                }
                hurt = 1;                           // one at the least
            }
        }
        int lives = (byte) (lv.data.u8(base + Obj.NUM_LIVES) - hurt);
        if (lives > 0) {
            // damagetaken is cleared on this path alone. What is dying keeps
            // the byte, and nothing reads it again -- the dying frames never ask.
            lv.data.setU8(base + Obj.DAMAGE_TAKEN, 0);
            lv.data.setU8(base + Obj.NUM_LIVES, lives);
            sound.play(t.scream, 0, 0, 200, 1, false);
            return false;
        }

        lv.data.setU8(base + Obj.NUM_LIVES, 0);
        killed++;
        // damage of one or less, a signed byte compare, goes to .noexplode: a scratch that happens to be fatal
        // leaves a body, anything harder than that comes apart. The tree, the
        // eyeball and the big red thing have the test commented out and always
        // come apart.
        // A flyer comes apart in the air only if hit hard enough; else it falls.
        boolean explode = k.falls() ? hurt > t.goneAt
                                    : t.death != Death.BODY || hurt > 1;
        // Samplenum 14 and Noisevol 400 when it comes apart --
        // three hundred for the worm -- and its own scream when it merely dies
        int boom = k == WORM ? 300 : 400;
        sound.play(explode ? Sound.SPLAT_POP : t.scream,
                   0, 0, explode ? boom : 200, 1, false);
        if (explode && bullets != null && sine != null) {
            int pt = lv.data.s16(base + Obj.POINT);
            if (pt >= 0 && pt < lv.objectPointX.length) {
                // the damage shifted right two as a signed word, and one when that
                // is not above nought (.ko otherwise): a quarter of the damage in
                // pieces, and never fewer than one -- or the fixed count the
                // later files write instead, seven
                int pieces = t.pieces >= 0 ? t.pieces : Math.max(1, hurt >> 2);
                // tree.s and bigredthing.s write nine on the attack path and
                // seven when prowling
                if (attacking && (k == TREE || k == BIG_RED)) {
                    pieces = 9;
                }
                bullets.explodeIntoBits(base, k.falls() ? 9 : pieces, rand, sine);
            }
        }
        switch (t.death) {
            case KEY -> {
                becomeKey(base);
                return true;
            }
            case VANISH -> {
                lv.data.setS16(base + Obj.ZONE, -1);    // zone word at offset 12
                lv.data.setS16(base + Obj.GRAPHIC_ROOM, -1);
                return true;
            }
            default -> { }
        }
        // a damage byte of 40 or more, compared signed, does not go to
        // .noexplode: enough force and there is no body left to lie there.
        // Setting the zone word at offset 12 to -1 puts the record out of every zone,
        // which is how this game removes a thing. The worm's file compares
        // against eighty after its armour has quartered the hit, which nothing
        // reaches: a worm always leaves its body.
        if (k.falls() ? explode : hurt >= t.goneAt) {
            lv.data.setS16(base + Obj.ZONE, -1);
            lv.data.setS16(base + Obj.GRAPHIC_ROOM, -1);
            return true;
        }
        if (k.falls()) {
            lv.data.setS16(base + Obj.FRAME, FALLING);
            if (!attacking) {
                // only the prowling path sets the two timers; killed while
                // attacking, the flyer falls with what they held
                lv.data.setS16(base + Obj.THIRD_TIMER, 30);
                lv.data.setS16(base + Obj.FOURTH_TIMER, 0);
            }
            return true;
        }
        // the red alien's attack path skips the scream (a signed less-than branch to .notgone); its
        // prowl path plays it after the splat
        if (explode && (k != NASTY || !attacking)) {
            sound.play(t.scream, 0, 0, 200, 1, false);
        }
        // .noexplode: twenty-five ticks of dying to play out
        lv.data.setS16(base + Obj.THIRD_TIMER, 25);
        lv.data.setS16(base + Obj.GRAPHIC_ROOM, zone);
        return true;
    }

    /**
     * The type byte at offset 16 set to 4, and the four writes after it: the record that
     * was an enemy is now a key.
     *
     * Type four, granting eight -- condition bit three -- drawn as frame three
     * of slot five, which is the keys sheet, with a scale word of 32 in each
     * byte in the world and a size word of 16 in each byte on the sheet. Nothing else
     * changes, so the key lies where the thing fell and {@code ItsAKey} drops it
     * to the floor of that zone on its first frame.
     */
    public static final int KEY_GRANT = 0b1000;

    private void becomeKey(int base) {
        becomeKey(lv, base);
        becameKeys++;
    }

    /** The same five writes, which robot.s makes too. */
    static void becomeKey(Level lv, int base) {
        lv.data.setU8(base + Obj.TYPE, ObjectHandler.TYPE_KEY);
        lv.data.setU8(base + Obj.FLAGS, KEY_GRANT);
        lv.data.setS32(base + Obj.SLOT, 0x50003);
        lv.data.setS16(base + Obj.SCALE, 0x2020);
        lv.data.setS16(base + Obj.SPRITE_SIZE, 0x1010);
    }

    /** Things that turned into a key, for checking. */
    public int becameKeys;

    /** The floor shifted right seven as a signed longword, less an offset in 16 bits, written as the height word at offset 4. */
    private void settle(int base, int zone, boolean inTop, int off) {
        if (zone < 0 || zone >= lv.zones.length) {
            return;
        }
        lv.data.setS16(base + Obj.HEIGHT, (short) (floorOf(zone, inTop) - off));
    }

    /** The longword {@code ToZoneFloor} shifted right seven, signed, or the upper storey's. */
    private int floorOf(int zone, boolean inTop) {
        if (zone < 0 || zone >= lv.zones.length) {
            return 0;
        }
        return (inTop ? lv.zone(zone).upperFloorHeight
                      : lv.zone(zone).floorHeight) >> 7;
    }

    /**
     * {@code GetRand}: {@code Rand1} plus twenty-nine, exclusive-or
     * 24375, negated, rotated left five -- one sixteen-bit number,
     * shared by everything in the game that asks for one. In a single-player
     * game nothing reseeds it from the beam (only the two-player link does), so
     * it starts at 234 every time and runs the same sequence, with a period of
     * 11387. The engine hands one of these to everyone, as there is one
     * {@code Rand1}.
     */
    public static final class Rand {
        /** {@code Rand1}, a word the source starts at 234. */
        private int rand1 = 234;

        /** Puts {@code Rand1} where another run of the game has it, for checking. */
        public void seed(int value) {
            rand1 = value & 0xffff;
        }

        /** {@code Rand1} as it stands. */
        public int value() {
            return rand1;
        }

        public int next() {
            int r = (rand1 + 29) & 0xffff;         // plus 29, in 16 bits
            r ^= 0x5f37;                           // exclusive-or 24375
            r = -r & 0xffff;                      // negated, in 16 bits
            r = ((r << 5) | (r >>> 11)) & 0xffff;   // rotated left five, within 16 bits
            rand1 = r;
            return r;
        }
    }
}
