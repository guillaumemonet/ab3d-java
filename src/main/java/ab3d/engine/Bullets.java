package ab3d.engine;

import ab3d.data.BulletAnims;
import ab3d.data.ColBox;
import ab3d.data.GunData;
import ab3d.data.Level;

/**
 * {@code ItsABullet} and the two ways one gets made, from source/anims,
 * source/PLAYERSHOOT.s and source/aliencontrol.s.
 *
 * There are two pools of twenty records, one for the player's shots and one for
 * the enemies', and both are found the same way: walk until a record's zone word
 * is negative. A shot that runs out of pool simply does not happen, which is why
 * the rocket launcher can be fired faster than its rockets can fly.
 *
 * What a bullet is comes from the gun that fired it. The record at sixteen,
 * eighteen and twenty of {@code PLR1_GunData} holds its gravity, its flags and a
 * push added to its vertical speed, and the grenade launcher is the one that
 * uses all three: sixty, three and minus a thousand -- so a grenade is lobbed
 * upward, falls, and bounces, because bit nought of the flags means bounce and
 * bit one means halve the horizontal speed each time it does.
 *
 * {@code EnemyFlags} is what a bullet may hit, as a bit per type. The player's
 * carry the same mask the aim uses; an enemy's carry a mask with only bits five and eleven
 * set -- the two players and nothing else. So enemy
 * fire cannot hit other enemies, and the same loop serves both.
 */
public final class Bullets {

    /** Twenty records in each pool: the search counts down from nineteen. */
    public static final int POOL = 20;
    /** How close to a surface counts as hitting it, compared on the full 32 bits. */
    private static final int SURFACE = 10 * 128;
    /** The height a bullet is given as a moving thing, and its steps up and down. */
    private static final int THING_HEIGHT = 10 * 128;
    private static final int STEP_UP = 0, STEP_DOWN = 0x1000000;
    /** The wall flags a bullet moves with: bit ten alone. */
    private static final int WALL_FLAGS = 0b0000010000000000;
    /** Gravity does not build the fall speed past this (a 32-bit compare). */
    private static final int MAX_FALL = 10 * 256;
    /** How steeply a shot may be aimed, compared as a signed word. */
    private static final int MAX_RISE = 20 * 128;
    /** Slack added to the flight length on the swept test against a target. */
    private static final int SWEEP_SLACK = 40;
    /** The {@code EnemyFlags} of an enemy's shot: bits five and eleven, the two players. */
    public static final int HITS_PLAYERS = 0b100000100000;

    /** Bits nought and one of the low byte of the shot flags: bounce, and slow on bounce. */
    private static final int FLAG_BOUNCE = 1, FLAG_SLOW = 2;

    private final Level lv;
    /** {@code HitNoises}: a sample and a volume, or -1 for silence. */
    public Sound sound = Sound.SILENT;
    private final MoveObject mover;
    private final ColBox boxes;
    /** The flight and burst pictures, and which shots blast. */
    private final BulletAnims anims;
    /** {@code CanItBeSeen}, which is what stops a blast going through walls. */
    private final AlienControl alien;

    /** The rooms' light, which an explosion brightens for a moment. */
    public Lights lights;
    /** Where the fireballs of an explosion land, and how tracers go astray. */
    Enemy.Rand rand = new Enemy.Rand();
    /**
     * The part of a unit each object's position carries beyond the whole one.
     * A shot's speed is seldom a whole number, and without this it would drift
     * off its line by up to a unit every time it moved.
     */
    private final int[] fractionX, fractionZ;
    /**
     * {@code XDIFF1} and {@code ZDIFF1}: how fast the player is moving, in
     * sixteenths of a unit a tick. The enemies aim ahead by it.
     */
    public int playerSpeedX, playerSpeedZ;

    /** Counters for checking. */
    public int puffs, fireballs, wallBounces, floorBounces;
    public int alive, spawned, refused, hitWall, hitSurface, hitTarget, expired;
    public int blasts, blastHits, blastDamage, burstsDone;

    public Bullets(Level level, MoveObject mover, ColBox boxes,
                   BulletAnims anims, AlienControl alien) {
        this.lv = level;
        this.mover = mover;
        this.boxes = boxes;
        this.anims = anims;
        this.alien = alien;
        this.fractionX = new int[level.objectPointX.length];
        this.fractionZ = new int[level.objectPointX.length];
    }

    /** {@code .findonefree}: a record whose zone word is negative, or -1. */
    private int free(int pool) {
        for (int i = 0; i < POOL; i++) {
            int base = pool + i * Obj.SIZE;
            if (!lv.data.inRange(base, Obj.SIZE)) {
                return -1;
            }
            if (lv.data.s16(base + Obj.ZONE) < 0) {
                return base;
            }
        }
        return -1;                                  // the pool is full: no shot
    }

