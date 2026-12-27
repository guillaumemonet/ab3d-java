package ab3d;

import ab3d.data.Border;
import ab3d.data.Controls;
import ab3d.data.FloorTexture;
import ab3d.data.GameData;
import ab3d.data.GunData;
import ab3d.data.Level;
import ab3d.data.SineTable;
import ab3d.data.SpriteBank;
import ab3d.data.WallTextures;
import ab3d.game.Hud;
import ab3d.game.Noise;
import ab3d.game.KeyMap;
import ab3d.game.Shell;
import ab3d.game.Player;
import ab3d.engine.EngineState;
import ab3d.engine.Engine;
import ab3d.render.Framebuffer;
import ab3d.render.PortalRenderer;

import ab3d.game.SoundOut;
import fr.eloane.kit.display.Button;
import fr.eloane.kit.display.Frame;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.Pad;


/**
 * Alien Breed 3D, rendered by the original software rasterizer logic and put on
 * screen by the kit: its window on a PC ({@code ab3d.desktop.Main}), its game
 * screen on Android.
 *
 * The kit's job is deliberately small: it calls {@link #step} fifty times a
 * second, in time with the screen, hands over the pad and, on a PC, the keys,
 * and shows the picture {@link #frame} returns. Everything inside the picture is
 * computed on the CPU.
 *
 * How fine the view is drawn follows {@code -Dab3d.res=N}: the original's is
 * ninety-six by eighty, and N multiplies both without touching the field of
 * view. One is the original picture, pixel for pixel.
 */
public final class Ab3dGame implements fr.eloane.kit.display.Game {

    /**
     * The screen the original describes, read off three independent places.
     *
     * The status picture is three hundred and twenty across and ninety-six deep.
     * The border sprites sit at horizontal positions sixty-four and a hundred
     * and ninety-two and are sixty-four pixels wide, so they take the two edges
     * and leave a hundred and ninety-two between them -- which is the engine's
     * ninety-six columns doubled. And they run from line fifty-two to line two
     * hundred and twelve, a hundred and sixty lines, which is its eighty rows
     * doubled. So the whole display is a PAL screen: view and borders over the
     * panel, and every part of it a whole multiple of what the engine draws.
     */
    private static final int SCREEN_WIDTH = 320;
    private static final int PANEL_HEIGHT = 96;
    private static final int VIEW_HEIGHT = 160;
    private static final int SCREEN_HEIGHT = VIEW_HEIGHT + PANEL_HEIGHT;
    /** {@code borders}: 52 in the high byte, 64 in the low -- where the view starts across. */
    private static final int VIEW_LEFT = 64;
    private static final int VIEW_WIDTH = 192;
    /**
     * {@code -Dab3d.res=N}: how many times finer than the original's ninety-six
     * by eighty the view is drawn when the menu says EXTENDED. The window shows
     * each of the original's pixels as a block of six, so six gives every pixel
     * of the window its own. Given on the command line it also decides which of
     * the two the game starts with: one is the original picture exactly.
     */
    private static final Integer ASKED_RESOLUTION = Integer.getInteger("ab3d.res");
    private static final int RESOLUTION = ASKED_RESOLUTION == null || ASKED_RESOLUTION < 2
            ? 6 : Math.min(12, ASKED_RESOLUTION);

    /**
     * {@code -Dab3d.pace=N}: how many ticks of the screen, fifty to the second,
     * one pass of the game takes. The original took as long as its picture took
     * to draw, and was made to look right at that: three is about what it managed.
     */
    private static final int PASS_TICKS =
            Math.max(1, Math.min(15, Integer.getInteger("ab3d.pace", 3)));
    /** How much finer the picture sent to the card is than the PAL screen. */
    private static final int FINE = (RESOLUTION + 1) / 2;

