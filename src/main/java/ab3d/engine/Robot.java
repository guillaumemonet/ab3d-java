package ab3d.engine;

import ab3d.data.GunData;
import ab3d.data.Level;
import ab3d.data.SineTable;

/**
 * {@code ItsARobot}, from source/robot.s: one of them, in the eighth level.
 *
 * It shares nothing with the other enemy files but their outline. It is a
 * model, not a sprite -- 255 in its scale byte -- so it has no sides to
 * pick between, only a facing the model turns by and a frame of its walk.
 * And it does not walk in whatever direction it faces: it has a heading it
 * wants, and steers towards it.
 *
 * <ul>
 * <li>The steering is a cross product. The sine of the angle between where it
 *     faces and where it wants to go decides which way it turns, by a hundred
 *     and twenty a frame while it prowls and two hundred and forty while it
 *     attacks; inside about five degrees it does not turn at all.</li>
 * <li>The dot product decides whether it walks. Further round than sixty
 *     degrees it stands and turns on the spot, twice as fast -- and if the
 *     cross product said not to turn, which only happens when the heading is
 *     straight behind it, it turns anyway.</li>
 * <li>While attacking it walks straight at the player whatever it faces,
 *     stopping three hundred short, but fires only when facing them: two
 *     grenades fifty frames apart, then a wait of a hundred and fifty or
 *     more.</li>
 * <li>Its armour takes four bits off every hit, so anything under sixteen
 *     does nothing at once -- but the byte is not cleared when that happens,
 *     so small hits add up until together they get through, as they do for
 *     the tree. Killed, it blows up -- {@code ComputeBlast} at a hundred and
 *     twenty while prowling and four hundred while attacking -- and leaves a
 *     key, the same as the big red thing.</li>
 * </ul>
 *
 * The routine takes two thousand and forty-eight off its facing when it
 * starts and puts it back at the end: the model is built a quarter turn round
 * from the way the steering counts.
 */
public final class Robot {

    /** The type byte that sends the dispatch to {@code JUMPROBOT}. */
    public static final int TYPE = 6;
    /** The {@code maxspd} word: written every frame, whatever the level says. */
    private static final int TOP_SPEED = 10;
    /** Where the shared walk counter wraps back to nought: shown at half rate. */
    private static final int ANIM_LENGTH = 43;
    /** The {@code extlen} it moves with, and the rest of what it moves with. */
    private static final int EXT_LEN = 160, THING_HEIGHT = 160 * 128;
    private static final int STEP = 20 * 256, AWAY_FROM_WALL = 2;
    /** Taken off the floor height as a word: how far above its floor it stands. */
    private static final int STAND_OFF = 120;
    /** Forty times 128 off its height: where its feet are for the step tests. */
    private static final int FEET = 40 * 128;
    /** The {@code Range} handed to {@code HeadTowardsAng}. */
    private static final int RANGE = 300;
    /** A hundred and twenty prowling and two hundred and forty attacking: the turn a frame. */
    private static final int PROWL_TURN = 120, ATTACK_TURN = 240;
    /** Two to the twenty-ninth, against the long dot product: a half, sixty degrees. */
    private static final int WALK_DOT = 0x20000000;
    /** The damage byte is shifted right four, keeping its sign. */
    private static final int ARMOUR = 4;
    /** The radius handed to {@code ComputeBlast}: 120 prowling, 400 attacking. */
    private static final int PROWL_BLAST = 120, ATTACK_BLAST = 400;
    /** The {@code SHOTTYPE} it fires: the grenade. */
    private static final int SHOT_TYPE = 4, SHOT_POWER = 10, SHOT_SPEED = 16,
                              SHOT_SHIFT = 3;

    private final Level lv;
    private final AlienControl alien;
    private final MoveObject mover;
    private final SineTable sine;
    private final Enemy.Rand rand;
    public Bullets bullets;
    /** The rooms' light; the robot is drawn five brighter than its room. */
    public Lights lights;
    public GunData guns;
    public Sound sound = Sound.SILENT;

    /** The distance handed to {@code FindCloseRoom}. */
    private static final int CLOSE_ROOM = 100;
    /** Which room the model is drawn in. */
    public CloseRoom closeRoom;

    /** {@code ROBFRAME}: one counter for every robot, which is to say for one. */
    private int robFrame;