    /**
     * {@code PLR1FIREBULLET}: the player's own shot.
     *
     * @param dirX  {@code tempxdir}, the sine of the way the player faces
     * @param rise  {@code bulyspd}, worked out from the target's height
     * @param mask  {@code EnemyFlags}, what it is allowed to hit
     */
    public boolean firePlayer(GunData guns, int gun, int x, int z, int y,
                              int zone, boolean inTop, int dirX, int dirZ,
                              int rise, int mask) {
        int base = free(lv.ptrPlayerShots);
        if (base < 0) {
            refused++;
            return false;
        }
        lv.data.setS16(base + Obj.SHOT_GRAV, guns.word(gun, GunData.SHOT_GRAV));
        lv.data.setS16(base + Obj.SHOT_FLAGS, guns.word(gun, GunData.SHOT_FLAGS));

        // the aim is clamped before the gun's own push is added, so a grenade
        // always leaves at a lob however flat the shot was taken
        int aim = Math.max(-MAX_RISE, Math.min(MAX_RISE, rise));
        int yvel = (short) (aim + guns.word(gun, GunData.SHOT_RISE));

        lv.data.setU8(base + Obj.SHOT_SIZE, gun);
        lv.data.setU8(base + Obj.SHOT_POWER, guns.byteAt(gun, GunData.DAMAGE));

        int shift = guns.word(gun, GunData.SPEED) & 15;
        put(base, x, z, y, zone, inTop, dirX << shift, dirZ << shift, yvel, mask);
        spawned++;
        return true;
    }

    /**
     * {@code FireAtPlayer1}: an enemy's shot, which leads its target.
     *
     * The aim is not at where the player is but at where they will be: their own
     * speed, times the distance, over the shot's. The shot starts one tick along
     * that line already, and climbs or falls at whatever rate meets the player's
     * height over the distance.
     *
     * @param toY the height to aim at, from {@link #playerAimHeight()}
     */
    /** Whether {@code FireAtPlayer1} would find a free record for a shot. */
    public boolean enemyShotFree() {
        return free(lv.ptrEnemyShots) >= 0;
    }

    public boolean fireEnemy(GunData guns, int shotType, int power, int speed,
                             int shift, int offMult, int x, int z, int y,
                             int zone, boolean inTop, int toX, int toZ, int toY) {
        int base = free(lv.ptrEnemyShots);
        if (base < 0) {
            refused++;
            return false;
        }
        int away = AlienControl.distance(toX - x, toZ - z);
        toX = (short) (toX + (Fixed.divide(Fixed.mul(playerSpeedX, away), speed) >> 4));
        toZ = (short) (toZ + (Fixed.divide(Fixed.mul(playerSpeedZ, away), speed) >> 4));

        int dist = Math.max(1, AlienControl.distance(toX - x, toZ - z));
        int step = Math.min(speed, dist);
        int vx = Fixed.mul(toX - x, step) / dist;
        int vz = Fixed.mul(toZ - z, step) / dist;
        if (offMult != 0) {
            // the start is pushed square to the line of fire, by that many
            // 256ths of one tick's travel, and the aim taken again from there:
            // the worm fires from its mouth and the big red thing from its gun
            // arm rather than from their middles
            int side = Fixed.mul(vz, offMult) >> 8, back = Fixed.mul(vx, offMult) >> 8;
            x = (short) (x + side);
            z = (short) (z - back);
            dist = Math.max(1, AlienControl.distance(toX - x, toZ - z));
            step = Math.min(speed, dist);
            vx = Fixed.mul(toX - x, step) / dist;
            vz = Fixed.mul(toZ - z, step) / dist;
        }
        int ticks = Math.max(1, dist >> (shift & 15));
        int rise = Fixed.divide((toY - y) * 2, ticks);

        put(base, x + vx, z + vz, y, zone, inTop, vx << 16, vz << 16, rise,
            HITS_PLAYERS);
        lv.data.setS16(base + Obj.SHOT_GRAV, guns.word(shotType, GunData.SHOT_GRAV));
        lv.data.setS16(base + Obj.SHOT_FLAGS, guns.word(shotType, GunData.SHOT_FLAGS));
        lv.data.setU8(base + Obj.SHOT_SIZE, shotType);
        lv.data.setU8(base + Obj.SHOT_POWER, power);
        spawned++;
        return true;
    }

    /** Taken off the aim height: the enemies aim a little above the player's middle. */
    private static final int AIM_ABOVE = 20;

    /** The height enemy shots are aimed at. */
    public int playerAimHeight() {
        return (short) (lv.data.s16(lv.ptrPlr1Obj + Obj.HEIGHT) - AIM_ABOVE) << 7;
    }

    /**
     * A shot that has already landed: the burst a gun draws where it hits.
     *
     * The guns whose shots are too quick to see still show where they went, with
     * a record of the player's pool that starts life as an explosion.
     *
     * @return false when the pool is full
     */
    public boolean puff(int shot, int x, int z, int y, int zone, boolean inTop) {
        int base = free(lv.ptrPlayerShots);
        if (base < 0) {
            refused++;
            return false;
        }
        put(base, x, z, y, zone, inTop, 0, 0, 0, 0);
        lv.data.setS16(base + Obj.SHOT_GRAV, 0);
        lv.data.setS16(base + Obj.SHOT_FLAGS, 0);
        lv.data.setU8(base + Obj.SHOT_SIZE, shot);
        lv.data.setU8(base + Obj.SHOT_STATUS, 1);
        puffs++;
        return true;
    }

