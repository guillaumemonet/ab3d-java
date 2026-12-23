package ab3d.game;

import ab3d.data.FloorLine;
import ab3d.data.Level;
import ab3d.data.Zone;
import ab3d.engine.Fixed;

/**
 * Player movement and zone tracking.
 *
 * Collision is the engine's own test from objectmove.s: walk the bounding lines
 * of the zone you are in, and if the new position falls on the far side of one,
 * either step into the zone behind it or -- when the line is solid -- refuse the
 * move. Repeating that until no line is crossed also keeps {@link Camera#zone}
 * correct when a single step crosses several portals.
 */
public final class Player {

    /** newsource/defs.s: {@code playerheight EQU 12*1024}. */
    public static final int EYE_HEIGHT = 12 * 1024;
    /**
     * source/defs.s, the file jg.s includes: {@code playercrouched EQU 8*1024}.
     * master.s says {@code 6*1024}; this build uses the larger one.
     */
    public static final int CROUCH_HEIGHT = 8 * 1024;
    /** The room's height against {@code playerheight} plus three times 1024, a 32-bit signed comparison: headroom needed to stand up. */
    private static final int STAND_ROOM = EYE_HEIGHT + 3 * 1024;
    /** 1024 added to or taken off the 32-bit height a frame: how fast the eye moves. */
    private static final int HEIGHT_STEP = 1024;

    /** How many portals a single step may cross before we give up. */
    private static final int MAX_CROSSINGS = 16;

    private final Level level;
    public final Camera camera = new Camera();

    /**
     * {@code PLR1_StoodInTop}: whether the player is on a zone's upper storey.
     *
     * {@code MoveObject} decides it at a floor-line crossing, from the height
     * there against the roof of the room being entered, and jg.s copies it back
     * by copying the {@code StoodInTop} byte into {@code PLR1_StoodInTop}.
     *
     * It decides more than where the eye is. {@code ObjectHandler} will not let
     * the player take a pickup on the other storey, {@code Player1Shot} will not
     * aim at anything on it, and the renderer draws the storey it names -- so a
     * wrong answer here is a room drawn from the wrong half of itself.
     *
     * Only ten zones across the four levels have a second storey at all: two in
     * the first, one in the second, none in the third and seven in the last.
     */
    public boolean stoodInTop;

    /** {@code PLR1s_height} and {@code PLR1s_targheight}. */
    public int height = EYE_HEIGHT;
    public int targetHeight = EYE_HEIGHT;
    /** {@code PLR1_Ducked}. */
    public boolean ducked;

    public Player(Level level) {
        this.level = level;
        this.mover = new ab3d.engine.MoveObject(level);
        camera.x = level.startX;
        camera.z = level.startZ;
        camera.zone = level.startZone;
        camera.angle = 0;
        settleHeight();
        syoff = camera.yoff;
        tyoff = camera.yoff;
    }

    /**
     * {@code PLR1s_yoff}, {@code PLR1s_yvel} and {@code PLR1s_tyoff}: the eye's
     * own height, how fast it is moving, and where the floor wants it.
     *
     * The main loop only names the target ({@code .cantmove}: floor less the
     * player's height); {@code PLR1_fall}, at the end of every tick of the
     * controls, moves the eye there -- falling with an acceleration of 256 a
     * tick, held to 512 in water, and rising by an ever larger step that stops
     * exactly on the target.
     */
    private long syoff;
    private int yvel, tyoff;
    /** {@code PLR1_bobble}: where in its stride the head is, a byte angle. */
    private int bobble;
    /**
     * {@code xwobble}: the sideways sway of the stride, for the renderer. The
     * original sets it from the same sine as the bob, a sixty-fourth of it.
     */
    public int xwobble;
    /** {@code thingheight}: the height less the bob, what the walls see. */
    private int thingHeight = EYE_HEIGHT;
    /** A teleport has just happened, for the sound and the checks. */
    public int teleports;

    /** {@code PLR1_fall}. */
    private void fall() {
        long gap = tyoff - syoff;
        long height = syoff;
        long speed = yvel;
        if (gap > 0) {                           // .aboveground
            height += speed;
            speed += 256;
            Zone z = level.zone(camera.zone);
            if (height >= z.waterHeight && speed >= 512) {
                speed = 512;                       // the water slows the fall
            }
        } else {
            speed -= 512;
            if (speed >= 0) {
                speed = 0;
            }
            height += speed;
            gap -= speed;
            if (gap >= 0) {                      // gone past: stop on the target
                speed = 0;
                height += gap;
            }
        }
        yvel = (int) speed;
        syoff = height;
    }

