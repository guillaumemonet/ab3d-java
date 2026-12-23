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

import com.jme3.app.SimpleApplication;
import com.jme3.font.BitmapText;
import ab3d.game.GpuCheck;
import com.jme3.input.KeyInput;
import com.jme3.input.RawInputListener;
import com.jme3.input.event.JoyAxisEvent;
import com.jme3.input.event.JoyButtonEvent;
import com.jme3.input.event.KeyInputEvent;
import com.jme3.input.event.MouseButtonEvent;
import com.jme3.input.event.MouseMotionEvent;
import com.jme3.input.event.TouchEvent;
import com.jme3.system.AppSettings;
import com.jme3.texture.Image;
import com.jme3.texture.Texture;
import com.jme3.texture.Texture2D;
import com.jme3.texture.image.ColorSpace;
import com.jme3.ui.Picture;
import com.jme3.util.BufferUtils;

import java.nio.ByteBuffer;
import java.util.HashSet;
import java.util.Set;

/**
 * Alien Breed 3D, rendered by the original software rasterizer logic and put on
 * screen through jMonkeyEngine.
 *
 * jME's job here is deliberately small: open a window, own the input, and blit
 * one texture. Everything inside the view is computed on the CPU.
 *
 * How fine the view is drawn follows {@code -Dab3d.res=N}: the original's is
 * ninety-six by eighty, and N multiplies both without touching the field of
 * view. One is the original picture, pixel for pixel.
 */