    /** The composite screen: the view and its borders, the status panel below. */
    private byte[] screen;
    private Hud panel;
    /**
     * {@code Energy} and {@code Ammo}, which jg.s reads afresh every frame:
     * {@code PLR1_energy} copied into {@code Energy}, and the ammunition from the
     * first word of the selected gun's own record, shifted right three bits as a
     * signed 16-bit value.
     *
     * Medikits and ammunition clips move them. Nothing takes them down yet,
     * because that needs the shooting, but the path from the object to the bar
     * is the original's throughout.
     */
    private int energy = Border.ENERGY_MAX, ammo = Border.AMMO_MAX;
    /** The title screen and the option screens, up until the level starts. */
    private Shell shell;
    /** {@code ENDZONES}: the room that finishes each level. */
    private ab3d.data.EndZones endZones;
    /** {@code MakeSomeNoise} and the four channels it writes to. */
    private Noise noise;

    private String levelName = "level_a";

    private Level level;
    private Player player;
    private PortalRenderer renderer;
    /** The transcribed chain, used unless -Dab3d.renderer=old is given. */
    private Engine frame;
    private boolean useTranscribed = !"old".equals(System.getProperty("ab3d.renderer"));

    /**
     * {@code -Dab3d.tell=hurt}: say on the console every time energy changes.
     *
     * The damage path is hard to follow from inside the game: this prints the
     * one number that tells where a fault seen while playing comes from.
     */
    private static final boolean TELL_HURT =
            "hurt".equals(System.getProperty("ab3d.tell"));

    /**
     * {@code -Dab3d.tell=door}: say what every press of the operate key meets.
     *
     * A door opens when the move into its wall is refused and the refusal sets
     * the word at offset fourteen of the wall's own line, which the door reads and clears in
     * the same frame. Three separate things can stop that: standing in a
     * different zone from the door, not actually being pushed into the wall, and
     * the door wanting a condition bit that is not set. From inside the game
     * they look identical, so this prints which it is.
     */
    private static final boolean TELL_DOOR =
            "door".equals(System.getProperty("ab3d.tell"));
    private SineTable sine;
    private Framebuffer framebuffer;

    /** The picture shown, {@code 0xRRGGBB}, the PAL screen made {@link #FINE} times finer. */
    private final int[] picture = new int[SCREEN_WIDTH * FINE * SCREEN_HEIGHT * FINE];
    private final Frame shown = new Frame(picture, SCREEN_WIDTH * FINE, SCREEN_HEIGHT * FINE);
    /** A step has run since the picture was last made. */
    private boolean stale = true;
    /** The view in twelve-bit colour, when it has to be gathered from elsewhere. */
    private final short[] plainView =
            new short[EngineState.VIEW_COLUMNS * EngineState.VIEW_ROWS];

    /** {@code KeyMap}: which raw keys are down. */
    private final KeyMap keys = new KeyMap();
    /**
     * {@code CONTROLBUFFER}: which raw key each action is bound to.
     *
     * The shell owns it, because {@code CHANGECONTROLS} is a menu screen and
     * writes into the same buffer the game reads. Two copies would let a
     * rebinding show on the screen and change nothing in play.
     */
    private Controls controls;
    /** {@code PLR1_SPCTAP}: set on the press, cleared once the doors have seen it. */
    private boolean spaceTapped;
    /** {@code OldSpace}: so a held key opens a door once rather than every frame. */
    private boolean oldSpace;
    /** {@code PLR1_fire} and {@code PLR1_clicked}, from PLR1CONTROL.s. */
    private boolean oldFire;

    /** The PC screen, {@link #FINE} picture pixels to each of the Amiga's. */
    public static final Geometry GEOMETRY =
            new Geometry(SCREEN_WIDTH * FINE, SCREEN_HEIGHT * FINE, FINE);

    /** Where the sound goes; null for none. */
    private final SoundOut soundOut;

    /**
     * @param levelName the level to load first ({@code level_a} to {@code level_p}), or null
     * @param soundOut  where the sound goes, or null for a silent game
     */
    public Ab3dGame(String levelName, SoundOut soundOut) {
        if (levelName != null) {
            this.levelName = levelName;
        }
        this.soundOut = soundOut;
    }