    /** {@code playerheight} and the crouched value. */
    private static final int STEP_UP = 40 * 256, STEP_UP_DUCKED = 10 * 256;
    /** {@code StepDownVal} set to two to the twenty-fourth: effectively no limit on a fall. */
    private static final int STEP_DOWN = 0x1000000;

    private final ab3d.engine.MoveObject mover;

    /**
     * {@code notduck}: the crouch key toggles which height the eye moves toward.
     *
     * The key is read as a tap -- the original clears the key map entry so a held
     * key acts once -- and only sets the target. The eye then travels there a
     * thousand and twenty-four units a frame, which is what makes crouching a
     * movement rather than a jump.
     */
    public void toggleDuck() {
        ducked = !ducked;
        targetHeight = ducked ? CROUCH_HEIGHT : EYE_HEIGHT;
    }

    /**
     * The rest of {@code PLR1_alwayskeys}: forced crouch, then the easing.
     *
     * A room with less than three units of clearance over standing height forces
     * the crouch whatever the key says, which is how a low passage is entered at
     * all. It is checked every frame, so walking into one ducks the player and
     * walking out lets them rise again.
     */
    public void tick() {
        Zone z = level.zone(camera.zone);
        int room = stoodInTop ? z.upperFloorHeight - z.upperRoofHeight   // usebottom
                              : z.floorHeight - z.roofHeight;
        if (room <= STAND_ROOM) {               // stands only with strictly more, 32-bit signed
            ducked = true;
            targetHeight = CROUCH_HEIGHT;
        }
        if (height != targetHeight) {
            height += height > targetHeight ? -HEIGHT_STEP : HEIGHT_STEP;
        }
    }

    /**
     * {@code MoveObject}: moves and resolves against the room's walls.
     *
     * The routine does the touching as it goes, so the doors see the player
     * without a second pass over the lines.
     */
    /**
     * {@code PLR1_clumptime} and {@code PLR1clump}: the footsteps.
     *
     * The counter takes sixteen times the forward speed each frame, and a step
     * lands every time it passes four thousand and ninety-six -- so running
     * makes more of them and ducking, which halves the speed first, makes half
     * as many. The same counter drives {@code PLR1_bobble}, the head sway, from
     * the same number, which is why a footstep and the bottom of a stride are
     * the same moment.
     *
     * Which noise it is comes from the room: {@code ToFloorNoise} chooses
     * between the three footstep samples, and standing in water replaces all of
     * them with the splash. The original computes that as six less twenty-three and then
     * adds twenty-three back, which is a roundabout way of saying six.
     */
    public void clump(int speed, ab3d.engine.Sound sound) {
        int pace = Math.max(-50, Math.min(50, speed));
        if (ducked) {
            pace >>= 1;
        }
        if (stride(pace * 16)) {
            footstep(sound);
        }
    }

    /** Moves the stride counter on; true when that completes a step. */
    private boolean stride(int by) {
        int time = (short) (clumpTime + by);
        clumpTime = time & 4095;
        return time != clumpTime;
    }

    /** {@code PLR1clump}: which footstep, from the floor underfoot. */
    private void footstep(ab3d.engine.Sound sound) {
        Zone here = level.zone(camera.zone);
        int noise = here.floorNoise;
        // the water has to be above the floor and above the eye to count
        if (here.waterHeight < here.floorHeight && here.waterHeight >= camera.yoff) {
            noise = ab3d.engine.Sound.SPLASH - 23;
        }
        if (stoodInTop) {
            noise = here.upperFloorNoise;
        }
        sound.play(noise + 23, 0, 100, 80, 0xf9, false);
    }

    /** {@code PLR1_clumptime}. */
    private int clumpTime;

    /** Moves refused for ending behind their start, for checking. */
    public int backslides;

    /**
     * {@code PLR1s_xoff} and {@code PLR1s_zoff}: where the controls have taken
     * the player, sixteen-sixteen, ahead of the walls. Only the whole part goes
     * through {@code MoveObject}; the fraction is kept from frame to frame.
     */
    private long sx, sz;
    /**
     * Where the camera was when {@link #sx} was last made to agree with it.
     * Anything else that moves the camera -- a new level, a teleport -- is
     * seen as a difference, and the controls start again from there.
     */
    private int syncX, syncZ;
    private boolean synced;

