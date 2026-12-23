package ab3d.engine;

import ab3d.data.BinReader;
import ab3d.data.FloorTexture;
import ab3d.data.GameData;
import ab3d.data.Level;
import ab3d.data.SineTable;
import ab3d.data.SpriteBank;
import ab3d.data.WadTexture;
import ab3d.data.WallTextures;
import ab3d.data.Zone;

import java.io.IOException;

/**
 * The frame driver: the room loop of source/master.s that runs from
 * {@code subroomloop} to {@code dothisroom}, with every routine it calls.
 *
 * The shape of a frame is: rotate the visible points once, order the zones, then
 * walk that order <em>backwards</em> -- one word at a time, read back from
 * {@code endoflist} -- so the furthest zone is drawn first and nearer ones paint
 * over it. There is no depth buffer anywhere in this engine; the order is the
 * whole of the hidden-surface removal.
 *
 * A zone can appear in the graphics list more than once, and each appearance
 * carries its own clip list: {@code finditit} keeps scanning after it has drawn
 * one, so the same room seen through two doorways is drawn twice through two
 * different windows. Missing that would draw such a room once, through whichever
 * opening happened to come first.
 */
public final class Engine {

    private final EngineState s;

    /** {@code xwobble}, from the player's stride: the sway the view is drawn with. */
    public void sway(int xwobble) {
        s.xwobble = xwobble;
    }
    private final Level lv;
    private final BinReader g;

    private final PointRotation rotate;
    /** {@code GetRand}'s {@code Rand1}, shared by everything that rolls. */
    public final Enemy.Rand rand = new Enemy.Rand();
    /** Whether a picture has been drawn, which leaves {@code ObjRotated} set. */
    private boolean drawnOnce;
    private final OrderZones order;
    private final WallDraw wallDraw;
    private final WallSubdivide subdivide = new WallSubdivide();
    private final CalcAndDraw calc;
    private final ScreenDivide divide;
    private final StripDraw strip;
    private final FloorDraw floor;
    private final BitMapObj bitmap;
    /** The model renderer, or null when this build has no models. */
    public PolyObj poly;
    private final ObjDraw objects;
    private final GunDraw gun;
    private final Backdrop backdrop;
    /** {@code BrightAnimTable} and the routine that advances it. */
    public final BrightAnim brightAnim = new BrightAnim();
    /** The level's doors, whose zones this drives. */
    public final Doors doors;
    /** The level's lifts, whose zone floors this drives. */
    public final Lifts lifts;
    /** The level's eight switches, which arm the condition bits. */
    public final Switches switches;
    /** {@code ObjectHandler}: the pickups that only wait to be walked into. */
    public final ObjectHandler objectHandler;
    /** {@code PLR1_GunData}: eight guns, their ammunition and what they do. */
    public final ab3d.data.GunData gunData;
    /** {@code Player1Shot} and the table its aim reads. */
    public final PlayerShot shot;
    /** {@code GunAnims}, which says how long each weapon's animation is. */
    public final ab3d.data.GunAnims gunAnims;
    /** The routines every enemy shares, and the one enemy that uses them. */
    public final AlienControl alienControl;
    public final Enemy enemies;
    /** The two pools of twenty shots, and the routine that flies them. */
    public final Bullets bullets;
    /** {@code ItsABarrel}, which explodes rather than moves. */
    public final Barrel barrel;
    /** {@code ItsAGasPipe}, which neither moves nor can be hurt. */
    public final GasPipe gasPipe;
    /** {@code ItsARobot}, the one model that walks. */
    public final Robot robot;
    /** {@code Collision}, for the enemies and the player. */
    public final Collision collision;
    /** {@code FindCloseRoom}, shared by the three that call it. */
    public final CloseRoom closeRoom;

    /**
     * Where every call to {@code MakeSomeNoise} in the engine goes.
     *
     * Handing it to each routine keeps them able to run in a check with no
     * audio at all, which is how every one of them has been tested so far.
     */
    public void setSound(Sound s) {
        doors.sound = s;
        lifts.sound = s;
        switches.sound = s;
        objectHandler.sound = s;
        shot.sound = s;
        enemies.sound = s;
        barrel.sound = s;
        bullets.sound = s;
        gasPipe.sound = s;
        robot.sound = s;
    }
    /** {@code Conditions}: the bits the switches and keys have set so far. */
    public int conditions;

    private final WallTextures wallTextures;
    private final FloorTexture floorTexture;
    private final ab3d.data.WaterTexture waterTexture;
    private final SineTable sine;
    private final SpriteBank sprites;
    private final GameData game;
    /** Draws the view finer than the original, or null to draw it as it was. */
    private HdView hd;

    /** Counters for one frame. */
    public int zonesDrawn, zonesClippedOut, wallsDrawn, surfacesDrawn, spritesDrawn;
    public int wallRows, floorPixels, spritePixels;
    /** Why walls and surfaces were rejected, for tracing a blank frame. */
    public final java.util.Map<String, Integer> rejects = new java.util.TreeMap<>();
    public int wallsSeen, surfacesSeen, objectsSeen;
    /** Wall endpoints that were not in the list the frame rotated. */
    public int pointsNotRotated, pointsChecked;
    public int cornersNotRotated, cornersChecked;
    public int floorBlack, floorIndexZero;
    /** Connect-table reads that fell outside the table. */
    public int connectOutOfRange, connectReads;
    /** Columns some zone's clip window covered this frame. */
    public final boolean[] columnCovered = new boolean[EngineState.VIEW_COLUMNS];
    /** The clip windows used, for tracing a gap between them. */
    public final java.util.List<int[]> clipWindows = new java.util.ArrayList<>();
    public final java.util.Map<Integer, Integer> floorTiles = new java.util.TreeMap<>();
    public final java.util.Map<Integer, Integer> floorShades = new java.util.TreeMap<>();
    private boolean[] rotatedThisFrame;

