package ab3d.tools;

import ab3d.data.GameData;
import ab3d.data.Level;
import ab3d.data.SineTable;
import ab3d.data.Zone;
import ab3d.engine.Engine;
import ab3d.game.Player;

/**
 * {@code PLR1_fall} and the player's teleport, from {@code fall.s} and
 * {@code PLR1_Control}.
 *
 * Fall: the player is put on a floor and the floor is dropped from under them;
 * the eye must take several ticks to come down, faster each tick, and stop
 * exactly on the new floor -- then the same upwards. Teleport: the player is
 * stood in every zone that names a destination and must arrive there, at the
 * same height above the floor.
 */
public final class FallCheck {

    private static boolean ok = true;

    public static void main(String[] args) throws Exception {
        GameData game = GameData.fromSystemProperty();
        SineTable sine = SineTable.load(game);
        fall(game, sine);
        teleports(game, sine);
        System.out.println(ok ? "OK" : "FAILED");
        System.exit(ok ? 0 : 1);
    }

    private static void say(boolean good, String fmt, Object... a) {
        ok &= good;
        System.out.printf("%-6s %s%n", good ? "OK" : "WRONG", String.format(fmt, a));
    }

    private static void fall(GameData game, SineTable sine) throws Exception {
        Level lv = Level.load(game, "level_a");
        Player p = new Player(lv);
        Zone z = lv.zone(p.camera.zone);
        p.applyMove(sine, null);
        // at rest the eye sits the bob's low point under floor less height
        int before = p.camera.yoff, rest = before - (z.floorHeight - p.height);
        z.floorHeight += 64 * 256;                  // the floor drops by 64
        int ticks = 0, last = p.camera.yoff, lastStep = 0;
        boolean faster = true;
        while (ticks < 200) {
            p.controlTick(sine, false, false, false, false, false, false, false, null);
            p.applyMove(sine, null);
            ticks++;
            int step = p.camera.yoff - last;
            // only on the way down: past the floor it holds a tick, then climbs back
            if (step < lastStep && last - step < z.floorHeight - p.height + rest && p.camera.yoff < z.floorHeight - p.height + rest) {
                faster = false;
            }
            lastStep = step;
            last = p.camera.yoff;
            if (p.camera.yoff == z.floorHeight - p.height + rest && step == 0) {
                break;
            }
        }
        say(ticks > 5 && ticks < 60 && faster && p.camera.yoff == z.floorHeight - p.height + rest,
            "a drop of 64: down in %d ticks, faster each tick, lands on the floor", ticks);
        z.floorHeight -= 64 * 256;                  // and back up
        ticks = 0;
        while (ticks < 200 && p.camera.yoff != z.floorHeight - p.height + rest) {
            p.controlTick(sine, false, false, false, false, false, false, false, null);
            p.applyMove(sine, null);
            ticks++;
        }
        say(ticks > 1 && ticks < 60 && p.camera.yoff == before,
            "a rise of 64: up in %d ticks, stops on the floor", ticks);
    }

    private static void teleports(GameData game, SineTable sine) throws Exception {
        int tried = 0, arrived = 0;
        for (String name : Levels.all()) {
            Level plain = Level.load(game, name);
            for (int i = 0; i < plain.zones.length; i++) {
                Zone from = plain.zone(i);
                if (from.teleportZone < 0 || from.teleportZone >= plain.zones.length) {
                    continue;
                }
                Level lv = Level.load(game, name);
                Engine e = new Engine(lv, game);
                Player p = new Player(lv);
                p.collision = e.collision;
                p.camera.zone = i;
                p.camera.x = centre(lv, i, true);
                p.camera.z = centre(lv, i, false);
                int above = -p.height;
                p.applyMove(sine, null);
                tried++;
                Zone to = lv.zone(from.teleportZone);
                if (p.camera.zone == from.teleportZone && p.camera.x == from.teleportX
                        && p.camera.z == from.teleportZ) {
                    arrived++;
                    // the eye keeps its height over the floor, the bob included
                    if (Math.abs(p.camera.yoff - to.floorHeight + p.height) > 4096) {
                        say(false, "%s zone %d: arrived %d above the floor, left %d above",
                            name, i, p.camera.yoff - to.floorHeight, above);
                    }
                } else {
                    System.out.printf("       %s zone %d -> %d: stayed in %d%n", name, i,
                                      from.teleportZone, p.camera.zone);
                }
            }
        }
        say(tried > 0 && arrived == tried, "%d teleport zones, arrived from %d", tried, arrived);
    }

    /** The middle of a zone's outline, from its floor lines' starts. */
    private static int centre(Level lv, int zone, boolean x) {
        long sum = 0;
        int n = 0;
        for (int e : lv.zone(zone).exitLines) {
            if (e >= 0 && e < lv.floorLines.length) {
                sum += x ? lv.floorLine(e).x1 : lv.floorLine(e).z1;
                n++;
            }
        }
        return (int) (sum / Math.max(1, n));
    }

    private FallCheck() {}
}