    /** A ray that has met no wall after this many steps is let go. */
    private static final int RAY_STEPS = 400;

    /**
     * Follows a straight line until it meets a wall, and bursts there.
     *
     * Each step starts where the last one stopped and goes as far as the last
     * one really went: a step that slid along a wall carries on along it. Only
     * a wall ends the line, and the burst is left at the height the line met
     * it, without looking at the zone's floor or roof.
     *
     * @param stepX how far the first step goes; the line itself has no end
     */
    public void shootWall(int shot, int zone, boolean inTop, int x, int z, int y,
                          int stepX, int stepZ, int stepY) {
        if (stepX == 0 && stepZ == 0) {
            return;
        }
        mover.exitFirst = true;
        mover.bounce = false;
        mover.enterStorey(inTop);
        for (int i = 0; i < RAY_STEPS; i++) {
            int toX = (short) (x + stepX), toZ = (short) (z + stepZ), toY = y + stepY;
            mover.move(zone, x, z, toX, toZ, y, toY, 0, 0, STEP_UP, STEP_DOWN,
                       WALL_FLAGS, MoveObject.NO_STANDOFF);
            zone = mover.zone;
            if (mover.hitWall) {
                puff(shot, mover.x, mover.z, mover.hitHeight, zone, mover.stoodInTop);
                return;
            }
            stepX = (short) (mover.x - x);             // what was really covered
            stepZ = (short) (mover.z - z);
            x = mover.x;
            z = mover.z;
            y = toY;
            if (stepX == 0 && stepZ == 0) {
                return;                                // stuck short of any wall
            }
        }
    }

    /** Added to the player's height for what a missed shot was aimed at. */
    private static final int MISS_DROP = 15 * 128;

    /**
     * {@code SHOOTPLAYER1}: where an enemy's shot goes when it misses.
     *
     * Past the player, up to a thirty-second of the distance to one side, and
     * into the wall behind.
     */
    public void missPlayer(int base, int playerX, int playerZ, int playerY) {
        AlienControl.Spot from = alien.spotOf(base);
        int astray = (short) rand.next() >> 4;
        int dx = playerX - from.x(), dz = playerZ - from.z();
        int aim = (playerY + MISS_DROP) >> 7;
        aim += Fixed.mul(aim, astray) >> 16;
        int y = from.height() << 7;
        shootWall(0, from.zone(), from.inTop(), from.x(), from.z(), y,
                  (short) (dx - (Fixed.mul(dz, astray) >> 16)),
                  (short) (dz + (Fixed.mul(dx, astray) >> 16)), (aim << 7) - y);
    }

    /** The flame's shot number (the plasma bolt's pictures) and its damage. */
    public static final int FLAME_SHOT = 3, FLAME_POWER = 7;
    /** Taken off the pipe's height: the flame leaves this far above it. */
    public static final int FLAME_RISE = 80;

    /**
     * The gas pipe's {@code .foundonefree}: a gout of flame along its facing.
     *
     * Nothing about it is aimed. The pipe points the way the level editor
     * faced it, perpendicular to its wall, and the flame goes that way level --
     * no vertical speed, no gravity -- at a sixteenth of the sine table's unit
     * per frame: the sine is shifted left four places and only its high word kept,
     * which leaves the sine's top four bits,
     * up to seven units a frame. It is drawn with the plasma bolt's pictures,
     * does seven damage, and may hit only the players.
     *
     * @param dirX the sine of the pipe's facing, as the table holds it
     * @param dirZ and the cosine
     */
    public boolean fireFlame(int x, int z, int height, int zone, boolean inTop,
                             int dirX, int dirZ) {
        int base = free(lv.ptrEnemyShots);
        if (base < 0) {
            refused++;
            return false;                            // the pool search ran out: no flame
        }
        int y = (short) (height - FLAME_RISE) << 7;    // sign-extended, then shifted left seven
        // the sine, sign-extended to 32 bits and shifted left four, has its high
        // word written as the high half of the sixteen-sixteen velocity
        int vx = (int) (((long) (short) dirX << 4) >> 16);
        int vz = (int) (((long) (short) dirZ << 4) >> 16);
        put(base, x, z, y, zone, inTop, vx << 16, vz << 16, 0, HITS_PLAYERS);
        lv.data.setU8(base + Obj.SHOT_SIZE, FLAME_SHOT);
        lv.data.setS16(base + Obj.SHOT_FLAGS, 0);
        lv.data.setS16(base + Obj.SHOT_GRAV, 0);
        lv.data.setU8(base + Obj.SHOT_POWER, FLAME_POWER);
        spawned++;
        flames++;
        return true;
    }

    /** Flames the gas pipes have let out, for checking. */
    public int flames;