    /** Reads the game data from the disks mounted by {@link GameData#use}. */
    public void init() {
        framebuffer = new Framebuffer(FINE);
        try {
            GameData game = GameData.fromSystemProperty();
            level = Level.load(game, levelName);
            sine = SineTable.load(game);
            panel = new Hud(game);
            noise = new Noise(ab3d.data.Samples.load(game), soundOut);
            if (!noise.open()) {
                System.out.println("no audio output; the game runs silent");
            }
            shell = new Shell(game);
            endZones = ab3d.data.EndZones.load(game);
            controls = shell.controls;
            shell.setExtended(ASKED_RESOLUTION == null
                    ? ab3d.game.Setup.extendedGraphics() : ASKED_RESOLUTION > 1);
            shell.setLevel(levelName.charAt(levelName.length() - 1) - 'a');
            if (useTranscribed) {
                frame = newEngine(game);
            } else {
                renderer = new PortalRenderer(level, sine, new WallTextures(game),
                        FloorTexture.load(game), new SpriteBank(game), framebuffer);
            }
            player = new Player(level);
            if (frame != null) {
                player.collision = frame.collision;
            }
        } catch (Exception e) {
            throw new RuntimeException("Les données du jeu n'ont pas pu être lues "
                    + "sur les disquettes.", e);
        }
        screen = new byte[SCREEN_WIDTH * SCREEN_HEIGHT * 4];
    }

    @Override
    public void paused(boolean on) {
        if (noise != null) {
            noise.pause(on);
        }
    }

    @Override
    public void close() {
        if (noise != null) {
            noise.close();
        }
    }

    /** A key of the window, repeats left out, on the window's own thread. */
    /**
     * A key of the keyboard, already turned into its Amiga raw code, repeats left
     * out; called on the same thread as {@link #step}.
     */
    public void key(int raw, boolean pressed) {
        keys.set(raw, pressed);
        if (!pressed || raw < 0) {
            return;
        }
        if (shell != null && shell.state != Shell.State.PLAY) {
            menuKey(raw);
            return;
        }
        gameKey(raw);
    }

    /** A key going down during play. */
    private void gameKey(int raw) {
        if (raw == RAW_ESC) {
            // the Escape key's byte set: MASTERQUITTING set, back to the menu, no jingle,
            // no password (endnomusic)
            paused = false;
            shell.quitLevel();
            return;
        }
        if (raw == RAW_P) {
            // the P key's byte: the game stops until P again, or fire, is pressed
            paused = !paused;
            keys.take(raw);
            return;
        }
        if (paused && raw == controls.key(Controls.Action.FIRE)) {
            paused = false;                         // fire pressed (bit seven of the CIA port low) leaves .waitpress
            keys.take(raw);
            return;
        }
        if (raw == controls.key(Controls.Action.DUCK)) {
            player.toggleDuck();                    // its key byte cleared: once only
            keys.take(raw);
        }
        // pickweap: the number keys one to five, through GUNVALS -- which is
        // 0, 7, 1, 4, 2, not the slots in order -- and only for a gun the
        // player actually has, which is what the gotgun byte says
        if (raw >= 0x01 && raw <= GunData.GUNVALS.length && useTranscribed) {
            int slot = GunData.GUNVALS[raw - 1];
            if (frame.gunData.has(slot)) {             // the gotgun byte, offset seven of its entry
                frame.gunSelected = slot;      // PLR1_GunFrame is left alone
            }
        }
    }

    /**
     * {@code CHECKMENU}: up and down move without wrapping, and the fire
     * button or the space bar chooses.
     *
     * The screens this cannot yet go to -- the controls, the credits and the
     * password -- are left where the original leaves them, as separate entries
     * of {@code MENUDATA}; showing one and coming back is all that is missing.
     */
    private void menuKey(int raw) {

        if (shell.waitingForKey()) {
            shell.bindKey(raw);                     // the raw code as a byte into the action's slot
            return;
        }
        if (shell.typingPassword()) {
            switch (raw) {
                case RAW_RETURN, RAW_ESC -> shell.cancelPassword();
                case RAW_BACKSPACE, RAW_DEL -> shell.backspace();
                default -> {
                    String name = controls.name(raw).trim();
                    if (name.length() == 1) {
                        shell.type(name.charAt(0));
                    }
                }
            }
            if (shell.levelChanged) {
                shell.levelChanged = false;
                loadLevel(shell.levelFile());
            }
            return;
        }
        switch (raw) {
            case RAW_UP -> shell.up();
            case RAW_DOWN -> shell.down();
            case RAW_ESC -> shell.show("ONEPLAYERMENU_TXT");
            case RAW_SPACE, RAW_RETURN, RAW_ENTER -> {
                switch (shell.select()) {
                    case PLAY -> {
                        if (noise != null) {
                            noise.music.stop();      // mt_end
                        }
                        // playgame: PLOPT takes MAXLEVEL, and SETPLAYERS makes
                        // the file name from it. A level won moved MAXLEVEL on,
                        // so the one loaded may not be the one just played.
                        loadLevel(shell.levelFile());
                        shell.state = Shell.State.PLAY;
                    }
                    case PASSWORD -> shell.startPassword();
                    case CREDITS -> shell.show("CREDITMENU_TXT");
                    case CONTROLS -> shell.show("CONTROL_TXT");
                    case GRAPHICS -> changeGraphics();
                    default -> { }
                }
            }
            default -> { }
        }
    }