    private void note(String why) {
        rejects.merge(why, 1, Integer::sum);
    }

    public Engine(Level level, GameData game) throws IOException {
        this.lv = level;
        this.g = level.graphics.data;
        this.s = new EngineState(level);
        this.rotate = new PointRotation(s);
        this.order = new OrderZones(level);
        this.wallDraw = new WallDraw(s);
        this.calc = new CalcAndDraw(s);
        this.divide = new ScreenDivide(s, game);
        this.strip = new StripDraw(s, game);
        this.floor = new FloorDraw(s);
        this.game = game;
        this.sprites = new SpriteBank(game);
        this.bitmap = new BitMapObj(s, sprites, game);
        this.objects = new ObjDraw(s, bitmap);
        this.gunAnims = ab3d.data.GunAnims.load(game);
        this.gun = new GunDraw(s, sprites, this.gunAnims);
        this.backdrop = new Backdrop(s, game);
        this.doors = new Doors(level);
        this.lifts = new Lifts(level);
        this.switches = new Switches(level);
        this.gunData = ab3d.data.GunData.load(game);
        this.gunData.defaultGame();
        this.objectHandler = new ObjectHandler(level);
        this.objectHandler.guns = this.gunData;
        this.wallTextures = new WallTextures(game);
        this.floorTexture = FloorTexture.load(game);
        this.waterTexture = ab3d.data.WaterTexture.load(game);
        this.sine = SineTable.load(game);
        try {
            this.poly = new PolyObj(s, game, this.sine);
            this.objects.setPoly(this.poly);
        } catch (java.io.IOException e) {
            // no models and no texture maps: the sprites still draw, and the
            // exit signs and key indicators are simply not there
            this.poly = null;
        }
        this.shot = new PlayerShot(level, this.sine,
                                   ab3d.data.ColBox.load(game), this.gunData);
        this.alienControl = new AlienControl(level, this.sine);
        // one Rand1 for the whole game, as there is one GetRand
        this.enemies = new Enemy(level, this.alienControl, new MoveObject(level),
                                 this.rand);
        this.objectHandler.enemies = this.enemies;
        this.enemies.objRotX = s.objRotX;
        this.enemies.objRotZ = s.objRotZ;
        ab3d.data.ColBox boxes = ab3d.data.ColBox.load(game);
        this.bullets = new Bullets(level, new MoveObject(level), boxes,
                                   ab3d.data.BulletAnims.load(game),
                                   this.alienControl);
        this.objectHandler.bullets = this.bullets;
        this.bullets.rand = this.rand;
        this.shot.rand = this.rand;
        this.objectHandler.gunData = this.gunData;
        this.shot.bullets = this.bullets;
        this.enemies.bullets = this.bullets;
        this.enemies.guns = this.gunData;
        this.enemies.sine = this.sine;
        this.lights = new Lights(level, brightAnim);
        this.between = new Between(level);
        this.enemies.lights = this.lights;
        this.bullets.lights = this.lights;
        this.barrel = new Barrel(level, this.alienControl, this.bullets);
        this.objectHandler.barrel = this.barrel;
        this.gasPipe = new GasPipe(level, this.bullets, this.sine);
        this.objectHandler.gasPipe = this.gasPipe;
        this.robot = new Robot(level, this.alienControl, new MoveObject(level),
                               this.sine, this.rand);
        this.robot.bullets = this.bullets;
        this.robot.lights = this.lights;
        this.robot.guns = this.gunData;
        this.objectHandler.robot = this.robot;
        this.closeRoom = new CloseRoom(level);
        this.closeRoom.order = this.order;
        this.enemies.closeRoom = this.closeRoom;
        this.collision = new Collision(level, boxes);
        this.enemies.collision = this.collision;
        this.robot.closeRoom = this.closeRoom;
        this.floor.setSineTable(this.sine);
    }

    /**
     * {@code GOURSEL}, which {@code Start:} sets in the RTG build. Turning it off
     * gives the flat floor of the next detail level down, which is the mode
     * master.s only has.
     */
    public boolean gouraudFloor = true;
    /** How bright each room and corner is this pass. */
    public final Lights lights;
    private final Between between;
    /** Whether the caller marks the passes of the game with {@link #startPass}. */
    private boolean paced;
    /** Ticks of the pass before this one, which the gun's picture has been up for. */
    private int lastPass;
    /**
     * How far between the last pass and the next to show things, from nought to
     * one; one is where the last pass left them.
     */
    public double part = 1;
    /** {@code PLR1_height}: from the player's eye to their feet. */
    public int playerHeight = 12 * 1024;
    /**
     * The head's bob, what {@code PLR1_yoff} has on top of {@code p1_yoff}. The
     * player's own record stands half their height below {@code p1_yoff}, so it
     * does not bob.
     */
    public int playerBob;
    /**
     * {@code TempFrames} is {@code FramesToDraw} held to fifteen: a pass that
     * took longer moves things as if it had taken fifteen ticks.
     */
    public static final int MAX_PASS_TICKS = 15;
    /**
     * The ticks really gone by since the last pass, when more than the pass
     * was given ({@code -1}: the same). The enemies' walk cycle steps in the
     * vertical blank, so it sees every tick, the cap or not.
     */
    public int walkTicks = -1;
    /** Where the player was at the last pass. */
    private int lastPlayerX, lastPlayerZ;
    private boolean playerSeen;

