package ab3d.tools;

import ab3d.data.GameData;
import ab3d.data.GameObject;
import ab3d.data.GunData;
import ab3d.data.Level;
import ab3d.data.SineTable;
import ab3d.engine.AlienControl;
import ab3d.engine.Bullets;
import ab3d.engine.Enemy;
import ab3d.engine.Engine;

import ab3d.engine.Obj;
import ab3d.game.Player;

import java.util.HashMap;
import java.util.Map;

/**
 * Who fights how: which kinds come for the player and which stand and fire, who
 * flies, what a grenade does when its time is up, whether walls stop blasts, and
 * whether a shot can be seen at all.
 *
 * Each line ends in OK, or in WRONG and then the program exits with one.
 */
public final class CombatCheck {

    private static final int PASS = 3;
    private static boolean wrong;

    public static void main(String[] args) throws Exception {
        GameData game = GameData.fromSystemProperty();
        enemies(game);
        grenades(game);
        blasts(game);
        sight(game);
        nextDoor(game);
        seen(game, 1);
        seen(game, 3);
        if (wrong) {
            System.exit(1);
        }
    }

    private static void say(boolean good, String what, Object... with) {
        wrong |= !good;
        System.out.println((good ? "OK     " : "WRONG  ") + String.format(what, with));
    }

    private static final class Tally {
        int seen, attacks, advanced, shots, lit, outside;
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
    }

    /** Every enemy of every level, with the player always a little in front of it. */
    private static void enemies(GameData game) throws Exception {
        Map<Integer, Tally> kinds = new HashMap<>();
        SineTable sine = SineTable.load(game);
        for (char c = 'a'; c <= 'p'; c++) {
            String name = "level_" + c;
            Level plain = Level.load(game, name);
            int[] done = new int[256];
            for (int i = 0; i < plain.objects.size(); i++) {
                int at = plain.ptrObjects + i * GameObject.SIZE;
                int type = plain.data.u8(at + Obj.TYPE);
                if (Enemy.kindOf(type) == null || plain.data.s16(at + Obj.ZONE) < 0
                        || plain.data.u8(at + Obj.NUM_LIVES) == 0 || done[type]++ > 1) {
                    continue;
                }
                watch(game, sine, name, i, kinds.computeIfAbsent(type, t -> new Tally()));
            }
        }
        kinds.forEach((type, t) -> {
            Enemy.Kind k = Enemy.kindOf(type);
            boolean comes = k == Enemy.NASTY || k == Enemy.MARINE;
            say(t.attacks > 0 && t.advanced > 0 == comes,
                "%-8s %2d watched, %4d passes attacking, came closer in %4d: %s",
                k.name(), t.seen, t.attacks, t.advanced,
                comes ? "comes for the player" : "holds its ground");
            if (k != Enemy.NASTY) {
                say(t.shots > 0, "%-8s fired %d times", k.name(), t.shots);
            }
            say(t.lit == 0, "%-8s kept the light of its shot %d times", k.name(), t.lit);
            if (k == Enemy.FLYING) {
                say(t.high - t.low > 20 && t.outside == 0,
                    "%-8s between %d and %d above the floor, %d times outside the room",
                    k.name(), t.low, t.high, t.outside);
            }
        });
    }