    /** La partie entière de {@link #sx}, pour les vérifications. */
    public int controlX() {
        return (int) (sx >> 16);
    }

    /** La partie entière de {@link #sz}, pour les vérifications. */
    public int controlZ() {
        return (int) (sz >> 16);
    }

    /** {@link #syoff}, la hauteur de l'œil des commandes, pour les vérifications. */
    public long controlY() {
        return syoff;
    }

    /** {@link #yvel}, la vitesse de chute, pour les vérifications. */
    public int fallSpeed() {
        return yvel;
    }

    private void resync() {
        if (synced && camera.x == syncX && camera.z == syncZ) {
            return;
        }
        sx = (long) camera.x << 16;
        sz = (long) camera.z << 16;
        // put somewhere from outside: stand on the floor there, at rest
        settleHeight();
        syoff = camera.yoff;
        tyoff = camera.yoff;
        yvel = 0;
        syncX = camera.x;
        syncZ = camera.z;
        synced = true;
    }
    /** {@code PLR1s_xspdval}, {@code PLR1s_zspdval}: sixteen-sixteen, a tick. */
    public int xspd, zspd;
    /** {@code PLR1s_angspd}. */
    public int angspd;

    /** Top turning speed 35 and acceleration 2 walking, 60 and 3 running. */
    private static final int TURN_MAX = 35, TURN_MAX_RUN = 60;
    private static final int ACCEL = 2, ACCEL_RUN = 3;
    /** Ten, in a 16-bit sum: what a turn key adds to the turning speed a tick. */
    private static final int TURN_ACCEL = 10;

    /**
     * {@code PLR1_keyboard_control}: one tick of the vertical blank, fifty a
     * second, whatever the main loop is doing.
     *
     * Nothing here touches a wall. The keys push the two speeds, the speeds
     * lose an eighth of themselves a tick, and the speeds carry the controls'
     * own position along -- so the player accelerates into a walk, coasts to a
     * stop, and turns with the same give. Walking tops out at eight units a
     * tick and running at twelve. The main loop then puts the move through
     * {@code MoveObject} with {@link #applyMove}; a wall that stops the player
     * puts the position back but not the speed, which keeps pushing for the
     * few ticks it takes to die away -- and that is what lets the door under
     * the player's nose see them touching it when they tap the key.
     */
    public void controlTick(ab3d.data.SineTable sine, boolean fwd, boolean back,
                            boolean left, boolean right, boolean slideLeft,
                            boolean slideRight, boolean run,
                            ab3d.engine.Sound sound) {
        resync();
        int turnMax = run ? TURN_MAX_RUN : TURN_MAX;
        int accel = run ? ACCEL_RUN : ACCEL;
        if (ducked) {
            accel >>= 1;
        }

        // the turning speed loses a quarter of itself, and one more to the left
        int turn = angspd * 3 >> 2;
        if (turn < 0) {
            turn++;
        }
        if (left) {
            turn -= TURN_ACCEL;
        }
        if (right) {
            turn += TURN_ACCEL;
        }
        angspd = Math.max(-turnMax, Math.min(turnMax, turn));
        camera.angle = (camera.angle + angspd) & (ab3d.data.SineTable.FULL - 1);

        int slide = 0;
        if (slideLeft) {
            slide = (short) (slide + 2 * accel) >> 1;      // accel added twice in 16 bits, halved arithmetically
        }
        if (slideRight) {
            slide = -((short) (slide + 2 * accel) >> 1);   // and negated
        }
        int walk = back ? accel : fwd ? -accel : 0;
        bobble = (bobble + (walk << 6)) & 8190;
        if (stride(walk << 6) && sound != null) {
            footstep(sound);
        }

        int sin = camera.sin(sine), cos = camera.cos(sine);
        xspd += friction(xspd) - Fixed.mul(sin, walk) - Fixed.mul(cos, slide);
        zspd += friction(zspd) - Fixed.mul(cos, walk) + Fixed.mul(sin, slide);
        sx += xspd;
        sz += zspd;
        fall();                                 // then PLR1_fall
    }

    /** What a speed loses in a tick: an eighth of itself, against its direction. */
    private static int friction(int spd) {
        int d = -spd;
        return d > 0 ? (d >> 3) + 1 : d >> 3;
    }