    /** The fields both spawns set the same way. */
    private void put(int base, int x, int z, int y, int zone, boolean inTop,
                     int velX, int velZ, int rise, int mask) {
        int pt = lv.data.s16(base + Obj.POINT);
        if (pt >= 0 && pt < lv.objectPointX.length) {
            lv.objectPointX[pt] = x;
            lv.objectPointZ[pt] = z;
            fractionX[pt] = 0;
            fractionZ[pt] = 0;
        }
        lv.data.setS32(base + Obj.SHOT_XVEL, velX);
        lv.data.setS32(base + Obj.SHOT_ZVEL, velZ);
        lv.data.setS16(base + Obj.SHOT_YVEL, rise);
        lv.data.setS32(base + Obj.ACC_YPOS, y);
        lv.data.setS16(base + Obj.HEIGHT, (short) (y >> 7));
        lv.data.setS16(base + Obj.SHOT_LIFE, 0);
        lv.data.setU8(base + Obj.SHOT_STATUS, 0);
        lv.data.setU8(base + Obj.SHOT_ANIM, 0);
        lv.data.setS32(base + Obj.ENEMY_FLAGS, mask);
        lv.data.setS16(base + Obj.ZONE, zone);
        lv.data.setS16(base + Obj.GRAPHIC_ROOM, zone);
        lv.data.setU8(base + Obj.IN_TOP, inTop ? 0xff : 0);
        lv.data.setU8(base + Obj.WORRY, 0xff);       // worry set to all ones
        lv.data.setU8(base + Obj.TYPE, 2);
    }

    /**
     * Shot status set to one: it stops being a bullet and starts
     * being an explosion.
     *
     * The record stays in the pool and in the world, playing out its burst list
     * where it stopped, and only goes back when that list ends. A shot whose
     * {@code ExplosiveForce} is not nought also blasts everything it can see
     * from there, which for the rocket and the grenade is the point of them.
     */
    private void pop(int base) {
        AlienControl.Spot here = alien.spotOf(base);
        pop(base, here, here);
    }

    /**
     * @param from   {@code Viewerx}, {@code Viewerz} and the room the sight
     *               test starts in
     * @param middle {@code middlex}, {@code middlez}: where the fireballs go
     *               from and the room that lights up
     */
    private void pop(int base, AlienControl.Spot from, AlienControl.Spot middle) {
        lv.data.setU8(base + Obj.SHOT_STATUS, 1);
        lv.data.setU8(base + Obj.SHOT_ANIM, 0);
        // HitNoises: the rocket and the grenade make the boom the barrels make,
        // and a piece of somebody lands with a splotch; the rest are silent
        int shot = lv.data.u8(base + Obj.SHOT_SIZE);
        if (shot == 2 || shot == 4) {
            sound.play(Sound.BOOM, 0, 0, 200, 4, false);
        } else if (shot >= FIRST_PIECE) {
            sound.play(Sound.SPLOTCH, 0, 0, 50, 4, false);
        }
        int force = anims.force(shot);
        if (force != 0) {
            blastAt(from, force, middle);
        }
    }

    /** Added to the piece number: the shot numbers of the pieces of a body. */
    private static final int FIRST_PIECE = 50;

    /**
     * {@code notpopping} the other way round: one step of the burst list.
     *
     * The step carries the size the sprite takes, the slot and frame it draws
     * from, and a height to add -- so an explosion grows and rises as it plays.
     * When the list runs out the record's zone goes to -1 and the pool has it
     * back.
     */
    private void burst(int base) {
        int shot = lv.data.u8(base + Obj.SHOT_SIZE);
        BulletAnims.Step[] list = anims.burst(shot);
        int at = lv.data.u8(base + Obj.SHOT_ANIM);
        if (at >= list.length) {
            burstsDone++;
            retire(base);
            return;                                  // the list's -1 end marker
        }
        lv.data.setS16(base + Obj.SPRITE_SIZE, anims.burstSize(shot));
        BulletAnims.Step step = list[at];
        lv.data.setU8(base + Obj.SHOT_ANIM, at + 1);
        lv.data.setS16(base + Obj.SCALE, step.size());    // the step's size word
        lv.data.setS16(base + Obj.SLOT, step.slot());
        lv.data.setS16(base + Obj.FRAME, step.frame());
        lv.data.setS16(base + Obj.HEIGHT,
                       (short) (lv.data.s16(base + Obj.HEIGHT) + step.rise()));
        lv.data.setS32(base + Obj.ACC_YPOS,
                       lv.data.s32(base + Obj.ACC_YPOS) + (step.rise() << 7));
    }