    private static void watch(GameData game, SineTable sine, String name, int index,
                              Tally t) throws Exception {
        Level lv = Level.load(game, name);
        Engine e = new Engine(lv, game);
        int base = lv.ptrObjects + index * GameObject.SIZE;
        int pt = lv.data.s16(base + Obj.POINT);
        t.seen++;
        boolean fired = false;
        // out of reach of its teeth, for the one that bites
        int ahead = lv.data.u8(base + Obj.TYPE) == Enemy.NASTY.type() ? 250 : 100;
        for (int pass = 0; pass < 500; pass++) {
            int zone = lv.data.s16(base + Obj.ZONE);
            if (zone < 0 || lv.data.u8(base + Obj.NUM_LIVES) == 0) {
                return;
            }
            int x = lv.objectPointX[pt], z = lv.objectPointZ[pt];
            int facing = lv.data.s16(base + Obj.FACING) & 8190;
            int px = x + (sine.sinByte(facing) * ahead >> 15);
            int pz = z + (sine.cosByte(facing) * ahead >> 15);
            boolean top = lv.data.u8(base + Obj.IN_TOP) != 0;
            int floor = top ? lv.zone(zone).upperFloorHeight : lv.zone(zone).floorHeight;
            boolean attacking = lv.data.s16(base + Obj.THIRD_TIMER) <= 0
                    && lv.data.u8(base + Obj.FLAGS) != 0;
            int shots = e.enemies.shots + e.enemies.eyesSown;
            int charged = e.enemies.charged;
            e.startPass(PASS);
            e.armObjects(zone);
            e.updateObjects(zone, px, pz, floor - Player.EYE_HEIGHT, top, PASS, 0);
            lv.data.setU8(base + Obj.DAMAGE_TAKEN, 0);
            for (int i = 0; i < lv.objects.size(); i++) {   // it alone, undisturbed
                int at = lv.ptrObjects + i * GameObject.SIZE;
                if (i != index && Enemy.kindOf(lv.data.u8(at + Obj.TYPE)) != null) {
                    lv.data.setS16(at + Obj.ZONE, -1);
                }
            }
            if (pass > 0 && attacking && e.enemies.charged > charged) {
                t.attacks++;
                if (lv.objectPointX[pt] != x || lv.objectPointZ[pt] != z) {
                    t.advanced++;
                }
            }
            int light = lv.data.s16(base + Obj.BRIGHT);
            boolean shot = pass > 0 && e.enemies.shots + e.enemies.eyesSown > shots;
            if (shot) {
                t.shots++;
            } else if (fired && light == -100) {
                t.lit++;
            }
            fired = shot;
            if (lv.data.u8(base + Obj.TYPE) == Enemy.FLYING.type() && pass > 1) {
                int now = lv.data.s16(base + Obj.ZONE);
                int height = lv.data.s16(base + Obj.HEIGHT);
                boolean up = lv.data.u8(base + Obj.IN_TOP) != 0;
                int ground = (up ? lv.zone(now).upperFloorHeight
                                 : lv.zone(now).floorHeight) >> 7;
                int roof = (up ? lv.zone(now).upperRoofHeight
                               : lv.zone(now).roofHeight) >> 7;
                t.low = Math.min(t.low, ground - height);
                t.high = Math.max(t.high, ground - height);
                if (height < roof || height > ground) {
                    t.outside++;
                }
            }
        }
    }

    /** Thrown every way from the start of each level, with nobody about. */
    private static void grenades(GameData game) throws Exception {
        int thrown = 0, blew = 0, floors = 0, walls = 0, fireballs = 0, lost = 0;
        for (char c = 'a'; c <= 'p'; c++) {
            for (int angle = 0; angle < 8192; angle += 1024) {
                Level lv = Level.load(game, "level_" + c);
                Engine e = new Engine(lv, game);
                Player p = new Player(lv);
                for (int i = 0; i < lv.objects.size(); i++) {
                    int at = lv.ptrObjects + i * GameObject.SIZE;
                    if (at != lv.ptrPlr1Obj && lv.data.s16(at + Obj.ZONE) >= 0) {
                        lv.data.setS16(at + Obj.ZONE, -1);
                    }
                }
                e.gunSelected = 4;
                e.gunData.setByte(4, GunData.GOT_GUN, 0xff);
                e.gunData.setWord(4, GunData.AMMO, GunData.AMMO_MAX);
                for (int pass = 0; pass < 80; pass++) {
                    e.startPass(PASS);
                    e.firePlayer(pass == 0, pass == 0, PASS, p.camera.x, p.camera.z,
                                 p.camera.yoff, p.height, angle, p.camera.zone, false);
                    e.updateObjects(p.camera.zone, p.camera.x, p.camera.z,
                                    p.camera.yoff, false, PASS, angle);
                }
                thrown += e.bullets.spawned;
                blew += e.bullets.blasts;
                floors += e.bullets.floorBounces;
                walls += e.bullets.wallBounces;
                fireballs += e.bullets.fireballs;
                for (int i = 0; i < Bullets.POOL; i++) {
                    if (lv.data.s16(lv.ptrPlayerShots + i * GameObject.SIZE + Obj.ZONE) >= 0) {
                        lost++;
                    }
                }
            }
        }
        say(thrown > 0 && blew == thrown && lost == 0,
            "%d grenades thrown, %d went off, %d records still in use", thrown, blew, lost);
        say(floors > thrown && walls > 0, "bounced %d times off floors, %d off walls",
            floors, walls);
        say(fireballs > 8 * blew, "%d fireballs", fireballs);
    }