    /**
     * The pad in the menus: up and down move, fire or the second button chooses,
     * SELECT goes back -- the same as the keys.
     */
    private void menuPad(Pad pad) {
        if (pad.pressed(Button.UP)) {
            menuKey(RAW_UP);
        } else if (pad.pressed(Button.DOWN)) {
            menuKey(RAW_DOWN);
        } else if (pad.pressed(Button.FIRE) || pad.pressed(Button.FIRE2)) {
            menuKey(RAW_RETURN);
        } else if (pad.pressed(Button.SELECT)) {
            menuKey(RAW_ESC);
        }
    }

    /**
     * The pad during play (touch pad, gamepad): each button holds the key its
     * action is bound to, so a rebinding in CONTROL OPTIONS follows.
     *
     * Directions walk and turn, FIRE fires, FIRE2 opens doors and works lifts
     * and switches, L and R sidestep, Y runs, X takes the next gun the player
     * has, START pauses and SELECT leaves the level.
     */
    private void playPad(Pad pad) {
        hold(pad, Button.UP, Controls.Action.FORWARD);
        hold(pad, Button.DOWN, Controls.Action.BACKWARD);
        hold(pad, Button.LEFT, Controls.Action.TURN_LEFT);
        hold(pad, Button.RIGHT, Controls.Action.TURN_RIGHT);
        hold(pad, Button.FIRE, Controls.Action.FIRE);
        hold(pad, Button.FIRE2, Controls.Action.OPERATE);
        hold(pad, Button.L, Controls.Action.SIDESTEP_LEFT);
        hold(pad, Button.R, Controls.Action.SIDESTEP_RIGHT);
        hold(pad, Button.Y, Controls.Action.RUN);
        if (pad.pressed(Button.START)) {
            gameKey(RAW_P);
        } else if (pad.pressed(Button.SELECT)) {
            gameKey(RAW_ESC);
        } else if (paused && pad.pressed(Button.FIRE)) {
            paused = false;                         // fire leaves .waitpress, as the key does
        } else if (pad.pressed(Button.X) && useTranscribed) {
            nextGun();
        }
    }

    private void hold(Pad pad, Button b, Controls.Action action) {
        keys.pad(controls.key(action), pad.held(b));
    }

    /** The next gun the player has, in the order of the number keys. */
    private void nextGun() {
        int at = 0;
        for (int i = 0; i < GunData.GUNVALS.length; i++) {
            if (GunData.GUNVALS[i] == frame.gunSelected) {
                at = i;
            }
        }
        for (int n = 1; n <= GunData.GUNVALS.length; n++) {
            int slot = GunData.GUNVALS[(at + n) % GunData.GUNVALS.length];
            if (frame.gunData.has(slot)) {
                frame.gunSelected = slot;
                return;
            }
        }
    }