    /**
     * Begins one pass of the original's main loop.
     *
     * The original does everything once for each picture it draws, and on the
     * machine it was written for that took several ticks of the screen. Movement
     * and timers go by the ticks, but a good deal goes by the pass: the pictures
     * of an explosion, the walk of the enemies, the lights and the water. Called
     * at every picture of a fast machine they would all race, so the caller says
     * when a pass begins, and may draw as often as it likes in between. A caller
     * that never calls this gets a pass for every picture.
     */
    public void startPass(int ticks) {
        if (!paced) {
            paced = true;
        } else {
            shot.ageGunFrame(lastPass);
            gunFrame = shot.gunFrame;
        }
        lastPass = ticks;
        animate();
        between.remember();
    }

    /** What moves on by one with every pass, whatever its length. */
    private void animate() {
        wtan = (wtan + 640) & 8191;            // wtan plus 640, kept to thirteen bits
        waterOff = (waterOff + 1) & 63;        // wateroff plus one, kept to six bits
        brightAnim.tick();                     // brightanim, once a frame
        lights.refresh();                      // doallz
    }

    /** {@code wtan}: the water ripple phase, advanced once a frame. */
    public int wtan;
    /** {@code PLR1_GunSelected} and {@code PLR1_GunFrame}. */
    public int gunSelected, gunFrame;
    /**
     * The look-behind key.
     *
     * {@code DrawDisplay} negates both the sine and the cosine, which turns the
     * view a half circle without moving the player, and sets {@code DONTDOGUN}
     * so the weapon is not drawn over a view the player is not facing. The zone
     * order is untouched: {@code OrderZones} runs before this and uses only the
     * position, so a half turn cannot change which rooms are visible.
     */
    public boolean lookBehind;
    /** {@code DONTDOGUN}: set while looking behind. */
    public boolean noGun;
    public int gunPixels, backdropPixels;
    /** {@code wateroff}: the pattern drift, +1 a frame, sixty-four wide. */
    public int waterOff;

    /** Wall rows written per column, for tracing a gap between walls. */
    public int[] wallRowsPerColumn() {
        return strip.rowsPerColumn;
    }

    /** {@code DoorRoutine}: moves every door by one frame's worth. */
    public void updateDoors(int frames, boolean spaceTapped) {
        updateDoors(frames, spaceTapped, -1);
    }

    /** With {@code PLR1_Zone}, which keeps a door from closing on the player. */
    public void updateDoors(int frames, boolean spaceTapped, int playerZone) {
        doors.update(frames, spaceTapped, conditions, playerZone);
    }

    /** {@code LiftRoutine}, called from {@code objmoveanim} beside the doors. */
    public void updateLifts(int frames, int viewerZone, boolean spaceTapped) {
        lifts.update(frames, viewerZone, spaceTapped, conditions);
    }

    /**
     * {@code SwitchRoutine}, which runs before the doors in {@code objmoveanim}
     * -- so a switch pressed this frame is already armed when they are tested.
     */
    public void updateSwitches(int frames, int px, int pz, boolean spaceTapped) {
        conditions = switches.update(conditions, frames, px, pz, spaceTapped);
    }

    /**
     * {@code Player1Shot}, which {@code objmoveanim} calls first of all -- before
     * the switches, the doors, the lifts and the objects.
     *
     * {@code CalcPLR1InLine} runs earlier still, in the frame's own setup, so the
     * aim is worked out against where things were drawn rather than where they
     * are about to move to.
     */
    public boolean firePlayer(boolean fire, boolean clicked, int frames,
                              int px, int pz, int playerY, int playerHeight,
                              int angle) {
        return firePlayer(fire, clicked, frames, px, pz, playerY, playerHeight,
                          angle, 0, false);
    }

    public boolean firePlayer(boolean fire, boolean clicked, int frames,
                              int px, int pz, int playerY, int playerHeight,
                              int angle, int playerZone, boolean playerInTop) {
        shot.calcInLine(px, pz, sine.sin(angle), sine.cos(angle));
        shot.dirX = sine.sin(angle);               // tempxdir
        shot.dirZ = sine.cos(angle);
        shot.playerZone = playerZone;
        shot.playerInTop = playerInTop;
        boolean went = shot.fire(gunSelected, fire, clicked, frames, px, pz,
                                 playerY, playerHeight,
                                 gunAnims.maxFrame(gunSelected));
        gunFrame = shot.gunFrame;
        return went;
    }

