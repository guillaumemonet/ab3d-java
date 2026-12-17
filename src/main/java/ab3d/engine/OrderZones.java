package ab3d.engine;

import ab3d.data.FloorLine;
import ab3d.data.Level;
import ab3d.data.Zone;

/**
 * {@code OrderZones}, transcribed from source/orderzones.
 *
 * The routine sorts the zones a room can see into back-to-front drawing order.
 * It keeps them in a doubly linked list of eight-byte slots -- previous, zone
 * number, next -- and repeatedly walks a zone's bounding lines, moving any
 * neighbour that turns out to be nearer to the far side of it.
 *
 * Whether a neighbour has been seen, and which side of a line it fell on, is
 * held in a bitmask carried per zone: three bits for each bounding line, packed
 * into the longword each graph entry stores after its zone number and clip
 * index. That longword is read in at the start and written back at the end, so
 * the flags persist for the rest of the frame.
 *
 * The AB3D1 and newsource copies of this routine differ only in where the labels
 * sit on the line.
 */
public final class OrderZones {

    /** Room in the linked list, {@code OrderTab}. */
    private static final int SLOTS = 200;
    /** Room in the list that comes out, {@code FinalOrder}. */
    private static final int MAX_ORDER = 800;
    /** How many passes the insertion is allowed. */
    private static final int PASSES = 100;

    private final Level level;

    // the linked list, one array per field of a slot; slot 0 is its head
    private final int[] prev = new int[SLOTS];
    private final int[] zoneOf = new int[SLOTS];
    private final int[] next = new int[SLOTS];

    /**
     * {@code ToDrawTab}: set for every zone that will be drawn at some stage.
     * The original clears 400 bytes of it and indexes it by zone number, so it
     * only ever holds zones 0 to 399. Nothing in this routine reads it back.
     */
    private final boolean[] toDraw;
    /** {@code WorkSpace}: the per-zone flag bitmask the routine reads and writes. */
    private final int[] workSpace;

    /** {@code FinalOrder}: zone numbers, furthest first. */
    public final int[] finalOrder = new int[MAX_ORDER];
    /** How many entries {@link #finalOrder} holds. */
    public int orderCount;
    /**
     * Relinks the last run performed, and how many of them happened in the last
     * ten passes. The list is meant to settle long before the hundred passes are
     * used up, so a non-zero tail means the sort never converged.
     */
    public int relinks, relinksInTail;
    private int passesLeft;

    public OrderZones(Level level) {
        this.level = level;
        this.toDraw = new boolean[level.zones.length];
        this.workSpace = new int[level.zones.length];
    }

    /**
     * Orders the rooms a zone lists as visible.
     *
     * @param rooms the zone's graphics list: which zones it can see
     * @param xoff  viewer x, as the routine reads {@code xoff}
     * @param zoff  viewer z
     */
    public void run(java.util.List<Zone.GraphEntry> rooms, int xoff, int zoff) {
        java.util.Arrays.fill(toDraw, false);

        // a negative entry ends the list; it is not skipped
        for (Zone.GraphEntry e : rooms) {
            int zone = e.graphNumber();
            if (zone < 0) {
                break;
            }
            if (zone >= toDraw.length) {
                continue;
            }
            toDraw[zone] = true;
            workSpace[zone] = e.cord();
        }

        int slot = buildList(rooms);
        relinks = 0;
        relinksInTail = 0;

        // from the last room back to the head, moving each one ahead of any
        // neighbour the viewer sees beyond it
        for (passesLeft = PASSES; passesLeft >= 0; passesLeft--) {
            int zone = zoneOf[slot];
            if (zone < 0 || zone >= workSpace.length) {
                break;
            }
            int before = prev[slot];
            if (before < 0) {
                break;
            }
            workSpace[zone] = insertNeighbours(zone, slot, workSpace[zone], xoff, zoff);
            slot = before;
        }

        orderCount = 0;
        int cursor = next[0];
        while (cursor >= 0 && cursor < SLOTS && orderCount < MAX_ORDER) {
            finalOrder[orderCount++] = zoneOf[cursor];
            cursor = next[cursor];
        }
    }

    /** One slot per room, in the order they are listed. Returns the last one. */
    private int buildList(java.util.List<Zone.GraphEntry> rooms) {
        int slot = 0;
        for (Zone.GraphEntry e : rooms) {
            int zone = e.graphNumber();
            if (zone < 0 || slot + 1 >= SLOTS) {
                break;
            }
            slot++;
            zoneOf[slot] = zone;
            prev[slot] = slot - 1;
            next[slot] = slot + 1;
        }
        next[slot] = -1;
        next[0] = 1;
        prev[0] = -1;
        zoneOf[0] = -1;
        return slot;
    }

    /**
     * {@code InsertList}: walks one zone's bounding lines and moves the zone
     * ahead of any neighbour that lies across one of them from the viewer.
     *
     * The flags hold three bits per line: the first marks the line as leading
     * into the draw list, the second that its side has been worked out already,
     * and the third which side of it the viewer fell on.
     *
     * @return the flags, with what was worked out here added
     */
    private int insertNeighbours(int zone, int slot, int flags, int xoff, int zoff) {
        int line = -1;
        for (int lineIndex : level.zone(zone).exitLines) {
            if (lineIndex < 0 || lineIndex >= level.floorLines.length) {
                break;
            }
            line++;
            FloorLine fl = level.floorLine(lineIndex);
            int leadsIn = line * 3, known = leadsIn + 1, beyond = leadsIn + 2;
            if (fl.toZone < 0 || !bit(flags, leadsIn)) {
                continue;
            }
            if (!bit(flags, known)) {
                flags = set(flags, known);
                int side = Fixed.mul(xoff - fl.x1, fl.dz) - Fixed.mul(zoff - fl.z1, fl.dx);
                if (side <= 0) {
                    continue;
                }
                flags = set(flags, beyond);
            } else if (!bit(flags, beyond)) {
                continue;
            }
            moveAheadOf(slot, fl.toZone);
        }
        return flags;
    }

    /**
     * Finds a zone among the slots before this one, and moves this slot to just
     * ahead of it. When the zone is not among them the order is right already.
     */
    private void moveAheadOf(int slot, int zone) {
        int found = prev[slot];
        while (found >= 0 && found < SLOTS && zoneOf[found] != zone) {
            found = prev[found];
        }
        if (found < 0 || found >= SLOTS) {
            return;
        }

        // this slot comes out of the list...
        int before = prev[slot];
        int moved = next[before];
        int after = next[slot];
        if (after >= 0) {
            prev[after] = before;
        }
        next[before] = after;

        // ...and goes back in just before the one that was found
        before = prev[found];
        after = next[before];
        if (moved >= 0 && moved < SLOTS) {
            prev[moved] = before;
            next[moved] = after;
        }
        if (after >= 0 && after < SLOTS) {
            prev[after] = moved;
        }
        next[before] = moved;

        relinks++;
        if (passesLeft < 10) {
            relinksInTail++;
        }
    }

    private static boolean bit(int value, int n) {
        return (value & (1 << (n & 31))) != 0;
    }

    private static int set(int value, int n) {
        return value | (1 << (n & 31));
    }
}