    /**
     * {@code notpopping}: one step of the flight list.
     *
     * The same eight-byte steps as a burst -- a size for the world, the slot
     * and frame, a height to add -- read in a loop. The step after the last is
     * the list's negative end marker, and reading it sends the count back to
     * nought <em>and</em> shows step nought, so the first picture of every
     * cycle is held for two frames. The pieces of a body thrown by
     * {@code ExplodeIntoBits} fly this way too: their shot numbers, fifty to
     * fifty-three, are the last four entries of {@code BulletTypes}.
     */
    private void fly(int base, int shot) {
        BulletAnims.Step[] list = anims.flight(shot);
        if (list.length == 0) {
            return;                                  // an empty (all-zero) list: nothing to show
        }
        lv.data.setS16(base + Obj.SPRITE_SIZE, anims.flyingSize(shot));
        int at = lv.data.u8(base + Obj.SHOT_ANIM);
        lv.data.setU8(base + Obj.SHOT_ANIM, at + 1);   // byte counter, bumped first
        if (at >= list.length) {
            lv.data.setU8(base + Obj.SHOT_ANIM, 0);    // the end marker: back to step nought
            at = 0;
        }
        BulletAnims.Step step = list[at];
        lv.data.setS16(base + Obj.SCALE, step.size());
        lv.data.setS16(base + Obj.SLOT, step.slot());
        lv.data.setS16(base + Obj.FRAME, step.frame());
        lv.data.setS32(base + Obj.ACC_YPOS,
                       lv.data.s32(base + Obj.ACC_YPOS) + (step.rise() << 7));
    }

    /** Signed compare, beyond thirty-one is out: eight units each, past the first thirty-two. */
    private static final int BLAST_REACH = 31;
    /**
     * What the distance is taken from.
     *
     * The original meant to add the number thirty-two but, through a typo, adds
     * the word stored at memory address thirty-two instead. On the Amiga that
     * word is the top half of an address in its ROM, two hundred and forty-eight. The damage, worked out from the result and
     * then capped at the explosion's force, is therefore the full force for
     * everything within reach: a blast here has an edge, not a slope.
     */
    private static final int BLAST_FROM = 0xf8;

    /**
     * {@code ComputeBlast}: what an explosion does to everything it can see.
     *
     * It lights up the rooms around it, hurts and pushes whatever is within
     * reach with a clear line to it, and leaves a cluster of fireballs. The
     * line of sight is what keeps it from going through walls.
     */
    public void blastAt(AlienControl.Spot from, int force) {
        blastAt(from, force, from);
    }

    private void blastAt(AlienControl.Spot from, int force, AlienControl.Spot middle) {
        blasts++;
        if (lights != null) {
            lights.flash(middle.zone(), force);
        }
        for (int i = 0; i < lv.objects.size(); i++) {
            int at = lv.ptrObjects + i * Obj.SIZE;
            if (lv.data.s16(at + Obj.POINT) < 0) {
                break;
            }
            int type = lv.data.u8(at + Obj.TYPE);
            if (lv.data.s16(at + Obj.ZONE) < 0 || type > 31
                    || (BLAST_TARGETS & (1 << type)) == 0) {
                continue;
            }
            AlienControl.Spot target = alien.spotOf(at);
            if (!alien.canItBeSeen(from, target)) {
                continue;
            }
            int dx = (short) (target.x() - from.x());
            int dz = (short) (target.z() - from.z());
            int lost = Math.max(0, (blastDistance(dx, dz) >> 3) - 4);
            if (lost > BLAST_REACH) {
                continue;
            }
            int near = BLAST_FROM - lost;
            hurt(at, Math.min(force, (force * near) >> 5));
            lv.data.setS16(at + Obj.IMPACT_X, (dx << 4) / near);
            lv.data.setS16(at + Obj.IMPACT_Z, (dz << 4) / near);
            blastDamage += force;
            blastHits++;
        }
        fireballs(middle);
    }

    /**
     * The distance as {@code ComputeBlast} finds it.
     *
     * Its square root is the usual one, but the second of the three rounds
     * multiplies by the wrong number, so what lies off to one side comes out up
     * to a quarter too far. That is part of how far a blast reaches.
     */
    private static int blastDistance(int dx, int dz) {
        long square = (long) dx * dx + (long) dz * dz;
        if (square == 0) {
            return 1;
        }
        long root = 1L << ((63 - Long.numberOfLeadingZeros(square)) >> 1);
        root = Math.max(1, root - (root * root - square) / 2 / root);
        root = Math.max(1, root - (root * dz - square) / 2 / root);
        root = Math.max(1, root - (root * root - square) / 2 / root);
        return (int) root;
    }

    /** Two nested countdown loops, of four and three: four rings of three. */
    private static final int FIRST_RING = 2, LAST_RING = 5, IN_A_RING = 3;
    /** The fireball's {@code extlen} and its {@code awayfromwall} flag. */
    private static final int FIREBALL_WIDTH = 80, FIREBALL_STANDOFF = 1;

