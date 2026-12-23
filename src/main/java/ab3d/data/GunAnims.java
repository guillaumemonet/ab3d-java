package ab3d.data;

import java.io.IOException;

/**
 * {@code GunAnims} and the frame lists it points at, from source/jg.s.
 *
 * The table is a pointer and a count per weapon, and {@code Player1Shot} reads
 * the count as a single byte, indexed by the weapon times eight -- byte seven of an eight-byte
 * entry, which is the low byte of the second longword. That count is what
 * {@code PLR1_GunFrame} is set to when a shot goes, and it counts down to
 * nothing; the list is indexed by it directly.
 *
 * For every weapon the count is one less than its list is long, so the animation
 * runs from its last step back to its first. The shotgun's is the one worth
 * reading in the source rather than guessing: a single word of nought followed
 * by four runs of repeated words and a final step, sixty-four entries whose count is written
 * as {@code 12+19+11+20+1}.
 */
public final class GunAnims {

    /** The order of {@code GunAnims}, which is the order of the gun records. */
    private static final String[] LISTS = {
        "MachineAnim", "PlasmaAnim", "RocketAnim", "FlameThrowerAnim",
        "GrenadeAnim", null, null, "ShotGunAnim",
    };

    private final int[][] frames = new int[LISTS.length][];

    /**
     * {@code GUNYOFFS}: the row of the view each weapon's graphic starts at.
     * As assembled -- and as the shipped executable has it -- only the rocket
     * launcher and the two empty slots start at the top; the shotgun, last,
     * starts twenty rows down like the rest. The fallback is that table.
     */
    private int[] yOffsets = {20, 20, 0, 20, 20, 0, 0, 20};

    public static GunAnims load(GameData game) throws IOException {
        return fromExe(game.exe());
    }

    /**
     * Dans l'exécutable : huit entrées d'un pointeur et d'un long, le nombre d'étapes moins un ;
     * une arme absente a un pointeur nul. Puis huit mots, la ligne de départ de chaque arme.
     */
    public static GunAnims fromExe(ShippedExe x) {
        ShippedExe.Span table = ShippedExe.struct("GunAnims");
        int[][] lists = new int[LISTS.length][];
        for (int g = 0; g < lists.length; g++) {
            int entry = table.at() + 8 * g;
            ShippedExe.Span list = x.pointer(table.hunk(), entry);
            if (list == null) {
                lists[g] = new int[0];
                continue;
            }
            int steps = x.s32(table.hunk(), entry + 4) + 1;
            lists[g] = new int[steps];
            for (int k = 0; k < steps; k++) {
                lists[g][k] = x.s16(list.hunk(), list.at() + 2 * k);
            }
        }
        GunAnims a = new GunAnims(lists);
        ShippedExe.Span y = ShippedExe.struct("GUNYOFFS");
        for (int g = 0; g < LISTS.length; g++) {
            a.yOffsets[g] = x.s16(y.hunk(), y.at() + 2 * g);
        }
        return a;
    }

    GunAnims(int[][] saved) {
        for (int i = 0; i < frames.length; i++) {
            frames[i] = i < saved.length ? saved[i].clone() : new int[0];
        }
    }

    /** The word of {@code GUNYOFFS} indexed by the weapon: the row this weapon is drawn from. */
    public int yOffset(int gun) {
        return gun >= 0 && gun < yOffsets.length ? yOffsets[gun] : 0;
    }

    /** The frames of one weapon's animation, first step first. */
    public int[] frames(int gun) {
        return gun >= 0 && gun < frames.length ? frames[gun] : new int[0];
    }

    /**
     * Byte seven of the weapon's entry, copied into {@code MaxFrame}: what a shot sets the counter to.
     *
     * Taken as the list's length less one rather than from the table's own
     * number, because the two agree for all six real weapons and this way the
     * counter cannot walk off the end of the list it indexes.
     */
    public int maxFrame(int gun) {
        return Math.max(0, frames(gun).length - 1);
    }
}