    /** Counters for checking. */
    public int prowled, attacked, shots, blasts, turnsOnSpot;

    public Robot(Level level, AlienControl alien, MoveObject mover,
                 SineTable sine, Enemy.Rand rand) {
        this.lv = level;
        this.alien = alien;
        this.mover = mover;
        this.sine = sine;
        this.rand = rand;
    }

    /** One frame of the robot. */
    public void update(int base, int frames, int px, int pz, int py,
                       int playerZone, boolean playerInTop) {
        // 2048 off as a word, then masked to an even value under 8192:
        // into the steering's own frame
        int facing = (short) (lv.data.s16(base + Obj.FACING) - 2048) & 8190;
        lv.data.setS16(base + Obj.FACING, facing);
        // worry less one, as a byte that wraps: plain, unlike the others' kept top bit
        lv.data.setU8(base + Obj.WORRY, (lv.data.u8(base + Obj.WORRY) - 1) & 0xff);

        int zone = lv.data.s16(base + Obj.ZONE);
        if (zone < 0 || zone >= lv.zones.length) {
            return;                                    // .notthisone
        }
        // FindCloseRoom at a hundred, exitfirst cleared: the robot asks
        // once, at the top, and nothing after writes GraphicRoom again
        lv.data.setS16(base + Obj.GRAPHIC_ROOM, closeRoom == null ? zone
                : closeRoom.find(base, CLOSE_ROOM, EXT_LEN, px, pz));
        if (lv.data.u8(base + Obj.NUM_LIVES) == 0) {
            // .onfloordead: the type byte set to 255 -- out of the dispatch for good.
            // Nothing reaches it: the robot is a key before its lives read nought.
            lv.data.setU8(base + Obj.TYPE, 0xff);
            return;
        }

        lv.data.setS16(base + Obj.MAX_SPEED, TOP_SPEED);
        robFrame += frames;
        if (robFrame >= ANIM_LENGTH) {
            robFrame = 0;
        }
        lv.data.setS16(base + Obj.FRAME, robFrame >> 1);   // halved

        boolean sees = (lv.data.u8(base + Obj.FLAGS) & Obj.SEES_PLAYER1) != 0;
        if (sees) {
            int third = lv.data.s16(base + Obj.THIRD_TIMER);
            if (third <= 0) {
                attack(base, frames, zone, px, pz, py, playerZone, playerInTop);
                return;
            }
            third = (short) (third - frames);
            lv.data.setS16(base + Obj.THIRD_TIMER, Math.max(0, third));
        } else {
            lv.data.setS16(base + Obj.THIRD_TIMER, ((rand.next() >>> 4) & 63) + 20);
        }
        lv.data.setS16(base + Obj.FOURTH_TIMER, 30);

        // .waitandsee: a new heading when the timer runs out -- or, if the
        // player is in sight by then, the attack after all
        int timer = (short) (lv.data.s16(base + Obj.OBJ_TIMER) - frames);
        lv.data.setS16(base + Obj.OBJ_TIMER, timer);
        if (timer <= 0) {
            if (sees) {
                attack(base, frames, zone, px, pz, py, playerZone, playerInTop);
                return;
            }
            lv.data.setS16(base + Obj.CURR_CPT, rand.next() & 8190);
            lv.data.setS16(base + Obj.OBJ_TIMER, (rand.next() & 63) + 100);
        }
        prowled++;

        int want = lv.data.s16(base + Obj.CURR_CPT) & 8190;
        facing = steer(base, facing, sine.sinByte(want), sine.cosByte(want),
                       PROWL_TURN);

        int pt = lv.data.s16(base + Obj.POINT);
        if (pt < 0 || pt >= lv.objectPointX.length) {
            return;
        }
        int oldX = lv.objectPointX[pt], oldZ = lv.objectPointZ[pt];
        int speed = Fixed.mul(lv.data.s16(base + Obj.MAX_SPEED), frames);
        AlienControl.Position step = alien.goInDirection(oldX, oldZ, facing, speed);
        zone = moveTo(base, zone, oldX, oldZ, step.x(),
                      step.z());
        if (mover.hitWall) {
            lv.data.setS16(base + Obj.OBJ_TIMER, -1);
        }

        if (hurt(base, zone, PROWL_BLAST) == KEY) {
            return;
        }

        // the sight byte set to one when it sees, and nothing when it does not: the
        // prowl never clears the flag, only the attack does
        if (alien.canItBeSeen(alien.spotOf(base), new AlienControl.Spot(
                playerZone, playerInTop, px, pz, py >> 7))) {
            lv.data.setU8(base + Obj.FLAGS, Obj.SEES_PLAYER1);
        }
        lv.data.setS16(base + Obj.FACING, (facing + 2048) & 8190);
    }