    /**
     * {@code DOFLAMES}: the fireballs an explosion is made of.
     *
     * Up to twelve, each thrown a random way from the middle and stopped by the
     * walls, the wider rings further and starting their pictures earlier. They
     * hurt nothing: each is a rocket's burst already under way.
     */
    private void fireballs(AlienControl.Spot from) {
        int y = from.height() << 7;
        mover.exitFirst = false;
        mover.bounce = false;
        for (int ring = FIRST_RING; ring <= LAST_RING; ring++) {
            for (int i = 0; i < IN_A_RING; i++) {
                int dx = scatter(ring), dz = scatter(ring);
                int dy = ((short) rand.next() * ring) >> 3;
                mover.enterStorey(from.inTop());
                mover.move(from.zone(), from.x(), from.z(),
                           (short) (from.x() + dx), (short) (from.z() + dz), y, y + dy,
                           FIREBALL_WIDTH, THING_HEIGHT, STEP_UP, STEP_DOWN,
                           WALL_FLAGS, FIREBALL_STANDOFF);
                ab3d.data.Zone room = lv.zone(mover.zone);
                boolean top = mover.stoodInTop;
                int height = Math.max(top ? room.upperRoofHeight : room.roofHeight,
                        Math.min(top ? room.upperFloorHeight : room.floorHeight,
                                 y + dy));
                int base = free(lv.ptrPlayerShots);
                if (base < 0) {
                    return;
                }
                puff(ROCKET, mover.x, mover.z, height, mover.zone, top);
                lv.data.setU8(base + Obj.SHOT_ANIM, LAST_RING - ring);
                fireballs++;
            }
        }
    }

    /** The rocket's shot number, whose burst the fireballs use. */
    private static final int ROCKET = 2;

    private int scatter(int ring) {
        int by = ((byte) rand.next() * ring) >> 1;
        return by == 0 ? 2 : by;
    }

    /**
     * The damage added to {@code damagetaken} as a byte.
     *
     * A byte, and it wraps as the original's does: two rockets landing in the
     * same pass can come to more than two hundred and fifty-five and leave the
     * thing with lives to spare, and the armoured kinds read a total past a
     * hundred and twenty-seven as negative.
     */
    private void hurt(int at, int damage) {
        lv.data.setU8(at + Obj.DAMAGE_TAKEN,
                      (lv.data.u8(at + Obj.DAMAGE_TAKEN) + damage) & 0xff);
    }

    /**
     * {@code ExplodeIntoBits}: the pieces a thing comes apart into.
     *
     * Each takes a random direction and speed, half the push of whatever killed
     * the thing, a kick upward, and gravity -- so they fly out, away from the
     * shot, and fall. They use the enemies' pool and the routine every shot uses;
     * what makes them harmless is that they may hit nothing.
     *
     * @param base  the thing coming apart
     * @param count one less than how many pieces, never more than seven
     */
    public int explodeIntoBits(int base, int count, Enemy.Rand rand,
                               ab3d.data.SineTable sine) {
        AlienControl.Spot from = alien.spotOf(base);
        int pushX = lv.data.s16(base + Obj.IMPACT_X) >> 1;
        int pushZ = lv.data.s16(base + Obj.IMPACT_Z) >> 1;
        int made = 0;
        for (int i = Math.min(7, count); i >= 0; i--) {
            int at = free(lv.ptrEnemyShots);
            if (at < 0) {
                break;                               // the pool is full
            }
            int angle = rand.next() & 8190;
            int shift = (rand.next() & 3) + 1;
            int vx = ((sine.sinByte(angle) << shift) >> 16) + pushX;
            int vz = ((sine.cosByte(angle) << shift) >> 16) + pushZ;
            int rise = -((rand.next() & 1023) + 2 * 128);

            put(at, from.x(), from.z(), (from.height() + 6) << 7, from.zone(),
                from.inTop(), vx << 16, vz << 16, rise, 0);
            lv.data.setS16(at + Obj.SHOT_GRAV, 40);
            lv.data.setS16(at + Obj.SHOT_FLAGS, 0);
            lv.data.setS16(at + Obj.SHOT_LIFE, -1);
            lv.data.setU8(at + Obj.SHOT_POWER, 0);
            lv.data.setU8(at + Obj.SHOT_SIZE, FIRST_PIECE + (i & 3));
            made++;
            bits++;
        }
        return made;
    }

    /** Pieces thrown by {@code ExplodeIntoBits}, for checking. */
    public int bits;

    /** The type mask of what a blast may reach (a 32-bit bit test per type). */
    private static final int BLAST_TARGETS = 0b1111111111110111100001;

    /** The zone word set to -1: the record goes back to the pool. */
    private void retire(int base) {
        lv.data.setS16(base + Obj.ZONE, -1);
        lv.data.setS16(base + Obj.GRAPHIC_ROOM, -1);
        lv.data.setU8(base + Obj.SHOT_STATUS, 0);
    }