    /**
     * {@code PLR1_Control}: the main loop's half -- from where the player is to
     * where the controls have taken them, through the walls.
     *
     * Only the 16-bit whole part of {@code newx} is copied into {@code PLR1_xoff}, so the fraction
     * the controls built up survives a wall.
     */
    public void applyMove() {
        applyMove(null, null);
    }

    /** The head's bob the last pass put on the eye: {@code PLR1_yoff} less {@code p1_yoff}. */
    private int bob;

    public int bob() {
        return bob;
    }

    /**
     * The same, with the head's bob and a teleport: {@code PLR1_Control} puts
     * the bob on the eye before anything else, and a zone with a destination
     * takes the player there before any walking is done.
     */
    public void applyMove(ab3d.data.SineTable sine, ab3d.engine.Sound sound) {
        resync();
        int bob = 0;
        if (sine != null) {
            int lift = sine.sinByte(bobble);
            int swing = lift;
            if (lift > 0) {
                lift = -lift;
            }
            lift = (short) (lift + 16384) >> 4;
            if (!ducked) {
                lift = (short) (lift + lift);
            }
            bob = lift;
            xwobble = (short) swing >> 6;
        }
        this.bob = bob;
        camera.yoff = (int) syoff + bob;        // bob added in 32 bits, into PLR1_yoff
        thingHeight = height - bob;             // bob taken off in 32 bits, into thingheight
        if (teleport(sound)) {
            settleTarget();
            sx = ((long) camera.x << 16) | (sx & 0xffff);
            sz = ((long) camera.z << 16) | (sz & 0xffff);
            syncX = camera.x;
            syncZ = camera.z;
            return;
        }
        int nx = (int) (sx >> 16), nz = (int) (sz >> 16);
        if (nx != camera.x || nz != camera.z) {
            move((short) (nx - camera.x), (short) (nz - camera.z));
        }
        sx = ((long) camera.x << 16) | (sx & 0xffff);
        sz = ((long) camera.z << 16) | (sz & 0xffff);
        syncX = camera.x;
        syncZ = camera.z;
        settleTarget();
    }

    /** {@code CollideFlags} with all eighteen low bits set: anything at all. */
    private static final int TELEPORT_FLAGS = 0b111111111111111111;

    /**
     * The teleport in {@code PLR1_Control}: standing in a zone that names a
     * destination sends the player there, unless something stands on the spot.
     * The eye keeps its height above the floor; the sample is the teleport's.
     * When the spot is taken the player does not move at all that pass.
     */
    private boolean teleport(ab3d.engine.Sound sound) {
        Zone here = level.zone(camera.zone);
        int dest = here.teleportZone;
        if (dest < 0 || dest >= level.zones.length) {
            return false;
        }
        if (collision != null && collision.blocked(-1, OWN_TYPE, stoodInTop,
                camera.yoff, thingHeight, camera.x, camera.z,
                here.teleportX, here.teleportZ, TELEPORT_FLAGS)) {
            return true;                        // newx put back to PLR1_xoff: no move
        }
        int y = camera.yoff - here.floorHeight + level.zone(dest).floorHeight;
        camera.x = here.teleportX;
        camera.z = here.teleportZ;
        camera.zone = dest;
        camera.yoff = y;
        syoff = y;
        tyoff = y;
        teleports++;
        if (sound != null) {
            sound.play(ab3d.engine.Sound.TELEPORT, 0, 0, 100, 0xfa, false);
        }
        return true;
    }

    /**
     * {@code .cantmove}: the height the eye is to fall or rise to, from the
     * floor of the storey stood on.
     */
    private void settleTarget() {
        Zone z = level.zone(camera.zone);
        tyoff = (stoodInTop ? z.upperFloorHeight : z.floorHeight) - height;
    }

    /**
     * Whether a move that comes out behind where it started is thrown away.
     *
     * On, like {@code MoveObject.REFUSE_STRAY} and for the same reason: the
     * transcribed slide leaves a residue the original's does not. Pushed into
     * a corner -- a wall and an opening meeting at an angle, as by the start of
     * the first level -- the two projections put the player a few units
     * <em>back</em> from one start and forward again from the next, so they
     * shuttle between two points every frame and the wall in front of their
     * nose shakes. With the controls' inertia that goes on for the ticks the
     * speed takes to die away. A move that ends against its own direction is
     * refused instead; the doors still see the touch, which the mover flagged
     * on its way.
     */
    public static boolean REFUSE_BACKSLIDE = true;