    /** {@code MUSTPLR1}. */
    private void attack(int base, int frames, int zone, int px, int pz, int py,
                        int playerZone, boolean playerInTop) {
        attacked++;
        int facing = lv.data.s16(base + Obj.FACING);
        lv.data.setS16(base + Obj.FOURTH_TIMER,
                       (short) (lv.data.s16(base + Obj.FOURTH_TIMER) - frames));
        int pt = lv.data.s16(base + Obj.POINT);
        if (pt < 0 || pt >= lv.objectPointX.length) {
            return;
        }
        int oldX = lv.objectPointX[pt], oldZ = lv.objectPointZ[pt];
        int speed = Fixed.mul(lv.data.s16(base + Obj.MAX_SPEED), frames);
        AlienControl.Approach a = alien.headTowardsAng(oldX, oldZ, px, pz, speed,
                                                       RANGE);
        // SinRet and CosRet, which HeadTowardsAng leaves behind: the line to the
        // player as a unit vector of the sine table's own size
        int xdiff = (short) (px - oldX), zdiff = (short) (pz - oldZ);
        int d = a.dist() + 1;
        int sinRet = (int) (((long) xdiff << 16) / 2 / d);
        int cosRet = (int) (((long) zdiff << 16) / 2 / d);

        zone = moveTo(base, zone, oldX, oldZ, a.x(), a.z());
        facing = steer(base, facing, sinRet, cosRet, ATTACK_TURN);
        // canshootgun only on a dot product strictly above the threshold,
        // signed: only facing the player, within sixty degrees
        boolean canShoot = lastDot > WALK_DOT;

        int got = hurt(base, zone, ATTACK_BLAST);
        if (got == KEY) {
            return;
        }
        if (got == NONE && canShoot
                && lv.data.s16(base + Obj.FOURTH_TIMER) < 20) {
            lv.data.setS16(base + Obj.FOURTH_TIMER, 50);
            int third = lv.data.s16(base + Obj.THIRD_TIMER) - 1;
            if (third < -1) {                          // signed, below minus one only
                third = ((rand.next() >>> 4) & 127) + 150;
            }
            lv.data.setS16(base + Obj.THIRD_TIMER, third);
            lv.data.setS16(base + Obj.BRIGHT, -100);
            fire(base, px, pz);
        }

        // .cantshoot: the sight byte cleared, then look again
        boolean sees = alien.canItBeSeen(alien.spotOf(base), new AlienControl.Spot(
                playerZone, playerInTop, px, pz, py >> 7));
        lv.data.setU8(base + Obj.FLAGS, sees ? Obj.SEES_PLAYER1 : 0);
        lv.data.setS16(base + Obj.FACING, (facing + 2048) & 8190);
    }

    /** The dot product the last {@link #steer} worked out. */
    private int lastDot;

    /**
     * {@code .turnlefty} / {@code .turnrighty} and {@code .canwalk}.
     *
     * @return the new facing, masked to under 8192 -- odd values and all, which
     *         is what the file writes
     */
    private int steer(int base, int facing, int sinT, int cosT, int turn) {
        // about five degrees, in the fixed point the products come out in
        int near = sine.sinByte(120) << 15;
        int sf = sine.sinByte(facing), cf = sine.cosByte(facing);
        int off = Fixed.mul(sf, cosT) - Fixed.mul(cf, sinT);
        int by = 0;
        if (off < 0) {
            if (near <= -off) {
                by = turn;                                    // right
            }
        } else if (near <= off) {
            by = -turn;                                       // left
        }
        lastDot = Fixed.mul(cf, cosT) + Fixed.mul(sf, sinT);
        if (lastDot <= WALK_DOT) {
            // too far round to walk, so turn on the spot
            lv.data.setS16(base + Obj.MAX_SPEED, 0);
            by = by == 0 ? turn * 2 : by * 2;
            turnsOnSpot++;
        }
        return (facing + by) & 8191;
    }