    /**
     * {@code ItsABullet}: one pass of one shot.
     *
     * The order is the original's and it matters. The roof and floor are tested
     * before the move, against where the shot already is; then it is moved by its
     * speed and gravity, as far as the walls allow; then, if its time is up, it
     * goes off; and only then is the flight tested against the things it might
     * have passed through.
     */
    public void update(int base, int frames, GunData guns) {
        int zone = lv.data.s16(base + Obj.ZONE);
        if (zone < 0 || zone >= lv.zones.length) {
            lv.data.setS16(base + Obj.GRAPHIC_ROOM, zone);
            return;
        }
        alive++;

        // a shot that has hit something is playing out its burst
        if (lv.data.u8(base + Obj.SHOT_STATUS) != 0) {
            burst(base);
            return;
        }
        int pt = lv.data.s16(base + Obj.POINT);
        if (pt < 0 || pt >= lv.objectPointX.length) {
            retire(base);
            return;
        }

        // A negative age means it never ages, which is what lets the pieces of a
        // body use the same pool with a shot number well past the last gun's.
        int gun = lv.data.u8(base + Obj.SHOT_SIZE);
        int age = lv.data.s16(base + Obj.SHOT_LIFE);
        int life = gun < GunData.GUNS ? guns.word(gun, GunData.LIFETIME) : -1;
        boolean timeUp = age >= 0 && life >= 0 && life < age;
        if (age >= 0 && life >= 0 && !timeUp) {
            lv.data.setS16(base + Obj.SHOT_LIFE, (short) (age + frames));
        }

        fly(base, gun);
        boolean bounces = (lv.data.s16(base + Obj.SHOT_FLAGS) & FLAG_BOUNCE) != 0;
        boolean inTop = lv.data.u8(base + Obj.IN_TOP) != 0;
        roofAndFloor(base, bounces,
                inTop ? lv.zone(zone).upperRoofHeight : lv.zone(zone).roofHeight,
                inTop ? lv.zone(zone).upperFloorHeight : lv.zone(zone).floorHeight);

        // the speeds are in sixteen-sixteen, and so is the place
        int oldX = lv.objectPointX[pt], oldZ = lv.objectPointZ[pt];
        int newX = (oldX << 16) + fractionX[pt]
                + lv.data.s32(base + Obj.SHOT_XVEL) * frames;
        int newZ = (oldZ << 16) + fractionZ[pt]
                + lv.data.s32(base + Obj.SHOT_ZVEL) * frames;
        fractionX[pt] = newX & 0xffff;
        fractionZ[pt] = newZ & 0xffff;

        int startY = lv.data.s32(base + Obj.ACC_YPOS);
        int y = startY + fall(base, frames);
        setHeight(base, y);

        mover.bounce = bounces;
        mover.exitFirst = !bounces;
        mover.enterStorey(inTop);
        mover.move(zone, oldX, oldZ, newX >> 16, newZ >> 16, startY, y - 5 * 128,
                   0, THING_HEIGHT, STEP_UP, STEP_DOWN, WALL_FLAGS,
                   MoveObject.NO_STANDOFF);
        lv.objectPointX[pt] = mover.x;
        lv.objectPointZ[pt] = mover.z;
        lv.data.setS16(base + Obj.ZONE, mover.zone);
        lv.data.setS16(base + Obj.GRAPHIC_ROOM, mover.zone);
        lv.data.setU8(base + Obj.IN_TOP, mover.stoodInTop ? 0xff : 0);

        if (mover.hitWall) {
            hitWall++;
            if (bounces) {
                bounceOffWall(base);
            } else {
                setHeight(base, mover.hitHeight);
                // .hitsomething runs ComputeBlast before lab: has written the
                // new zone and position back: the flash, the line of sight and
                // the fireballs start from where the shot was, the damage is
                // measured from the point on the wall
                AlienControl.Spot now = alien.spotOf(base);
                AlienControl.Spot was = new AlienControl.Spot(zone, inTop, oldX, oldZ,
                                                              now.height());
                pop(base, new AlienControl.Spot(zone, inTop, now.x(), now.z(),
                                                now.height()), was);
                timeUp = false;
            }
        }
        if (timeUp) {
            expired++;
            pop(base);
        }
        if (hitSomething(base, oldX, oldZ, mover.x, mover.z)) {
            hitTarget++;
            pop(base);
        }
    }

    private void setHeight(int base, int y) {
        lv.data.setS32(base + Obj.ACC_YPOS, y);
        lv.data.setS16(base + Obj.HEIGHT, (short) (y >> 7));
    }

    /** How far it rises or falls this time, and what gravity does to its speed. */
    private int fall(int base, int frames) {
        int speed = lv.data.s16(base + Obj.SHOT_YVEL);
        int pull = lv.data.s16(base + Obj.SHOT_GRAV) * frames;
        if (pull != 0) {
            lv.data.setS16(base + Obj.SHOT_YVEL,
                           (short) Math.min(MAX_FALL, speed + pull));
        }
        return speed * frames + pull;
    }

