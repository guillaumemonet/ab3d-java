package ab3d.tools;

import ab3d.data.GameData;
import ab3d.data.Level;
import ab3d.data.SineTable;
import ab3d.engine.EngineState;
import ab3d.engine.Engine;
import ab3d.engine.Sound;
import ab3d.game.Player;

import java.io.PrintStream;
import java.util.Arrays;
import java.util.zip.CRC32;

/**
 * Plays every level from a fixed seed and prints a checksum of what came out.
 *
 * The walk moves, shoots, opens doors, presses switches and changes weapon, so
 * it goes through the renderer and the game logic alike; each line covers a
 * stretch of frames and carries one checksum of the pixels drawn, one of the
 * level data the logic writes into, and one of the player and the noises made.
 * Two builds that print the same lines drew the same pictures and played the
 * same game, which is what a change that is only a rewrite has to show.
 *
 * Arguments: frames per level, output file, seed, resolution. Run it before and
 * after, and compare the two files. Above a resolution of one the pixels are the
 * finer view's and so differ; the other two checksums must not.
 */
public final class GoldenRun {

    /** Frames each printed line covers. */
    private static final int STRETCH = 50;

    public static void main(String[] args) throws Exception {
        int frames = args.length > 0 ? Integer.parseInt(args[0]) : 2000;
        long seed = args.length > 2 ? Long.parseLong(args[2]) : 1;
        int scale = args.length > 3 ? Integer.parseInt(args[3]) : 1;
        GameData game = GameData.fromSystemProperty();
        try (PrintStream out = args.length > 1
                ? new PrintStream(args[1], "UTF-8") : System.out) {
            for (String name : Levels.all()) {
                play(game, name, frames, seed, scale, out);
            }
        }
    }

    private static void play(GameData game, String name, int frames, long seed,
                             int scale, PrintStream out) throws Exception {
        Level lv = Level.load(game, name);
        Engine f = new Engine(lv, game);
        f.setResolution(scale);
        SineTable sine = SineTable.load(game);
        Player p = new Player(lv);
        p.collision = f.collision;
        EngineState st = f.state();
        java.util.Random rnd = new java.util.Random(seed);

        CRC32 pixels = new CRC32(), data = new CRC32(), play = new CRC32();
        Sound noise = (sample, x, z, volume, id, b) -> {
            add(play, sample);
            add(play, x);
            add(play, z);
            add(play, volume);
        };
        f.setSound(noise);
        // a switch or a key is rarely met on a random walk: open what they open
        f.conditions = seed % 2 == 0 ? 0xffff : 0;

        int turn = 0, turnLeft = 0, energy = 0, deaths = 0, zones = 0;
        boolean[] seen = new boolean[lv.zones.length];
        float ticksDue = 0;
        for (int t = 0; t < frames; t++) {
            if (t % 250 == 249) {
                // somewhere else, so that one run sees most of the level
                teleport(lv, p, rnd);
            }
            if (--turnLeft <= 0) {
                turn = rnd.nextInt(3) - 1;
                turnLeft = 5 + rnd.nextInt(40);
            }
            if (rnd.nextInt(150) == 0) {
                p.toggleDuck();
            }
            if (rnd.nextInt(60) == 0) {
                f.gunSelected = new int[]{0, 1, 2, 3, 4, 7}[rnd.nextInt(6)];
                f.gunFrame = 0;
                for (int g = 0; g < 8; g++) {
                    f.gunData.setWord(g, ab3d.data.GunData.AMMO, 500);
                }
            }
            boolean run = rnd.nextInt(4) == 0, back = rnd.nextInt(8) == 0;
            boolean slideL = rnd.nextInt(8) == 0, slideR = rnd.nextInt(8) == 0;
            boolean space = t % 25 == 0, fire = rnd.nextInt(3) == 0;
            f.lookBehind = t % 200 > 190;
            st.xwobble = t % 400 > 300 ? (t % 37 - 18) * 64 : 0;

            ticksDue += 3;                       // a pass of the game, as it is played
            int ticks = 0;
            while (ticksDue >= 1) {
                ticksDue -= 1;
                ticks++;
                p.tick();
                p.controlTick(sine, !back, back, turn < 0, turn > 0, slideL,
                              slideR, run, noise);
            }
            p.applyMove();
            f.updateSwitches(ticks, p.camera.x, p.camera.z, space);
            f.updateDoors(ticks, space);
            f.updateLifts(ticks, p.camera.zone, space);
            f.startPass(ticks);
            f.playerHeight = p.height;
            f.firePlayer(fire, fire, ticks, p.camera.x, p.camera.z, p.camera.yoff,
                         p.height, p.camera.angle, p.camera.zone, p.stoodInTop);
            f.updateObjects(p.camera.zone, p.camera.x, p.camera.z, p.camera.yoff,
                            p.stoodInTop, ticks, p.camera.angle);
            f.armObjects(p.camera.zone);
            energy = f.usePlayer(f.objectHandler.energy);
            if (energy == 0) {
                deaths++;
                energy = 127;
            }
            f.objectHandler.energy = energy;
            f.render(p.camera.zone, p.camera.x, p.camera.z, p.camera.yoff,
                     p.camera.angle);
            if (!seen[p.camera.zone]) {
                seen[p.camera.zone] = true;
                zones++;
            }

            for (short px : f.hd() == null ? st.screen : f.hd().pixels) {
                pixels.update(px >> 8);
                pixels.update(px);
            }
            add(play, p.camera.x);
            add(play, p.camera.z);
            add(play, p.camera.zone);
            add(play, p.camera.angle);
            add(play, p.camera.yoff);
            add(play, energy);
            add(play, f.conditions);
            add(play, f.gunFrame);
            if (t % STRETCH == STRETCH - 1) {
                for (int i = 0; i + 1 < lv.data.size(); i += 2) {
                    add(data, lv.data.s16(i));
                }
                for (int i = 0; i + 1 < lv.graphics.data.size(); i += 2) {
                    add(data, lv.graphics.data.s16(i));
                }
                add(data, Arrays.hashCode(lv.objectPointX));
                add(data, Arrays.hashCode(lv.objectPointZ));
                out.printf("%s %5d pixels %08x data %08x play %08x%n", name, t + 1,
                           pixels.getValue(), data.getValue(), play.getValue());
            }
        }
        out.printf("%s end: %d of %d zones stood in, %d deaths%n", name, zones,
                   lv.zones.length, deaths);
    }

    /** Puts the player in the middle of a room's own points. */
    private static void teleport(Level lv, Player p, java.util.Random rnd) {
        for (int tries = 0; tries < 200; tries++) {
            int zone = rnd.nextInt(lv.zones.length);
            ab3d.data.Zone z = lv.zone(zone);
            if (z == null || z.exitLines.length < 3
                    || z.floorHeight - z.roofHeight < Player.EYE_HEIGHT) {
                continue;
            }
            long x = 0, y = 0;
            int n = 0;
            for (int e : z.exitLines) {
                if (e >= 0 && e < lv.floorLines.length) {
                    x += lv.floorLine(e).x1;
                    y += lv.floorLine(e).z1;
                    n++;
                }
            }
            if (n < 3) {
                continue;
            }
            p.camera.x = (int) (x / n);
            p.camera.z = (int) (y / n);
            p.camera.zone = zone;
            p.camera.angle = rnd.nextInt(SineTable.FULL);
            p.stoodInTop = false;
            return;
        }
    }

    private static void add(CRC32 crc, int v) {
        crc.update(v >> 24);
        crc.update(v >> 16);
        crc.update(v >> 8);
        crc.update(v);
    }
}