public final class Ab3dGame extends SimpleApplication
        implements RawInputListener {

    /** Roughly how wide the window should be, before rounding to a whole scale. */
    private static final int TARGET_WINDOW_WIDTH = 1152;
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
     * The key code for each letter, A to Z.
     *
     * jME's codes are the keyboard's own scan codes, which run along the rows
     * rather than through the alphabet, so the letters are named one by one
     * instead of counted from {@code KEY_A}.
     */
    private static final int[] LETTER_KEYS = {
        KeyInput.KEY_A, KeyInput.KEY_B, KeyInput.KEY_C, KeyInput.KEY_D,
        KeyInput.KEY_E, KeyInput.KEY_F, KeyInput.KEY_G, KeyInput.KEY_H,
        KeyInput.KEY_I, KeyInput.KEY_J, KeyInput.KEY_K, KeyInput.KEY_L,
        KeyInput.KEY_M, KeyInput.KEY_N, KeyInput.KEY_O, KeyInput.KEY_P,
        KeyInput.KEY_Q, KeyInput.KEY_R, KeyInput.KEY_S, KeyInput.KEY_T,
        KeyInput.KEY_U, KeyInput.KEY_V, KeyInput.KEY_W, KeyInput.KEY_X,
        KeyInput.KEY_Y, KeyInput.KEY_Z,
    };
    /** Height of the debug line drawn under everything else. */
    private static final int STATUS_HEIGHT = 24;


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

    private static int displayScale(int viewWidth) {
        return Math.max(1, TARGET_WINDOW_WIDTH / viewWidth);
    }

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
     * The damage path is easy to check away from the game and hard to check
     * inside it -- {@code HurtCheck} drives the same calls in the same
     * order and watches the energy fall, so a fault that only shows while playing
     * is a fault in something that check does not reach. This prints the one
     * number that tells the two apart.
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

    private ByteBuffer imageBuffer;
    private Image image;
    private Texture2D texture;
    private Picture picture;
    /** The view in twelve-bit colour, when it has to be gathered from elsewhere. */
    private final short[] plainView =
            new short[EngineState.VIEW_COLUMNS * EngineState.VIEW_ROWS];
    /** One row of the picture, as it goes to the card. */
    private final byte[] line = new byte[SCREEN_WIDTH * FINE * 4];
    private BitmapText hud;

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

    /**
     * Says which card the window is on, and asks before carrying on with an
     * integrated one when the machine has another -- see {@link GpuCheck}.
     */
    private void checkGpu() {
        String gl;
        try {
            gl = org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_RENDERER);
        } catch (Throwable t) {
            gl = "inconnu (" + t.getClass().getSimpleName() + ")";
        }
        java.util.List<String> cards = GpuCheck.adapters();
        String warn = GpuCheck.report(gl, cards);
        if (warn == null) {
            return;
        }
        BitmapText red = new BitmapText(guiFont);
        red.setSize(16);
        red.setColor(com.jme3.math.ColorRGBA.Red);
        red.setText(warn + '\n' + GpuCheck.FIX);
        red.setLocalTranslation(6, settings.getHeight() - 6, 1);
        guiNode.attachChild(red);
        // -Dab3d.gpu=ok: the warning stays, the question is not asked -- for a
        // run nobody is watching, or a player who has heard it already
        if (!"ok".equals(System.getProperty("ab3d.gpu"))
                && cards.stream().anyMatch(c -> !GpuCheck.looksIntegrated(c))) {
            // Asked on Swing's own thread, not this one. Blocking the GL thread
            // on a modal dialog stops the game window answering Windows, which
            // then calls it hung -- and closing it kills the process outright.
            String text = String.join("\n", warn, "", GpuCheck.FIX, "",
                                      "Continuer quand meme sur la carte integree ?");
            javax.swing.SwingUtilities.invokeLater(() -> {
                javax.swing.JOptionPane pane = new javax.swing.JOptionPane(text,
                        javax.swing.JOptionPane.WARNING_MESSAGE,
                        javax.swing.JOptionPane.YES_NO_OPTION);
                javax.swing.JDialog d = pane.createDialog("Carte graphique");
                d.setAlwaysOnTop(true);      // never lost behind the game window
                d.setVisible(true);
                d.dispose();
                Object v = pane.getValue();
                if (!(v instanceof Integer i) || i != javax.swing.JOptionPane.YES_OPTION) {
                    System.err.println("Arret a la demande : " + GpuCheck.FIX);
                    stop();
                }
            });
        }
    }

    public static void main(String[] args) {
        // Le lanceur d'amiga-port-kit : logo, recherche des deux disquettes
        // (IPF, ADF ou zip), import si elles manquent ; puis elles sont
        // montées en mémoire et le jeu ne lit plus que là.
        try {
            var config = ab3d.data.Disks.config();
            var set = fr.eloane.kit.launcher.PortLauncher.launch(config,
                    fr.eloane.kit.launcher.PortLauncher.Options.defaults()
                            .withDirs(ab3d.data.Disks.dirs(config)).withExitOnQuit(false));
            if (set == null || set.isEmpty()) {
                return;                   // le joueur a quitté sans disquettes
            }
            GameData.use(ab3d.data.Disks.mount(set));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }

        Ab3dGame app = new Ab3dGame();
        if (args.length > 0) {
            app.levelName = args[0];
        }

        int scale = displayScale(SCREEN_WIDTH);

        AppSettings settings = new AppSettings(true);
        settings.setTitle("Alien Breed 3D - Java / jMonkeyEngine");
        settings.setResolution(SCREEN_WIDTH * scale,
                               SCREEN_HEIGHT * scale + STATUS_HEIGHT);
        settings.setResizable(true);
        settings.setVSync(true);
        app.setSettings(settings);
        app.setShowSettings(false);
        app.setDisplayStatView(false);
        app.setDisplayFps(false);
        app.start();
    }

    @Override
    public void simpleInitApp() {
        checkGpu();
        framebuffer = new Framebuffer(FINE);
        try {
            GameData game = GameData.fromSystemProperty();
            level = Level.load(game, levelName);
            sine = SineTable.load(game);
            panel = new Hud(game);
            noise = new Noise(ab3d.data.Samples.load(game));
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

        flyCam.setEnabled(false);
        inputManager.setCursorVisible(true);

        screen = new byte[SCREEN_WIDTH * SCREEN_HEIGHT * 4];
        imageBuffer = BufferUtils.createByteBuffer(screen.length * FINE * FINE);
        image = new Image(Image.Format.RGBA8, SCREEN_WIDTH * FINE, SCREEN_HEIGHT * FINE,
                imageBuffer, ColorSpace.sRGB);

        texture = new Texture2D(image);
        picture = new Picture("ab3d-view");
        picture.setTexture(assetManager, texture, false);
        fitPicture(settings.getWidth(), settings.getHeight());
        guiNode.attachChild(picture);

        hud = new BitmapText(guiFont);
        hud.setSize(14);
        hud.setLocalTranslation(6, STATUS_HEIGHT - 6, 0);
        guiNode.attachChild(hud);

        // Every key goes into KeyMap, and the bindings decide what each one
        // does -- which is the original's own arrangement, and the only one in
        // which CHANGECONTROLS can mean anything.
        inputManager.addRawInputListener(this);
    }

    @Override
    public void reshape(int width, int height) {
        super.reshape(width, height);
        if (picture != null) {
            fitPicture(width, height);
        }
    }

    /**
     * Makes the picture as large as the window allows, in its own proportions,
     * centred over the status line.
     *
     * At a whole multiple every pixel keeps its hard edges. In
     * between, some would come out wider than others, so those are smoothed.
     */
    private void fitPicture(int width, int height) {
        float scale = Math.max(0.1f, Math.min(width / (float) SCREEN_WIDTH,
                (height - STATUS_HEIGHT) / (float) SCREEN_HEIGHT));
        int w = Math.round(SCREEN_WIDTH * scale), h = Math.round(SCREEN_HEIGHT * scale);
        boolean whole = w % image.getWidth() == 0;
        texture.setMagFilter(whole ? Texture.MagFilter.Nearest : Texture.MagFilter.Bilinear);
        texture.setMinFilter(whole ? Texture.MinFilter.NearestNoMipMaps
                                   : Texture.MinFilter.BilinearNoMipMaps);
        picture.setWidth(w);
        picture.setHeight(h);
        picture.setPosition((width - w) / 2, STATUS_HEIGHT + (height - STATUS_HEIGHT - h) / 2);
    }

    @Override
    public void onKeyEvent(KeyInputEvent e) {
        if (e.isRepeating()) {
            return;
        }
        keys.set(e.getKeyCode(), e.isPressed());
        if (!e.isPressed()) {
            return;
        }
        if (shell != null && shell.state != Shell.State.PLAY) {
            menuKey(e.getKeyCode());
            return;
        }
        int raw = KeyMap.raw(e.getKeyCode());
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

    @Override
    public void beginInput() {
    }

    @Override
    public void endInput() {
    }

    @Override
    public void onJoyAxisEvent(JoyAxisEvent e) {
    }

    @Override
    public void onJoyButtonEvent(JoyButtonEvent e) {
    }

    @Override
    public void onMouseMotionEvent(MouseMotionEvent e) {
    }

    @Override
    public void onMouseButtonEvent(MouseButtonEvent e) {
    }

    @Override
    public void onTouchEvent(TouchEvent e) {
    }

    /**
     * {@code CHECKMENU}: up and down move without wrapping, and the fire
     * button or the space bar chooses.
     *
     * The screens this cannot yet go to -- the controls, the credits and the
     * password -- are left where the original leaves them, as separate entries
     * of {@code MENUDATA}; showing one and coming back is all that is missing.
     */
    private void menuKey(int code) {
        int raw = KeyMap.raw(code);

        if (shell.waitingForKey()) {
            shell.bindKey(raw);                     // the raw code as a byte into the action's slot
            return;
        }
        if (shell.typingPassword()) {
            switch (code) {
                case KeyInput.KEY_RETURN, KeyInput.KEY_ESCAPE -> shell.cancelPassword();
                case KeyInput.KEY_BACK, KeyInput.KEY_DELETE -> shell.backspace();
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
        switch (code) {
            case KeyInput.KEY_UP -> shell.up();
            case KeyInput.KEY_DOWN -> shell.down();
            case KeyInput.KEY_ESCAPE -> shell.show("ONEPLAYERMENU_TXT");
            case KeyInput.KEY_SPACE, KeyInput.KEY_RETURN, KeyInput.KEY_NUMPADENTER -> {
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

    /** The Amiga raw codes of Escape and P. */
    private static final int RAW_ESC = 0x45, RAW_P = 0x19;
    /** {@code PAUSEOPTS}: the game held until P, or fire, is pressed again. */
    private boolean paused;

    /** {@code hitcol}: set for the frame the player is hurt in. */
    @Override
    public void simpleUpdate(float tpf) {
        if (shell.state != Shell.State.PLAY) {
            shell.tick();
            java.util.Arrays.fill(screen, (byte) 0);
            shell.draw(screen, SCREEN_WIDTH * 4);
            present(null, 0, 0);
            hud.setText(shell.state == Shell.State.TITLE
                        ? "" : "cursors to choose, space or return to select");
            return;
        }
        // TempFrames: how many vertical blanks the controls ran this frame.
        // None means the screen is redrawn and nothing else happens -- the
        // original's main loop cannot outrun the vertical blank, so every frame
        // of its own has at least one, and a door needs the player to have
        // moved in the frame the key is tapped
        if (paused) {
            tickTime = 0;                           // the vertical blank owes nothing
            return;
        }
        int ticks = update(tpf);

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
        if (useTranscribed) {
            double[] e = eye();
            frame.part = Math.min(1, (passTicks + tickTime) / PASS_TICKS);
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

        hud.setText(useTranscribed ? String.format(
                "%s  zone %3d   x %5d  z %5d   angle %4d   "
                + "zones %d  walls %d  floors %d  sprites %d",
                level.name, player.camera.zone, player.camera.x, player.camera.z,
                player.camera.angle, frame.zonesDrawn, frame.wallsDrawn,
                frame.surfacesDrawn, frame.spritesDrawn)
            : String.format(
                "%s  zone %3d   x %5d  z %5d   angle %4d   zones %d  sprites %d  [old]",
                level.name, player.camera.zone, player.camera.x, player.camera.z,
                player.camera.angle, renderer.lastVisitCount, renderer.lastSpriteCount));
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
     * Sends the picture to the card: the screen made larger, with the view in
     * the middle of it at its own resolution.
     *
     * jME textures start at the bottom row, the screen at the top.
     *
     * @param view twelve-bit colours in plain rows, or null for the screen alone
     */
    private void present(short[] view, int columns, int rows) {
        int left = VIEW_LEFT * FINE, wide = VIEW_WIDTH * FINE, tall = VIEW_HEIGHT * FINE;
        imageBuffer.clear();
        for (int y = SCREEN_HEIGHT * FINE - 1; y >= 0; y--) {
            int from = y / FINE * SCREEN_WIDTH * 4;
            for (int x = 0, at = 0; x < SCREEN_WIDTH; x++, from += 4) {
                for (int i = 0; i < FINE; i++, at += 4) {
                    System.arraycopy(screen, from, line, at, 4);
                }
            }
            if (view != null && y < tall) {
                int row = y * rows / tall * columns;
                for (int x = 0, at = left * 4; x < wide; x++) {
                    int c = view[row + x * columns / wide];
                    line[at++] = (byte) ((c >> 8 & 0xf) * 17);
                    line[at++] = (byte) ((c >> 4 & 0xf) * 17);
                    line[at++] = (byte) ((c & 0xf) * 17);
                    line[at++] = (byte) 0xff;
                }
            }
            imageBuffer.put(line);
        }
        imageBuffer.flip();
        image.setUpdateNeeded();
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
    private int update(float tpf) {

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
        // the main loop takes whatever has built up: so a fast machine moves
        // the player no faster, only more smoothly. Five ticks at most, so a
        // stall does not come back as a lurch.
        tickTime = Math.min(tickTime + tpf * VBLANK_HZ, MAX_TICKS);
        boolean fwd = keys.down(controls.key(Controls.Action.FORWARD));
        boolean back = keys.down(controls.key(Controls.Action.BACKWARD));
        boolean running = keys.down(controls.key(Controls.Action.RUN));
        int ticks = 0;
        while (tickTime >= 1f) {
            tickTime -= 1f;
            ticks++;
            // where the eye was before this tick, for drawing between ticks
            prevX = player.camera.x;
            prevZ = player.camera.z;
            prevAngle = player.camera.angle;
            prevYoff = player.camera.yoff;
            prevZone = player.camera.zone;
            player.tick();                          // PLR1_alwayskeys
            player.controlTick(sine, fwd, back, keys.down(left), keys.down(right),
                               keys.down(stepLeft), keys.down(stepRight),
                               running, noise);
            // the move through the walls once a tick: what the original does
            // when its main loop keeps up with the vertical blank
            player.applyMove(sine, noise);
        }
        return ticks;
    }

    /** The eye as it stood before the last tick. */
    private int prevX, prevZ, prevAngle, prevYoff, prevZone = -1;

    /**
     * The eye to draw from: between the last two ticks, by how far into the
     * next one this frame falls.
     *
     * The game moves fifty times a second and the screen refreshes sixty, so
     * drawing only where the last tick left the player shows one frame in six
     * unmoved -- a stutter that reads as the game being slow. This is display
     * only; everything that decides anything uses the tick positions. Across
     * a change of room it draws the tick position itself, since a point
     * between two rooms may lie in neither.
     */
    private double[] eye() {
        ab3d.game.Camera c = player.camera;
        if (prevZone != c.zone) {
            return new double[]{c.x, c.z, c.yoff, c.angle};
        }
        float t = Math.max(0f, Math.min(1f, tickTime));
        int da = ((c.angle - prevAngle + 2048) & 4095) - 2048;
        return new double[]{
            prevX + (c.x - prevX) * t,
            prevZ + (c.z - prevZ) * t,
            prevYoff + (c.yoff - prevYoff) * t,
            (prevAngle + da * t + 4096) % 4096,
        };
    }

    /** The PAL vertical blank, which {@code PLR1_keyboard_control} runs in. */
    private static final float VBLANK_HZ = 50f;
    private static final float MAX_TICKS = 5f;
    /** Ticks of the vertical blank owed to the controls. */
    private float tickTime;
}