    /** {@code GoInDirection} or {@code HeadTowardsAng}, then {@code MoveObject}. */
    private int moveTo(int base, int zone, int oldX, int oldZ, int newX, int newZ) {
        int pt = lv.data.s16(base + Obj.POINT);
        // the height word sign-extended and shifted up seven, then forty times
        // 128 taken off the low word alone: a word subtraction on a long, so
        // the borrow out of the low word is lost
        int y = lv.data.s16(base + Obj.HEIGHT) << 7;
        int feet = (y & 0xffff0000) | ((y - FEET) & 0xffff);
        boolean inTop = lv.data.u8(base + Obj.IN_TOP) != 0;
        mover.enterStorey(inTop);
        mover.move(zone, oldX, oldZ, newX, newZ, feet, feet, EXT_LEN,
                   THING_HEIGHT, STEP, STEP, Enemy.WALL_FLAGS, AWAY_FROM_WALL);
        lv.objectPointX[pt] = mover.x;
        lv.objectPointZ[pt] = mover.z;
        lv.data.setS16(base + Obj.ZONE, mover.zone);
        lv.data.setU8(base + Obj.IN_TOP, mover.stoodInTop ? 0xff : 0);
        int z = mover.zone;
        if (lights != null) {
            lv.data.setS16(base + Obj.BRIGHT, lights.of(z, mover.stoodInTop) - 5);
        }
        if (z >= 0 && z < lv.zones.length) {
            int floor = mover.stoodInTop ? lv.zone(z).upperFloorHeight
                                         : lv.zone(z).floorHeight;
            lv.data.setS16(base + Obj.HEIGHT, (short) ((floor >> 7) - STAND_OFF));
        }
        return z;
    }

    private static final int NONE = 0, HURT = 1, KEY = 2;

    /**
     * {@code damagetaken}, through four bits of armour.
     *
     * @return {@link #NONE} when nothing got through, {@link #HURT} when it
     *         cried out, {@link #KEY} when it blew up and is a key now
     */
    private int hurt(int base, int zone, int blast) {
        int hurt = ((byte) lv.data.u8(base + Obj.DAMAGE_TAKEN)) >> ARMOUR;
        if (hurt == 0) {
            return NONE;                               // nought: .noscream
        }
        int lives = (byte) (lv.data.u8(base + Obj.NUM_LIVES) - hurt);
        lv.data.setU8(base + Obj.NUM_LIVES, lives & 0xff);
        if (lives > 0) {
            lv.data.setU8(base + Obj.DAMAGE_TAKEN, 0);
            sound.play(Sound.LOW_SCREAM, 0, 0, 200, lv.data.u8(base + 1), false);
            return HURT;
        }
        sound.play(Sound.BOOM, 0, 0, 400, lv.data.u8(base + 1), false);
        int pt = lv.data.s16(base + Obj.POINT);
        if (bullets != null && pt >= 0 && pt < lv.objectPointX.length) {
            bullets.blastAt(alien.spotOf(base), blast);
            blasts++;
        }
        Enemy.becomeKey(lv, base);
        return KEY;
    }

    /** A call to {@code FireAtPlayer1} with a grenade: lobbed, and it bounces. */
    private void fire(int base, int px, int pz) {
        shots++;
        if (bullets == null || bullets.enemyShotFree()) {   // only with a free record
            sound.play(Sound.BADDIE_GUN, 0, 0, 100, lv.data.u8(base + 1), false);
        }
        int pt = lv.data.s16(base + Obj.POINT);
        if (bullets == null || guns == null || pt < 0
                || pt >= lv.objectPointX.length) {
            return;
        }
        bullets.fireEnemy(guns, SHOT_TYPE, SHOT_POWER, SHOT_SPEED, SHOT_SHIFT, 0,
                          lv.objectPointX[pt], lv.objectPointZ[pt],
                          lv.data.s16(base + Obj.HEIGHT) << 7,
                          lv.data.s16(base + Obj.ZONE),
                          lv.data.u8(base + Obj.IN_TOP) != 0, px, pz,
                          bullets.playerAimHeight());
    }
}