    /**
     * {@code ObjectHandler}, the last of the four routines {@code objmoveanim}
     * calls -- so a door tested this frame has not yet seen a key taken in it.
     */
    public void updateObjects(int viewerZone, int px, int pz, int py,
                              boolean inTop, int frames, int angle) {
        // The player is an object like any other, and enemy fire hits them
        // through the same loop it hits an enemy with -- so their record has to
        // carry where they are before anything moves.
        placePlayer(px, pz, py - playerBob, viewerZone, inTop);
        if (!drawnOnce) {
            // ObjRotated is what the last picture left; with none drawn (the
            // checks run without one) it is worked out from the eye here
            s.xoff = px;
            s.zoff = pz;
            s.sinval = sine.sin(angle);
            s.cosval = sine.cos(angle);
            rotate.rotateObjectPoints();
        }
        objectHandler.frames = Math.max(1, frames);
        // XDIFF1 and ZDIFF1: sixteenths of a unit a tick
        bullets.playerSpeedX = !playerSeen ? 0
                : Fixed.divide((px - lastPlayerX) << 4, objectHandler.frames);
        bullets.playerSpeedZ = !playerSeen ? 0
                : Fixed.divide((pz - lastPlayerZ) << 4, objectHandler.frames);
        lastPlayerX = px;
        lastPlayerZ = pz;
        playerSeen = true;
        objectHandler.playerY = py;
        // alframe steps once a tick, in the vertical blank
        enemies.tickWalk(walkTicks >= 0 ? walkTicks : objectHandler.frames);
        walkTicks = -1;
        objectHandler.sinval = sine.sin(angle);
        objectHandler.cosval = sine.cos(angle);
        conditions = objectHandler.update(viewerZone, px, pz, inTop, conditions);
    }

    /**
     * {@code USEPLR1}'s first job: what has been done to the player since last
     * frame.
     *
     * The byte {@code damagetaken} comes off the word {@code PLR1_energy}, and the
     * screen's border flashes red -- {@code hitcol} set to full red -- for the frame it
     * happens in. The damage is cleared whether or not any was taken.
     *
     * @return the energy after it, never below nothing
     */
    public int usePlayer(int energy) {
        int hurt = enemies.playerDamage + playerRecordDamage();
        enemies.playerDamage = 0;                  // damagetaken cleared
        hitFlash = hurt != 0;
        if (hitFlash) {
            objectHandler.sound.play(Sound.PANT, 0, 0, 100, 0xfb, false);
        }
        return Math.max(0, energy - hurt);
    }

    /** {@code hitcol}: set for the frame the player is hurt in. */
    public boolean hitFlash;

    /**
     * {@code USEPLR1}'s other half: the player's own object record.
     *
     * Copying the longword at {@code PLR1_xoff} into their entry of the
     * eight-byte point table puts them at their point, a 5 in the byte at offset
     * 16 gives the record the type byte for player one, and the low byte of
     * {@code PLR1_energy} copied into {@code numlives} keeps its lives in step --
     * which matters because every routine that looks for something to hurt skips
     * a record with no lives left.
     */
    private void placePlayer(int px, int pz, int py, int zone, boolean inTop) {
        int base = lv.ptrPlr1Obj;
        if (!lv.data.inRange(base, Obj.SIZE)) {
            return;
        }
        int pt = lv.data.s16(base + Obj.POINT);
        if (pt >= 0 && pt < lv.objectPointX.length) {
            lv.objectPointX[pt] = px;
            lv.objectPointZ[pt] = pz;
        }
        lv.data.setU8(base + Obj.TYPE, 5);
        lv.data.setS16(base + Obj.ZONE, zone);
        lv.data.setS16(base + Obj.GRAPHIC_ROOM, zone);
        lv.data.setU8(base + Obj.IN_TOP, inTop ? 0xff : 0);
        if (zone >= 0 && zone < lv.zones.length) {
            lv.data.setS16(base + Obj.BRIGHT, lights.of(zone, inTop));   // ZoneBrightTable
        }
        // the middle of the body, not the eye: p1_yoff + p1_height/2
        lv.data.setS16(base + Obj.HEIGHT, (short) ((py + (playerHeight >> 1)) >> 7));
        lv.data.setU8(base + Obj.NUM_LIVES,
                      Math.max(1, objectHandler.energy) & 0xff);
    }

    /** What enemy fire has done to the player, read back from their record. */
    private int playerRecordDamage() {
        int base = lv.ptrPlr1Obj;
        if (!lv.data.inRange(base, Obj.SIZE)) {
            return 0;
        }
        int hurt = lv.data.u8(base + Obj.DAMAGE_TAKEN);
        lv.data.setU8(base + Obj.DAMAGE_TAKEN, 0);
        return hurt;
    }

    /**
     * The {@code worry} loop, which jg.s runs <em>after</em> {@code objmoveanim}
     * rather than before it. An object therefore becomes eligible one frame
     * after it comes into view, and that lag is the original's, not an accident
     * of the port.
     */
    public void armObjects(int viewerZone) {
        if (viewerZone < 0 || viewerZone >= lv.zones.length) {
            return;
        }
        objectHandler.arm(lv.zone(viewerZone));
    }

    public EngineState state() {
        return s;
    }

    /**
     * How fine to draw: the ninety-six by eighty of the original, times this.
     *
     * At one the picture is the original's, pixel for pixel, in
     * {@link EngineState#screen}. Above one it is drawn by {@link HdView}, into
     * {@link #hd()}, and the other is left alone. The game plays the same.
     */
    public void setResolution(int scale) throws IOException {
        hd = scale <= 1 ? null : new HdView(scale, s, game, wallTextures, floorTexture,
                                            waterTexture, sprites, gunAnims);
        objects.hd = hd;
    }

    /** The finer view, or null when drawing the original's. */
    public HdView hd() {
        return hd;
    }

    /**
     * Draws one frame from the given viewpoint.
     *
     * @param zoneIndex the zone the eye is in
     * @param angle     the facing, in the sine table's 4096 units to the turn
     * @param eyeY      {@code yoff}, in Y units
     */
    public void render(int zoneIndex, int x, int z, int eyeY, int angle) {
        render(zoneIndex, (double) x, z, eyeY, angle);
    }