    /** A blast next to each enemy, from its own room and from any that is near. */
    private static void blasts(GameData game) throws Exception {
        int seen = 0, hidden = 0, hurt = 0, through = 0, missed = 0;
        for (char c = 'a'; c <= 'p'; c++) {
            Level lv = Level.load(game, "level_" + c);
            Engine e = new Engine(lv, game);
            AlienControl alien = new AlienControl(lv, SineTable.load(game));
            for (int i = 0; i < lv.objects.size(); i++) {
                int at = lv.ptrObjects + i * GameObject.SIZE;
                int zone = lv.data.s16(at + Obj.ZONE);
                if (zone < 0 || Enemy.kindOf(lv.data.u8(at + Obj.TYPE)) == null) {
                    continue;
                }
                AlienControl.Spot target = alien.spotOf(at);
                for (int from = 0; from < lv.zones.length; from++) {
                    if (lv.zone(from) == null || lv.zone(from).points.length == 0) {
                        continue;
                    }
                    long sx = 0, sz = 0;
                    int n = 0;
                    for (int point : lv.zone(from).points) {
                        if (point >= 0 && point < lv.numPoints) {
                            sx += lv.pointX[point];
                            sz += lv.pointZ[point];
                            n++;
                        }
                    }
                    if (n == 0) {
                        continue;
                    }
                    AlienControl.Spot spot = new AlienControl.Spot(from, false,
                            (int) (sx / n), (int) (sz / n),
                            (lv.zone(from).floorHeight >> 7) - 40);
                    if (AlienControl.distance(target.x() - spot.x(),
                                              target.z() - spot.z()) > 200) {
                        continue;
                    }
                    boolean clear = alien.canItBeSeen(spot, target);
                    lv.data.setU8(at + Obj.DAMAGE_TAKEN, 0);
                    e.bullets.blastAt(spot, 64);
                    int took = lv.data.u8(at + Obj.DAMAGE_TAKEN);
                    for (int s = 0; s < Bullets.POOL; s++) {
                        lv.data.setS16(lv.ptrPlayerShots + s * GameObject.SIZE
                                       + Obj.ZONE, -1);
                    }
                    if (clear) {
                        seen++;
                        hurt += took > 0 ? 1 : 0;
                        missed += took == 0 ? 1 : 0;
                    } else {
                        hidden++;
                        through += took > 0 ? 1 : 0;
                    }
                }
            }
        }
        say(seen > 0 && missed == 0, "%d blasts in plain sight, %d hurt", seen, hurt);
        say(hidden > 0 && through == 0, "%d behind a wall, %d hurt through it",
            hidden, through);
    }

    /** A rocket down the first corridor: it and its fireballs have to be drawn. */
    private static void seen(GameData game, int resolution) throws Exception {
        Level lv = Level.load(game, "level_a");
        Engine e = new Engine(lv, game);
        e.setResolution(resolution);
        Player p = new Player(lv);
        e.gunSelected = 2;
        e.gunData.setByte(2, GunData.GOT_GUN, 0xff);
        e.gunData.setWord(2, GunData.AMMO, GunData.AMMO_MAX);
        int before = 0, flying = 0, burst = 0;
        for (int pass = 0; pass < 45; pass++) {
            e.startPass(PASS);
            e.firePlayer(pass == 5, pass == 5, PASS, p.camera.x, p.camera.z,
                         p.camera.yoff, p.height, 0, p.camera.zone, false);
            e.updateObjects(p.camera.zone, p.camera.x, p.camera.z, p.camera.yoff,
                            false, PASS, 0);
            e.render(p.camera.zone, p.camera.x, p.camera.z, p.camera.yoff, 0);
            if (pass < 5) {
                before = Math.max(before, e.spritesDrawn);
            } else if (e.bullets.blasts == 0) {
                flying = Math.max(flying, e.spritesDrawn);
            } else {
                burst = Math.max(burst, e.spritesDrawn);
            }
        }
        say(flying > before && burst > before + 5, "resolution %d: %d sprites in view, "
            + "%d with a rocket in flight, %d as it goes off", resolution, before,
            flying, burst);
    }

    private static boolean inside(Level lv, int zone, int x, int z) {
        for (int e : lv.zone(zone).exitLines) {
            if (e >= 0 && e < lv.floorLines.length) {
                ab3d.data.FloorLine f = lv.floorLine(e);
                if ((long) f.dz * (x - f.x1) - (long) f.dx * (z - f.z1) < 0) {
                    return false;
                }
            }
        }
        return true;
    }

    /** A way from one room into the next: just inside each, across one opening. */
    private record Doorway(int from, int to, int x, int z, int farX, int farZ) {}

