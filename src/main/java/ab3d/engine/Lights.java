package ab3d.engine;

import ab3d.data.Level;
import ab3d.data.Zone;

/**
 * How bright each room and each corner is this pass.
 *
 * The level gives every room and every corner a light, some of which pulse or
 * flicker. They are worked out afresh at the start of each pass of the game, and
 * an explosion then brightens its own room and all those seen from it -- so the
 * flash lasts exactly one pass. Lower numbers are brighter.
 */
public final class Lights {

    /** The most one explosion brightens anything. */
    private static final int MOST_FLASH = -20;

    private final Level lv;
    private final BrightAnim animations;
    /** The light of each room, its lower storey and its upper. */
    private final int[] lower, upper;
    /** The light of each corner: {@code CurrentPointBrights}, lower word. */
    public final int[] points;
    /**
     * The upper word of each entry, which the upper storey is drawn with
     * ({@code PointBrightsPtr} is pointed two bytes into
     * {@code CurrentPointBrights}, at the second word of each entry).
     */
    public final int[] upperPoints;
    /** Explosions that lit something, for checking. */
    public int flashes;

    public Lights(Level level, BrightAnim animations) {
        this.lv = level;
        this.animations = animations;
        this.lower = new int[level.zones.length];
        this.upper = new int[level.zones.length];
        this.points = new int[level.numPoints];
        this.upperPoints = new int[level.numPoints];
        refresh();
    }

    /** Back to what the level says, with the animations where they now are. */
    public void refresh() {
        for (int i = 0; i < lower.length; i++) {
            Zone zone = lv.zone(i);
            lower[i] = zone == null ? 0 : animations.resolve(zone.brightness);
            upper[i] = zone == null ? 0 : animations.resolve(zone.upperBrightness);
        }
        for (int i = 0; i < points.length; i++) {
            points[i] = animations.resolvePoint(lv.pointBrightRaw[i]);
            upperPoints[i] = animations.resolvePoint(lv.pointBrightUpperRaw[i]);
        }
    }

    public int of(int zone, boolean top) {
        return zone < 0 || zone >= lower.length ? 0 : top ? upper[zone] : lower[zone];
    }

    /** {@code Flash}: an explosion of this force goes off in a room. */
    public void flash(int zone, int force) {
        if (zone < 0 || zone >= lower.length) {
            return;
        }
        int change = Math.max(MOST_FLASH, -force);
        Zone room = lv.zone(zone);
        for (int point : room.points) {
            if (point >= 0 && point < points.length) {
                points[point] += change;            // 16-bit add to the first word of the corner's entry
                upperPoints[point] += change;       // and the same to its second word
            }
        }
        brighten(zone, change);
        for (Zone.GraphEntry e : room.graphics) {
            brighten(e.graphNumber(), change);
        }
        flashes++;
    }

    private void brighten(int zone, int change) {
        if (zone >= 0 && zone < lower.length) {
            lower[zone] += change;
            upper[zone] += change;
        }
    }
}