    /**
     * The same from a viewpoint between whole units. Only the finer view can
     * show the difference; everything else goes by the nearest whole one.
     */
    public void render(int zoneIndex, double fineX, double fineZ, double fineY,
                       double fineAngle) {
        int x = (int) Math.round(fineX), z = (int) Math.round(fineZ);
        int eyeY = (int) Math.round(fineY), angle = (int) Math.round(fineAngle);
        zonesDrawn = 0;
        zonesClippedOut = 0;
        wallsDrawn = 0;
        surfacesDrawn = 0;
        spritesDrawn = 0;
        wallRows = 0;
        floorPixels = 0;
        spritePixels = 0;
        wallsSeen = 0;
        surfacesSeen = 0;
        objectsSeen = 0;
        rejects.clear();
        fillWater = 0;                         // DrawDisplay: fillscrnwater cleared
        eyeZone = zoneIndex;
        s.angpos = angle & 8191;               // the angle into angpos
        if (!paced) {
            animate();
        }
        java.util.Arrays.fill(s.screen, (short) 0);

        s.xoff = x;
        s.zoff = z;
        s.yoff = eyeY;
        s.sinval = sine.sin(angle);
        s.cosval = sine.cos(angle);
        if (lookBehind) {
            s.cosval = -s.cosval;              // cosval negated, in 16 bits
            s.sinval = -s.sinval;              // sinval negated, in 16 bits
        }
        noGun = lookBehind;                    // DONTDOGUN set when looking behind
        s.deriveYoffs();

        // xwobxoff and xwobzoff are the head sway resolved along the view, not
        // a function of position: sinval times the sway, a signed 16-by-16
        // multiply, whose top word is then shifted right seven, signed; and the
        // same through cosval, negated. The multiplier is the sway itself, so with no
        // bob both come out zero. Deriving them from xoff and zoff instead
        // anchors the floor to three quarters of the position and makes it slide
        // sideways as the viewer walks.
        int sway = s.xwobble;
        s.xwobXoff = Fixed.mul(s.sinval, sway) >> 23;
        s.xwobZoff = -(Fixed.mul(s.cosval, sway) >> 23);

        s.currentPointBright = lights.points;
        boolean moved = paced && part < 1;
        if (moved) {
            between.show(part);
        }

        Zone here = lv.zone(zoneIndex);

        // the zone's backdrop word, read and passed: nought goes to
        // nobackgraphics, anything else to putinbackdrop. The zone the
        // viewer stands in decides, and it goes down before any room
        backdropPixels = 0;
        if (hd != null) {
            hd.begin(fineX, fineZ, fineY,
                     lookBehind ? fineAngle + SineTable.FULL / 2 : fineAngle);
            if (here.drawBackdrop != 0) {
                hd.backdrop();
            }
        } else if (here.drawBackdrop != 0) {
            backdrop.draw(lookBehind ? (angle + 2048) * 2 : angle * 2);
            backdropPixels = backdrop.pixelsWritten;
        }

        if (rotatedThisFrame == null) {
            rotatedThisFrame = new boolean[lv.numPoints];
        }
        java.util.Arrays.fill(rotatedThisFrame, false);
        for (int pt : here.points) {
            if (pt >= 0 && pt < rotatedThisFrame.length) {
                rotatedThisFrame[pt] = true;
            }
        }
        pointsNotRotated = 0;
        pointsChecked = 0;
        cornersNotRotated = 0;
        cornersChecked = 0;
        floorBlack = 0;
        floorIndexZero = 0;
        connectOutOfRange = 0;
        connectReads = 0;
        java.util.Arrays.fill(columnCovered, false);
        java.util.Arrays.fill(strip.rowsPerColumn, 0);
        clipWindows.clear();
        floorTiles.clear();
        floorShades.clear();
        rotate.rotateLevelPoints(here.points);
        rotate.rotateObjectPoints();
        drawnOnce = true;
        order.run(here.graphics, s.xoff, s.zoff);

        // subroomloop: one word at a time, read back from endoflist
        for (int i = order.orderCount - 1; i >= 0; i--) {
            int zoneNumber = order.finalOrder[i];
            if (zoneNumber < 0 || zoneNumber >= lv.zones.length) {
                break;                              // negative zone: jumpoutofrooms
            }
            Zone target = lv.zone(zoneNumber);
            int splitHeight = target.roofHeight;

            int graphAt = lv.graphics.zoneGraphOffsetsOffset + zoneNumber * 8;
            int lower = g.inRange(graphAt, 8) ? g.s32(graphAt) : 0;
            int upper = g.inRange(graphAt, 8) ? g.s32(graphAt + 4) : 0;

            // finditit: every appearance of this zone, each with its own clips
            for (int e = 0; e < here.graphics.size(); e++) {
                if (here.graphics.get(e).graphNumber() != zoneNumber) {
                    continue;
                }
                if (!applyClips(here, e)) {
                    zonesClippedOut++;
                    continue;
                }
                zonesDrawn++;
                clipWindows.add(new int[]{s.leftClip, s.rightClip, zoneNumber});
                for (int c = Math.max(0, s.leftClip);
                     c < Math.min(EngineState.VIEW_COLUMNS, s.rightClip); c++) {
                    columnCovered[c] = true;
                }
                if (s.yoff >= splitHeight) {
                    if (upper > 0) {
                        doThisRoom(upper, true);
                    }
                    doThisRoom(lower, false);
                } else {
                    doThisRoom(lower, false);
                    if (upper > 0) {
                        doThisRoom(upper, true);
                    }
                }
            }
        }

        if (moved) {
            between.putBack();
        }

        // jumpoutofrooms: the weapon goes on last, over everything
        if (!noGun) {
            if (hd != null) {
                hd.gun(gunSelected, gunFrame);
            } else {
                gun.draw(gunSelected, gunFrame);
            }
            // NOGUNLOOK: the frame counts down after the draw, not before, so a
            // shot shows its first frame in the frame it was fired
            if (!paced) {
                shot.ageGunFrame(1);
                gunFrame = shot.gunFrame;
            }
            gunPixels = gun.pixelsWritten;
        } else {
            gunPixels = 0;
        }
        tintWater();                          // after the gun: it is tinted too
    }