    /**
     * {@code Collision} for the player: jg.s calls it before {@code MoveObject}
     * with {@code CollId} at -1 and these flags -- the enemies, the barrel,
     * the robot -- and a hit is {@code .cantmove}: the position stays, the
     * controls' speed does not.
     */
    public ab3d.engine.Collision collision;
    /** {@code CollideFlags}: object types 0, 6 to 8, 10 to 16 and 18. */
    private static final int COLLIDE_FLAGS = 0b1011111110111000001;
    /**
     * Whose half-width the player has. {@code CollId} is -1, so the original
     * reads the type byte of the record before the first one -- whatever lies
     * there. The player's own row of the table is what it was meant to be.
     */
    private static final int OWN_TYPE = 5;

    public void move(int dx, int dz) {
        int x0 = camera.x, z0 = camera.z;
        if (collision != null && collision.blocked(-1, OWN_TYPE, stoodInTop,
                camera.yoff, thingHeight, x0, z0, x0 + dx, z0 + dz, COLLIDE_FLAGS)) {
            return;                          // straight to .cantmove
        }
        mover.enterStorey(stoodInTop);       // PLR1_StoodInTop copied into StoodInTop
        mover.move(camera.zone, camera.x, camera.z,
                   camera.x + dx, camera.z + dz,
                   camera.yoff, camera.yoff,
                   EXT_LEN, thingHeight, ducked ? STEP_UP_DUCKED : STEP_UP, STEP_DOWN,
                   ab3d.engine.Doors.PLAYER1, AWAY_FROM_WALL);
        if (REFUSE_BACKSLIDE
                && (long) (mover.x - x0) * dx + (long) (mover.z - z0) * dz < 0) {
            backslides++;
            return;                          // stay where the last move left them
        }
        // StoodInTop copied back to PLR1_StoodInTop: the mover decides which storey
        stoodInTop = mover.stoodInTop;
        camera.x = mover.x;
        camera.z = mover.z;
        if (mover.zone >= 0 && mover.zone < level.zones.length && fits(mover.zone)) {
            camera.zone = mover.zone;
        }
    }


    public void turn(int delta) {
        camera.angle = (camera.angle + delta) & (ab3d.data.SineTable.FULL - 1);
    }

    /** {@code extlen} set to 40: how wide the player counts as. */
    private static final int EXT_LEN = 40;
    /**
     * {@code awayfromwall} set to nought: held off a wall by the line's own normal.
     *
     * Without it the player walks until their centre is on the line, which puts
     * the eye inside the masonry -- the wall's own surface is then behind the
     * near plane, the clip discards it, and the room is seen from within its own
     * wall. The things that walk use one, which is twice as far; a bullet uses a
     * negative value and is held off nothing.
     */
    private static final int AWAY_FROM_WALL = 0;
    /** The distance to the line against 32, a 16-bit signed comparison: under this and the line is flagged. */
    private static final int TOUCH_RANGE = 32;

    /**
     * Is there room to stand in a zone?
     *
     * Without this the player walks straight into a closed door, which is a zone
     * whose roof has come down to its floor: the volume is nil, so nothing draws
     * and there is no way back out except the way in. The engine's own control
     * code tests headroom properly, along with step height and crouching; this
     * is the one part of it here, and it is not a transcription.
     */
    private boolean fits(int zoneIndex) {
        Zone z = level.zone(zoneIndex);
        // the headroom of the storey being stood on, not always the lower one
        return stoodInTop
                ? z.upperFloorHeight - z.upperRoofHeight >= height
                : z.floorHeight - z.roofHeight >= height;
    }

    /**
     * Plants the eye at the standing height above the floor under it.
     *
     * {@code .cantmove} in jg.s: the zone's 32-bit {@code ToZoneFloor}, or its
     * {@code ToUpperFloor} when the {@code PLR1_StoodInTop} byte is non-zero
     * ({@code notintop} otherwise), and then the player's own height is taken off. Which floor is the one the
     * storey flag names, so standing upstairs in a room over a room puts the eye
     * on the upper floor rather than the one below it.
     */
    private void settleHeight() {
        Zone z = level.zone(camera.zone);
        camera.yoff = (stoodInTop ? z.upperFloorHeight : z.floorHeight) - height;
    }
}