    /**
     * {@code .nohitroof} and {@code .nohitfloor}.
     *
     * A grenade comes off the roof as fast as it met it and off the floor at
     * half the speed, and loses half its way forward each time; anything else
     * goes off there.
     */
    private void roofAndFloor(int base, boolean bounces, int roof, int floor) {
        if (roof - lv.data.s32(base + Obj.ACC_YPOS) >= SURFACE) {
            hitSurface++;
            if (bounces) {
                lv.data.setS16(base + Obj.SHOT_YVEL,
                               (short) -lv.data.s16(base + Obj.SHOT_YVEL));
                lv.data.setS32(base + Obj.ACC_YPOS, roof + SURFACE);
                slow(base);
            } else {
                pop(base);
            }
        }
        if (floor - lv.data.s32(base + Obj.ACC_YPOS) <= SURFACE) {
            int speed = lv.data.s16(base + Obj.SHOT_YVEL);
            if (!bounces) {
                hitSurface++;
                pop(base);
            } else if (speed >= 0) {                // already going up: let it
                hitSurface++;
                floorBounces++;
                lv.data.setS16(base + Obj.SHOT_YVEL, -(speed >> 1));
                lv.data.setS32(base + Obj.ACC_YPOS, floor - SURFACE);
                slow(base);
            }
        }
    }

    /** Bit one of the shot flags' low byte: half the speed lost on every bounce. */
    private void slow(int base) {
        if ((lv.data.s16(base + Obj.SHOT_FLAGS) & FLAG_SLOW) != 0) {
            lv.data.setS32(base + Obj.SHOT_XVEL, lv.data.s32(base + Obj.SHOT_XVEL) >> 1);
            lv.data.setS32(base + Obj.SHOT_ZVEL, lv.data.s32(base + Obj.SHOT_ZVEL) >> 1);
        }
    }

    /** Turns the shot's direction round in the wall it has just met. */
    private void bounceOffWall(int base) {
        int vx = lv.data.s16(base + Obj.SHOT_XVEL), vz = lv.data.s16(base + Obj.SHOT_ZVEL);
        int length = mover.wallLength;
        int into = Fixed.divide(Fixed.mul(vz, mover.wallX) - Fixed.mul(vx, mover.wallZ),
                                length);
        lv.data.setS16(base + Obj.SHOT_XVEL, (short) (vx
                + Fixed.divide(Fixed.mul(mover.wallZ * 2, into), length)));
        lv.data.setS16(base + Obj.SHOT_ZVEL, (short) (vz
                - Fixed.divide(Fixed.mul(mover.wallX * 2, into), length)));
        wallBounces++;
        slow(base);
    }

    /**
     * {@code .checkloop}: a swept test of the flight against every target.
     *
     * Three things have to hold. The height difference must be inside the
     * target's own box; the sideways distance from the line of flight must be
     * inside its width; and both ends of the flight must be within the flight's
     * own length plus forty of the target. The last is what stops a shot that
     * merely aims past something from hitting it.
     */
    private boolean hitSomething(int base, int oldX, int oldZ, int newX, int newZ) {
        int mask = lv.data.s32(base + Obj.ENEMY_FLAGS);
        if (mask == 0) {
            return false;   // a zero EnemyFlags: a gib hits nothing at all
        }
        int xdiff = (short) (newX - oldX);
        int zdiff = (short) (newZ - oldZ);
        int range = Math.max(1,
                (int) Math.sqrt((long) xdiff * xdiff + (long) zdiff * zdiff));
        long sqr = (long) (range + SWEEP_SLACK) * (range + SWEEP_SLACK);
        int myHeight = lv.data.s16(base + Obj.HEIGHT);
        int power = lv.data.u8(base + Obj.SHOT_POWER);

        for (int i = 0; i < lv.objects.size(); i++) {
            int at = lv.ptrObjects + i * Obj.SIZE;
            if (lv.data.s16(at + Obj.POINT) < 0) {
                break;                               // a negative point ends the list
            }
            if (lv.data.s16(at + Obj.ZONE) < 0) {
                continue;
            }
            int type = lv.data.u8(at + Obj.TYPE);
            if (type > 31 || (mask & (1 << type)) == 0) {
                continue;                            // the type's bit is not in the mask
            }
            if (lv.data.u8(at + Obj.NUM_LIVES) == 0) {
                continue;
            }
            int dh = Math.abs((short) (myHeight - lv.data.s16(at + Obj.HEIGHT)));
            if (dh > boxes.height(type)) {
                continue;                            // past the box's half height, signed
            }
            int pt = lv.data.s16(at + Obj.POINT);
            if (pt < 0 || pt >= lv.objectPointX.length) {
                continue;
            }
            int tx = lv.objectPointX[pt], tz = lv.objectPointZ[pt];

            long across = (long) Fixed.mul(tx - oldX, zdiff)
                        - Fixed.mul(tz - oldZ, xdiff);
            if (Math.abs(across) / range > boxes.width(type)) {
                continue;
            }
            long fromStart = sq((short) (tx - oldX)) + sq((short) (tz - oldZ));
            long fromEnd = sq((short) (tx - newX)) + sq((short) (tz - newZ));
            if (fromStart > sqr || fromEnd > sqr) {
                continue;
            }

            hurt(at, power);
            lv.data.setS16(at + Obj.IMPACT_X, lv.data.s16(base + Obj.SHOT_XVEL));
            lv.data.setS16(at + Obj.IMPACT_Z, lv.data.s16(base + Obj.SHOT_ZVEL));
            return true;
        }
        return false;
    }

    private static long sq(int v) {
        return (long) v * v;
    }
}