    /**
     * Sets the clip window for one appearance of a zone.
     *
     * The clip list is a run of left clips, a skipped word, then a run of right
     * clips, each ended by a negative. An entry names a point; the routines
     * reject it when that point is behind the eye, and otherwise narrow the
     * window to its projected column -- but only after checking against the
     * connect table that the point really is the near end of its edge, which is
     * what stops a doorway clipping the room it is a doorway into.
     *
     * @return false when nothing of the zone can be seen through this opening
     */
    private boolean applyClips(Zone from, int entry) {
        s.leftClip = 0;                             // leftclip starts at nought
        s.rightClip = EngineState.VIEW_COLUMNS;     // rightclip starts at 96
        if (hd != null) {
            hd.openClip();
        }

        int at = from.clipAt[entry];
        if (at >= 0) {
            // intolcliplop: a negative word goes to outoflcliplop. Any negative ends the
            // run -- and the two runs are separated by -1, with -2 ending the
            // list, so continuing through -1 reads the right-hand clips as
            // left-hand ones and then takes the right-hand ones from the next
            // zone's list entirely.
            while (lv.clips.inRange(at * 2, 2) && lv.clips.s16(at * 2) >= 0) {
                setLeftClip(lv.clips.s16(at * 2));
                at++;
            }
            at++;                                   // one word on, past the marker
            while (lv.clips.inRange(at * 2, 2) && lv.clips.s16(at * 2) >= 0) {
                setRightClip(lv.clips.s16(at * 2));
                at++;
            }
        }

        if (hd != null) {
            return hd.clipIsOpen();
        }
        // shut when leftclip is 96 or more, rightclip negative, or leftclip not
        // below rightclip -- all signed 16-bit compares
        return s.leftClip < EngineState.VIEW_COLUMNS
                && s.rightClip >= 0
                && s.leftClip < s.rightClip;
    }

    /**
     * {@code NEWsetlclip}.
     *
     * Every path here advances the list pointer and returns, so a clip point
     * behind the eye is skipped and the run carries on. Ending the run there
     * would drop every clip after it and leave the window too wide.
     */
    private void setLeftClip(int point) {
        if (point >= lv.numPoints
                || !(hd != null ? hd.inFront(point) : s.depth(point) > 0)) {
            return;
        }
        int other = connect(point, 2);
        boolean linked = other >= 0 && other < lv.numPoints;
        if (hd != null) {
            if (!(linked && hd.columnOf(other) > hd.columnOf(point))) {
                hd.clipLeftAt(point);
            }
            return;
        }
        int column = s.onScreen[point];
        if (linked && s.onScreen[other] > column) {
            return;
        }
        s.leftClip = Math.max(s.leftClip, column);
    }

    /** {@code NEWsetrclip}. */
    private void setRightClip(int point) {
        if (point >= lv.numPoints
                || !(hd != null ? hd.inFront(point) : s.depth(point) > 0)) {
            return;
        }
        int other = connect(point, 0);
        boolean linked = other >= 0 && other < lv.numPoints;
        if (hd != null) {
            if (!(linked && hd.columnOf(other) < hd.columnOf(point))) {
                hd.clipRightAt(point);
            }
            return;
        }
        int column = s.onScreen[point];
        if (linked && s.onScreen[other] < column) {
            return;
        }
        if (column < s.rightClip) {
            s.rightClip = column + 1;
        }
    }

    /**
     * {@code CONNECT_TABLE}: four bytes per point, two point numbers.
     *
     * It lives in the clip file after the last clip list, which is where
     * {@code assignclips} leaves its pointer. The table stops fifteen points
     * short of the point count the header gives in every shipped level, so the
     * read is guarded -- the original would run into whatever follows.
     */
    private int connect(int point, int half) {
        int off = (lv.connectTableAt * 2) + point * 4 + half;
        connectReads++;
        if (!lv.clips.inRange(off, 2)) {
            connectOutOfRange++;
            return -1;
        }
        return lv.clips.s16(off);
    }