    /** Openings wide, high and level enough for anybody to look and walk through. */
    private static java.util.List<Doorway> doorways(Level lv, int back) {
        java.util.List<Doorway> out = new java.util.ArrayList<>();
        for (int i = 0; i < lv.zones.length; i++) {
            ab3d.data.Zone room = lv.zone(i);
            for (int e : room.exitLines) {
                if (e < 0 || e >= lv.floorLines.length) {
                    continue;
                }
                ab3d.data.FloorLine f = lv.floorLine(e);
                if (f.toZone < 0 || f.toZone >= lv.zones.length || f.length < 150) {
                    continue;
                }
                ab3d.data.Zone next = lv.zone(f.toZone);
                if (next.floorHeight != room.floorHeight
                        || room.floorHeight - room.roofHeight < 128 * 160
                        || next.floorHeight - next.roofHeight < 128 * 160) {
                    continue;
                }
                int mx = f.x1 + f.dx / 2, mz = f.z1 + f.dz / 2;
                int bx = f.dz * back / f.length, bz = -f.dx * back / f.length;
                if (inside(lv, i, mx + bx, mz + bz)
                        && inside(lv, f.toZone, mx - bx, mz - bz)) {
                    out.add(new Doorway(i, f.toZone, mx + bx, mz + bz, mx - bx, mz - bz));
                }
            }
        }
        return out;
    }

    /** Two people either side of an open doorway have to see each other. */
    private static void sight(GameData game) throws Exception {
        int looked = 0, seen = 0;
        for (char c = 'a'; c <= 'p'; c++) {
            Level lv = Level.load(game, "level_" + c);
            AlienControl alien = new AlienControl(lv, SineTable.load(game));
            for (Doorway d : doorways(lv, 60)) {
                int height = (lv.zone(d.from()).floorHeight >> 7) - 60;
                looked++;
                if (alien.canItBeSeen(
                        new AlienControl.Spot(d.from(), false, d.x(), d.z(), height),
                        new AlienControl.Spot(d.to(), false, d.farX(), d.farZ(), height))) {
                    seen++;
                }
            }
        }
        say(looked > 0 && seen > looked * 9 / 10,
            "%d open doorways, seen through %d", looked, seen);
    }

    /** A red alien in the next room has to come and bite, and can be shot. */
    private static void nextDoor(GameData game) throws Exception {
        int tried = 0, bitten = 0, aimed = 0;
        for (char c = 'a'; c <= 'p'; c++) {
            Level plain = Level.load(game, "level_" + c);
            java.util.List<Doorway> ways = doorways(plain, 120);
            for (int w = 0; w < ways.size(); w += Math.max(1, ways.size() / 6)) {
                Doorway d = ways.get(w);
                for (int shooting = 0; shooting < 2; shooting++) {
                    Level lv = Level.load(game, "level_" + c);
                    int base = -1;
                    for (int i = 0; i < lv.objects.size(); i++) {
                        int at = lv.ptrObjects + i * GameObject.SIZE;
                        if (at == lv.ptrPlr1Obj || lv.data.s16(at + Obj.ZONE) < 0) {
                            continue;
                        }
                        if (base < 0 && lv.data.u8(at + Obj.TYPE) == Enemy.NASTY.type()) {
                            base = at;
                        } else {
                            lv.data.setS16(at + Obj.ZONE, -1);
                        }
                    }
                    if (base < 0) {
                        break;
                    }
                    int pt = lv.data.s16(base + Obj.POINT);
                    lv.objectPointX[pt] = d.farX();
                    lv.objectPointZ[pt] = d.farZ();
                    lv.data.setS16(base + Obj.ZONE, d.to());
                    lv.data.setU8(base + Obj.IN_TOP, 0);
                    int floor = lv.zone(d.from()).floorHeight;
                    lv.data.setS16(base + Obj.HEIGHT, (floor >> 7) - 40);
                    int lives = lv.data.u8(base + Obj.NUM_LIVES);
                    Engine e = new Engine(lv, game);
                    e.gunSelected = 0;
                    e.gunData.setWord(0, GunData.AMMO, GunData.AMMO_MAX);
                    for (int pass = 0; pass < 150; pass++) {
                        int angle = (int) Math.round(Math.atan2(
                                lv.objectPointX[pt] - d.x(), lv.objectPointZ[pt] - d.z())
                                / (2 * Math.PI) * SineTable.FULL) & (SineTable.FULL - 1);
                        e.startPass(PASS);
                        e.firePlayer(shooting == 1, shooting == 1, PASS, d.x(), d.z(),
                                     floor - Player.EYE_HEIGHT, Player.EYE_HEIGHT, angle,
                                     d.from(), false);
                        e.updateObjects(d.from(), d.x(), d.z(), floor - Player.EYE_HEIGHT,
                                        false, PASS, angle);
                        e.armObjects(d.from());
                    }
                    if (shooting == 0) {
                        tried++;
                        bitten += e.enemies.bites > 0 ? 1 : 0;
                    } else {
                        aimed += lv.data.s8(base + Obj.NUM_LIVES) < lives ? 1 : 0;
                    }
                }
            }
        }
        say(tried > 0 && bitten > tried * 8 / 10 && aimed > tried * 8 / 10,
            "%d red aliens next door: %d came and bit, %d could be shot", tried,
            bitten, aimed);
    }

    private CombatCheck() {}
}