    /** The menu's own line: the original's picture, or the finer one. */
    private void changeGraphics() {
        shell.setExtended(!shell.extended());
        ab3d.game.Setup.saveExtendedGraphics(shell.extended());
        if (frame != null) {
            try {
                frame.setResolution(shell.extended() ? RESOLUTION : 1);
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }
    }

    /**
     * Loads another level, as {@code PLAYTHEGAME} does when it comes back round.
     *
     * The port has four of the sixteen the password can name, so a level that is
     * not on the disk leaves the one already loaded in place rather than failing
     * -- the menu will still be showing its name, which is the honest state of
     * things: the name comes from {@code LEVEL_OPTS}, the level from the disk.
     */
    private void loadLevel(String name) {
        if (name.equals(levelName) && frame != null && player != null
                && frame.objectHandler.energy > 0) {
            return;                       // already loaded and still playable
        }
        try {
            GameData game = GameData.fromSystemProperty();
            Level next = Level.load(game, name);
            level = next;
            levelName = name;
            player = new Player(level);
            passTicks = 0;
            energy = Border.ENERGY_MAX;
            if (useTranscribed) {
                frame = newEngine(game);
                player.collision = frame.collision;
                carryStats(shell.carried);
            }
        } catch (Exception e) {
            // not on this disk; the menu keeps naming it, nothing else changes
        }
    }

    /** What the doors of the player's zone look like at the moment of a press. */
    private void tellDoors() {
        int zone = player.camera.zone;
        int found = 0;
        for (ab3d.engine.Doors.Door d : frame.doors.doors) {
            if (d.zone != zone) {
                continue;
            }
            found++;
            boolean flagged = false;
            for (int[] w : d.walls) {
                int line = w[0];
                if (line >= 0 && line < level.floorLines.length
                        && level.data.s16(level.floorLine(line).offset + 14) != 0) {
                    flagged = true;
                }
            }
            boolean satisfied = (d.conditions & frame.conditions) == d.conditions;
            System.err.printf(
                    "porte zone %d : declencheur $%x, veut conditions $%x, "
                    + "on a $%x -> %s ; mur touche : %s ; hauteur %d (%d..%d)%n",
                    d.zone, d.trigger, d.conditions, frame.conditions,
                    satisfied ? "ouvrable" : "VERROUILLEE",
                    flagged ? "oui" : "non",
                    d.height, d.bottom, d.top);
        }
        if (found == 0) {
            System.err.printf("aucune porte dans la zone %d (conditions $%x)%n",
                              zone, frame.conditions);
        }
    }

    /** Amiga raw codes the menus and the game test directly. */
    private static final int RAW_ESC = 0x45, RAW_P = 0x19, RAW_SPACE = 0x40, RAW_BACKSPACE = 0x41,
            RAW_ENTER = 0x43, RAW_RETURN = 0x44, RAW_DEL = 0x46, RAW_UP = 0x4c, RAW_DOWN = 0x4d;
    /** {@code PAUSEOPTS}: the game held until P, or fire, is pressed again. */
    private boolean paused;

    /**
     * One vertical blank: the window calls this fifty times a second.
     *
     * {@code PLR1_keyboard_control} runs in every one, and the main loop takes
     * a pass once {@link #PASS_TICKS} of them have built up.
     */
    @Override
    public void step(Pad pad) {
        stale = true;
        if (shell.state != Shell.State.PLAY) {
            menuPad(pad);
            shell.tick();
            return;
        }
        playPad(pad);
        // TempFrames: how many vertical blanks the controls ran this frame.
        // None means the screen is redrawn and nothing else happens -- the
        // original's main loop cannot outrun the vertical blank, so every frame
        // of its own has at least one, and a door needs the player to have
        // moved in the frame the key is tapped
        if (paused) {
            return;                                 // the vertical blank owes nothing
        }
        int ticks = update();

        // PLR1_alwayskeys: the operate key counts once per press, not per frame
        boolean operate = keys.down(controls.key(Controls.Action.OPERATE));
        if (operate && !oldSpace) {
            spaceTapped = true;
        }
        oldSpace = operate;

        if (useTranscribed && ticks > 0) {
            // PLR1CONTROL.s: fire is the key held, clicked is the frame it went down
            boolean fire = keys.down(controls.key(Controls.Action.FIRE));
            firePressed |= fire && !oldFire;
            oldFire = fire;
            passTicks += ticks;
            frame.lookBehind = keys.down(controls.key(Controls.Action.LOOK_BEHIND));
            frame.updateSwitches(ticks, player.camera.x, player.camera.z, spaceTapped);
            if (TELL_DOOR && spaceTapped) {
                tellDoors();
            }
            frame.updateDoors(ticks, spaceTapped, player.camera.zone);
            frame.updateLifts(ticks, player.camera.zone, spaceTapped);
            int wasEnergy = frame.objectHandler.energy;
            if (passTicks >= PASS_TICKS) {
                // la touche telle qu'elle est au passage, et l'appui depuis le précédent : une
                // arme qui tire tenue ne voit pas un appui bref déjà relâché, comme l'original
                pass(fire);
            }
            energy = frame.objectHandler.energy;
            if (TELL_HURT && energy != wasEnergy) {
                System.err.printf("energie %d -> %d (%+d), %d morsures, "
                                  + "%d tirs, zone %d%n",
                                  wasEnergy, energy, energy - wasEnergy,
                                  frame.enemies.bites, frame.enemies.shots,
                                  player.camera.zone);
            }
            ammo = frame.gunData.shownAmmo(frame.gunSelected);

            // The whole win condition: the zone equal to the level's 16-bit
            // entry in ENDZONES goes to end. Losing is PLR1_energy at or below
            // nought, signed 16-bit, going to the same end, and the two meet
            // there -- only Energy above nought (wevewon) tells them apart
            // once they are there.
            boolean atEnd = player.camera.zone == endZones.of(shell.maxLevel);
            // Energy above nought, signed, for wevewon: reaching the end with no energy left
            // is still a loss
            boolean won = atEnd && energy > 0;
            if (atEnd || energy <= 0) {
                shell.endLevel(won, playerState());
                // wevewon and wevelost: each has its own module, and both set
                // UseAllChannels -- the jingles take all four voices, where the
                // music during a level only ever has two
                playJingle(won ? "welldone" : "gameover");
            }
            spaceTapped = false;
        }
    }

    /** The picture to show: made again only when a step has run since the last one. */
    @Override
    public Frame frame() {
        if (!stale) {
            return shown;
        }
        stale = false;
        if (shell.state != Shell.State.PLAY) {
            java.util.Arrays.fill(screen, (byte) 0);
            shell.draw(screen, SCREEN_WIDTH * 4);
            present(null, 0, 0);
            return shown;
        }
        if (useTranscribed) {
            double[] e = eye();
            frame.part = Math.min(1, passTicks / (double) PASS_TICKS);
            frame.sway(player.xwobble);
            frame.render(player.camera.zone, e[0], e[1], e[2], e[3]);
        } else {
            renderer.render(framebuffer, player.camera);
        }
        panel.setKeys(useTranscribed ? frame.conditions : 0);
        panel.setBars(energy, ammo);
        drawBorders();
        drawPanel();

        if (!useTranscribed) {
            present(framebuffer.pixels, framebuffer.width, framebuffer.height);
        } else if (frame.hd() != null) {
            present(frame.hd().pixels, frame.hd().width, frame.hd().height);
        } else {
            gatherView(frame.state());
            present(plainView, EngineState.VIEW_COLUMNS, EngineState.VIEW_ROWS);
        }
        return shown;
    }

    /** Ticks since the last pass of the game, and whether fire went down in them. */
    private int passTicks;
    private boolean firePressed;

    /** One pass of the original's main loop, over the ticks since the last one. */
    private void pass(boolean fire) {
        int ticks = Math.min(passTicks, ab3d.engine.Engine.MAX_PASS_TICKS);   // TempFrames
        frame.walkTicks = passTicks;
        frame.startPass(ticks);
        frame.playerHeight = player.height;
        frame.playerBob = player.bob();
        // Player1Shot is the first thing objmoveanim does
        frame.firePlayer(fire, firePressed, ticks, player.camera.x,
                         player.camera.z, player.camera.yoff, player.height,
                         player.camera.angle, player.camera.zone, player.stoodInTop);
        frame.updateObjects(player.camera.zone, player.camera.x, player.camera.z,
                            player.camera.yoff, player.stoodInTop, ticks,
                            player.camera.angle);
        frame.armObjects(player.camera.zone);
        // USEPLR1 takes what the enemies did
        frame.objectHandler.energy = frame.usePlayer(frame.objectHandler.energy);
        passTicks = 0;
        firePressed = false;
    }

    /**
     * {@code welldone} made {@code mt_data}, {@code UseAllChannels} set, then {@code mt_init}.
     *
     * Neither jingle is gated on the preference byte that keeps the background
     * music silent, so these are the two pieces of music this build actually
     * plays.
     */
    private void playJingle(String name) {
        if (noise == null) {
            return;
        }
        try {
            ab3d.data.Module m = ab3d.data.Module.load(
                    GameData.fromSystemProperty(), name);
            if (m.isProTracker()) {
                noise.music.init(m, true);
            }
        } catch (Exception e) {
            // no module on this disk: the level still ends, just quietly
        }
    }

    /**
     * What {@code CALCPASSWORD} needs: the state the level is being left in.
     *
     * Only the ammunition of the five guns the password carries, which are the
     * ones the table reads at nought, one, two, four and seven.
     */
    /**
     * {@code GETSTATS}: energy, the four guns the password names and the
     * ammunition of five, from the last password, onto the new level. The
     * other guns keep what {@code DEFAULTGAME} gave them.
     */
    private void carryStats(ab3d.game.Password.State got) {
        if (got == null) {
            return;                                 // DEFAULTGAME's own state
        }
        energy = got.energy();
        frame.objectHandler.energy = energy;       // into PLR1_energy
        int[] flagged = {1, 2, 4, 7};               // the original's bits 7, 6, 5, 4
        for (int i = 0; i < flagged.length; i++) {
            boolean has = (got.gunFlags() >> (3 - i) & 1) != 0;
            frame.gunData.setByte(flagged[i], GunData.GOT_GUN, has ? 0xff : 0);
        }
        int[] slots = {0, 1, 2, 4, 7};
        for (int i = 0; i < slots.length; i++) {
            frame.gunData.setWord(slots[i], GunData.AMMO, got.gunAmmo()[i]);
        }
    }

    private ab3d.game.Password.State playerState() {
        int[] ammo = new int[5];
        int[] slots = {0, 1, 2, 4, 7};
        for (int i = 0; i < slots.length; i++) {
            ammo[i] = frame.gunData.unsigned(slots[i], GunData.AMMO);
        }
        return new ab3d.game.Password.State(
                energy, shell.maxLevel,
                (frame.gunData.has(1) ? 8 : 0) | (frame.gunData.has(2) ? 4 : 0)
                | (frame.gunData.has(4) ? 2 : 0) | (frame.gunData.has(7) ? 1 : 0),
                ammo);
    }

    private Engine newEngine(GameData game) throws java.io.IOException {
        Engine e = new Engine(level, game);
        e.setSound(noise);
        e.setResolution(shell.extended() ? RESOLUTION : 1);
        return e;
    }

    /**
     * Makes the picture to show: the screen made finer, with the view in the
     * middle of it at its own resolution.
     *
     * @param view twelve-bit colours in plain rows, or null for the screen alone
     */
    private void present(short[] view, int columns, int rows) {
        int width = SCREEN_WIDTH * FINE;
        int left = VIEW_LEFT * FINE, wide = VIEW_WIDTH * FINE, tall = VIEW_HEIGHT * FINE;
        for (int y = 0, at = 0; y < SCREEN_HEIGHT * FINE; y++) {
            int from = y / FINE * SCREEN_WIDTH * 4;
            for (int x = 0; x < SCREEN_WIDTH; x++, from += 4) {
                int c = (screen[from] & 0xff) << 16 | (screen[from + 1] & 0xff) << 8
                        | screen[from + 2] & 0xff;
                for (int i = 0; i < FINE; i++) {
                    picture[at++] = c;
                }
            }
            if (view != null && y < tall) {
                int row = y * rows / tall * columns;
                int out = y * width + left;
                for (int x = 0; x < wide; x++) {
                    int c = view[row + x * columns / wide];
                    picture[out++] = (c >> 8 & 0xf) * 17 << 16 | (c >> 4 & 0xf) * 17 << 8
                            | (c & 0xf) * 17;
                }
            }
        }
    }

    /**
     * The two border sprites down the edges, over the same lines as the view.
     *
     * Colour zero is the sprites' transparent one, and here it is simply black:
     * there is nothing behind them to show through, since the view does not
     * reach that far.
     */
    private void drawBorders() {
        int[] pal = panel.border.palette;
        int dst = SCREEN_WIDTH * 4;
        for (int pair = 0; pair < 2; pair++) {
            byte[] px = panel.border.pixels(pair);
            int x0 = pair == 0 ? 0 : VIEW_LEFT + VIEW_WIDTH;
            for (int y = 0; y < VIEW_HEIGHT; y++) {
                int at = y * dst + x0 * 4;
                for (int x = 0; x < Border.WIDTH; x++) {
                    int c = pal[px[y * Border.WIDTH + x] & 0xf];
                    screen[at++] = (byte) (c >> 16);
                    screen[at++] = (byte) (c >> 8);
                    screen[at++] = (byte) c;
                    screen[at++] = (byte) 0xff;
                }
            }
        }
    }

    /** The status panel under it, one pixel of the picture to one of the screen. */
    private void drawPanel() {
        byte[] px = panel.pixels();
        int[] pal = panel.palette();
        int dst = SCREEN_WIDTH * 4;
        for (int y = 0; y < PANEL_HEIGHT; y++) {
            int at = (VIEW_HEIGHT + y) * dst;
            for (int x = 0; x < SCREEN_WIDTH; x++) {
                int c = pal[px[y * Hud.WIDTH + x] & 0xff];
                screen[at++] = (byte) (c >> 16);
                screen[at++] = (byte) (c >> 8);
                screen[at++] = (byte) c;
                screen[at++] = (byte) 0xff;
            }
        }
    }

    /** The original's view out of its copper layout, into plain rows. */
    private void gatherView(EngineState st) {
        for (int row = 0, at = 0; row < EngineState.VIEW_ROWS; row++) {
            int base = st.rowStart(row);
            for (int col = 0; col < EngineState.VIEW_COLUMNS; col++) {
                plainView[at++] = st.screen[base + EngineState.columnWord(col)];
            }
        }
    }

    /**
     * The movement half of {@code PLR1CONTROL.s}, read through {@code KeyMap}.
     *
     * The sidestep swap is the original's: while the force-sidestep key is held,
     * {@code templeftkey} and {@code temprightkey} take the sidestep keys' place
     * and the turn keys are set to two hundred and fifty-five -- a code no key
     * has, so turning simply stops rather than being tested for.
     */
    private int update() {

        int left = controls.key(Controls.Action.TURN_LEFT);
        int right = controls.key(Controls.Action.TURN_RIGHT);
        int stepLeft = controls.key(Controls.Action.SIDESTEP_LEFT);
        int stepRight = controls.key(Controls.Action.SIDESTEP_RIGHT);
        if (keys.down(controls.key(Controls.Action.FORCE_SIDESTEP))) {
            stepLeft = left;
            stepRight = right;
            left = 255;                             // templeftkey set to 255
            right = 255;
        }

        // The keys are read in the vertical blank, fifty times a second, and
        // the main loop takes whatever has built up: the window calls step once
        // for each of them.
        boolean fwd = keys.down(controls.key(Controls.Action.FORWARD));
        boolean back = keys.down(controls.key(Controls.Action.BACKWARD));
        boolean running = keys.down(controls.key(Controls.Action.RUN));
        player.tick();                              // PLR1_alwayskeys
        player.controlTick(sine, fwd, back, keys.down(left), keys.down(right),
                           keys.down(stepLeft), keys.down(stepRight),
                           running, noise);
        // the move through the walls once a tick: what the original does
        // when its main loop keeps up with the vertical blank
        player.applyMove(sine, noise);
        return 1;
    }

    /**
     * The eye to draw from: where the last tick left it.
     *
     * The window keeps the steps in time with the screen, fifty to the second
     * or a whole fraction of its rate, so there is nothing to draw between two
     * ticks.
     */
    private double[] eye() {
        ab3d.game.Camera c = player.camera;
        return new double[]{c.x, c.z, c.yoff, c.angle};
    }
}