    /** {@code dothisroom}: the polygon stream of one room part. */
    private void doThisRoom(int roomOffset, boolean upper) {
        if (roomOffset <= 0 || !g.inRange(roomOffset, 2)) {
            return;
        }
        s.currZone = g.s16(roomOffset);             // the next word of the list, into currzone
        s.doUpper = upper;
        // PointBrightsPtr: CurrentPointBrights, or two bytes on for the upper
        s.currentPointBright = upper ? lights.upperPoints : lights.points;
        Zone zone = s.currZone >= 0 && s.currZone < lv.zones.length
                ? lv.zone(s.currZone) : null;
        // doallz: the word may name an animation rather than be a number
        s.zoneBright = zone == null ? 0
                : lights.of(s.currZone, upper);
        // TOPOFROOM / BOTOFROOM: the part of the room this pass draws
        if (zone != null) {
            s.topOfRoom = upper ? zone.upperRoofHeight : zone.roofHeight;
            s.botOfRoom = upper ? zone.upperFloorHeight : zone.floorHeight;
        }

        objects.currZone = s.currZone;
        objects.doUpper = upper;

        PolyLoop.run(g, roomOffset, g.size(), new PolyLoop.Sink() {
            @Override
            public void wall(BinReader gg, int at, boolean seeThrough) {
                drawWall(gg, at);
            }

            @Override
            public void surface(BinReader gg, int at, int type) {
                drawSurface(gg, at, type);
            }

            @Override
            public void object(BinReader gg, int at) {
                objectsSeen++;
                drawObjects(zone, gg.s16(at));
            }
        });
    }


    /** {@code itsawalldraw} and everything downstream of it. */
    private void drawWall(BinReader gg, int at) {
        wallsSeen++;
        if (hd != null) {
            hd.wall(gg, at);
            wallsDrawn++;
            return;
        }
        for (int pt : new int[]{gg.s16(at), gg.s16(at + 2)}) {
            pointsChecked++;
            if (pt < 0 || pt >= rotatedThisFrame.length || !rotatedThisFrame[pt]) {
                pointsNotRotated++;
            }
        }
        WallDraw.Wall w = wallDraw.read(gg, at);
        if (!w.visible) {
            note("wall:" + w.rejectedBy);
            return;
        }
        if (!subdivide.run(s.rotatedX[w.pointA], s.depth(w.pointA),
                           s.rotatedX[w.pointB], s.depth(w.pointB),
                           w.leftEnd, w.rightEnd,
                           w.leftBright, w.rightBright)) {
            note("wall:subdivide");
            return;
        }
        calc.run(subdivide, w.topOfWall, w.botOfWall, subdivide.multCount);
        WadTexture tex = wallTextures.get(w.textureIndex);
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (CalcAndDraw.Strip st : calc.strips) {
            if (!divide.run(st)) {
                continue;
            }
            if (wallSpans != null) {
                for (int i = 0; i < divide.count; i++) {
                    lo = Math.min(lo, divide.columnAt[i]);
                    hi = Math.max(hi, divide.columnAt[i]);
                }
            }
            strip.run(divide, tex, w);
            wallRows += strip.rowsWritten;
        }
        if (wallSpans != null) {
            wallSpans.add(new int[]{w.pointA, w.pointB, lo, hi,
                                    s.onScreen[w.pointA], s.onScreen[w.pointB],
                                    s.leftClip, s.rightClip, w.textureIndex,
                                    w.topOfWall, w.botOfWall});
        }
        wallsDrawn++;
    }

    /**
     * When not null, each wall drawn adds its two points, the columns it
     * covered, its two projected columns and the clip window -- for tracing a
     * gap between walls.
     */
    public java.util.List<int[]> wallSpans;

    /** {@code fillscrnwater}: nothing, the whole view, or its lower half. */
    public int fillWater;
    public static final int WATER_FULL = 0x0f, WATER_HALF = -1;
    /** {@code PLR1_Roompt}: the zone the eye is in. */
    private int eyeZone = -1;

    /**
     * {@code checkforwater} and the two water tests in {@code itsafloordraw}:
     * a water surface in the viewer's own zone that lies above the eye, or
     * above the room part being drawn, tints the whole view; one exactly at
     * the eye tints the lower half. The tests stand where the original has
     * them, after the room and clip rejections, so a surface turned away
     * before them sets nothing.
     */
    private void noteWater(BinReader gg, int at) {
        if (s.currZone != eyeZone) {
            return;
        }
        int height = gg.s16(at);
        int inRoom = height << 6;
        if (inRoom < s.topOfRoom) {
            fillWater = WATER_FULL;
            return;
        }
        if (inRoom > s.botOfRoom || s.leftClip >= s.rightClip
                || s.botClip - EngineState.CENTRE_Y <= 0) {
            return;
        }
        int below = (short) (height - s.floorYoff);
        if (below == 0) {
            fillWater = WATER_HALF;                 // fillscrnwater set
        } else if (below < 0) {
            fillWater = WATER_FULL;                 // aboveplayer
        }
    }

    /**
     * The tint itself: every colour word masked to its low eight bits, which takes the
     * red out and leaves green and blue. Twenty rows at a time, four blocks
     * for the whole view and two, the lower ones, for half.
     */
    private void tintWater() {
        if (fillWater == 0) {
            return;
        }
        if (hd != null) {
            int from = fillWater > 0 ? 0 : hd.height / 2;
            for (int i = from * hd.width; i < hd.pixels.length; i++) {
                hd.pixels[i] &= 0xff;
            }
            return;
        }
        int from = fillWater > 0 ? 0 : EngineState.VIEW_ROWS / 2;
        for (int row = from; row < EngineState.VIEW_ROWS; row++) {
            int base = s.rowStart(row);
            for (int col = 0; col < EngineState.VIEW_COLUMNS; col++) {
                s.screen[base + EngineState.columnWord(col) / 2] &= 0xff;
            }
        }
    }

    /** {@code itsafloordraw}, both passes. */
    private void drawSurface(BinReader gg, int at, int type) {
        surfacesSeen++;
        if (type == PolyLoop.T_WATER) {
            noteWater(gg, at);
        }
        if (hd != null) {
            hd.surface(gg, at, type == PolyLoop.T_ROOF || type == 9 || type == 11, type == PolyLoop.T_WATER,
                       gouraudFloor, wtan, waterOff);
            surfacesDrawn++;
            return;
        }
        // itsafloor: gourfloor copied from GOURSEL. GOURSEL is set at Start in the
        // RTG build, so a plain floor or ceiling draws Gouraud unless the detail
        // option has been turned down.
        floor.gouraud = gouraudFloor && type != PolyLoop.T_WATER;
        int sides = gg.s16(at + 2);
        for (int i = 0; i <= sides; i++) {
            int pt = gg.s16(at + 4 + i * 2);
            cornersChecked++;
            if (pt < 0 || pt >= rotatedThisFrame.length || !rotatedThisFrame[pt]) {
                cornersNotRotated++;
            }
        }
        // itswater: side code 3 -- the surface is both, seen from either side
        // itsachunkyfloor (seven taken off) and itsabumpyfloor (nine taken off) turn 8..11
        // back into floor and roof; their bump shading is not drawn, and no
        // shipped level uses them
        int kind = type == PolyLoop.T_ROOF || type == 9 || type == 11 ? FloorDraw.ROOF
                 : type == PolyLoop.T_WATER ? FloorDraw.ROOF | FloorDraw.FLOOR
                 : FloorDraw.FLOOR;
        FloorDraw.Setup su = floor.setup(gg, at, kind);
        if (!su.visible) {
            note("surface:" + su.rejectedBy);
            return;
        }
        FloorDraw.Corners c = floor.classifyCorners(gg, at, su);
        if (!FloorDraw.shouldDraw(c)) {
            note("surface:corners");
            return;
        }
        floor.buildSpans(gg, at, su);
        if (!floor.drawIt) {
            note("surface:spans");
            note("  span:bothBehind=" + floor.edgeBothBehind
                 + " badPoint=" + floor.edgeBadPoint
                 + " overflow=" + floor.edgeOverflow
                 + " clipFailed=" + floor.edgeClipFailed
                 + " skipped=" + floor.edgesSkipped
                 + " top=" + floor.top + " bottom=" + floor.bottom);
            return;
        }
        floor.fillRows(su, c);
        if (floor.rows.isEmpty()) {
            note("surface:norows");
            return;
        }

        int after = at + 4 + 2 * (gg.s16(at + 2) + 1);
        int scaleVal = gg.s16(after + 2);
        int whichTile = gg.s16(after + 4);
        int lightType = (short) (gg.s16(after + 6) + s.zoneBright);

        // groundfloor: the eye position becomes a 16.16 value before it is
        // scaled -- the word xoff goes into the top half of a longword whose
        // bottom half is cleared, and the result is stored whole in sxoff, which
        // is a longword here. master.s keeps it a word and shifts it left
        // by eight instead, which leaves the floor's world anchor short by a
        // factor of sixty-five thousand and makes the texture swim as the
        // viewer moves or turns.
        s.sxoff = FloorDraw.scaled((short) (s.xoff + s.xwobZoff) << 16, scaleVal);
        s.szoff = FloorDraw.scaled((short) (s.zoff + s.xwobXoff) << 16, scaleVal);

        if (type == PolyLoop.T_WATER) {
            floor.writeIndices(floorTexture, su, scaleVal, whichTile,
                               waterTexture, waterOff);
        } else {
            floor.writeIndices(floorTexture, su, scaleVal, whichTile);
        }
        if (type == PolyLoop.T_WATER) {
            // itswater: the surface ripples what lies under it rather than
            // painting over it, so nothing is drawn here first.
            floor.rippleWater(su, wtan);
            floorPixels += floor.coloursWritten;
            surfacesDrawn++;
            return;
        }
        if (floor.gouraud) {
            floor.convertIndicesGouraud(floorTexture, su);
        } else {
            floor.convertIndices(floorTexture, su, lightType);
        }
        floorPixels += floor.coloursWritten;
        floorBlack += floor.coloursBlack;
        floorIndexZero += floor.indexZero;
        floorTiles.merge(whichTile, 1, Integer::sum);
        floorShades.merge(lightType, 1, Integer::sum);
        surfacesDrawn++;
    }

    /** {@code itsanobject}: the room part selects the sprites' clip heights. */
    private void drawObjects(Zone zone, int part) {
        if (zone == null) {
            return;
        }
        // TOPOFROOM and BOTOFROOM as the room loop left them, so an object on
        // the upper storey is clipped against that storey and not the lower one.
        int top = s.topOfRoom;
        int bottom = s.botOfRoom;
        if (part == ObjDraw.BEFORE_WATER || part == ObjDraw.AFTER_WATER) {
            int water = zone.waterHeight;
            // water below yoff, a signed longword compare: .abovefirst, the water
            // above the eye
            boolean aboveFirst = water < s.yoff;
            if (part == ObjDraw.BEFORE_WATER) {
                top = aboveFirst ? zone.roofHeight : water;
                bottom = aboveFirst ? water : zone.floorHeight;
            } else {
                top = aboveFirst ? water : zone.roofHeight;
                bottom = aboveFirst ? zone.floorHeight : water;
            }
        }
        objects.run(lv.objects, top, bottom);
        spritesDrawn += objects.drawn;
        spritePixels += objects.pixelsWritten;
    }
}
