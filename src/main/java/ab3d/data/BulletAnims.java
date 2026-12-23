package ab3d.data;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * What a shot looks like in flight and what it looks like bursting, from the
 * tables at the end of source/anims.
 *
 * Three tables, all indexed by {@code shotsize} -- which is the gun that fired
 * it, not a size:
 *
 * <ul>
 *   <li>{@code BulletTypes}, a flight list and a burst list per shot
 *   <li>{@code BulletSizes}, two words: how big it is flying and bursting
 *   <li>{@code ExplosiveForce}, nought for everything but the rocket at
 *       sixty-four and the grenade at forty -- so only those two blast
 * </ul>
 *
 * Each step of a list is eight bytes: a sprite size, the graphic slot and frame
 * as two words, and a height to add. A burst list ends on a step whose first
 * word is {@code -1}, which is what sends the record back to the pool. The two
 * are written differently in the source -- a flight step's size is
 * one word, twenty times 256 plus fifteen, and a burst step's is two bytes,
 * 25 and 25 -- and mean
 * the same thing.
 */
public final class BulletAnims {

    /** One step: the size word to offset six of the record, the graphic long from offset two to offset eight, the rise word added. */
    public record Step(int size, int slot, int frame, int rise) {}

    public static final int SLOTS = 54;

    private final Step[][] flight = new Step[SLOTS][];
    private final Step[][] burst = new Step[SLOTS][];
    private final int[] flyingSize = new int[SLOTS];
    private final int[] burstSize = new int[SLOTS];
    private final int[] force = new int[SLOTS];

    public static BulletAnims load(GameData game) throws IOException {
        return fromExe(game.exe());
    }

    /**
     * Dans l'exécutable : deux mots de taille par tir, un mot de force, et deux pointeurs par tir,
     * vers la liste du vol et celle de l'éclatement (nul : pas de liste). Une étape fait huit
     * octets -- la taille (non signée), l'emplacement graphique, l'image, la hauteur à ajouter --
     * et une liste se termine sur une taille de -1.
     */
    public static BulletAnims fromExe(ShippedExe x) {
        ShippedExe.Span sizes = ShippedExe.struct("BulletSizes");
        ShippedExe.Span forces = ShippedExe.struct("ExplosiveForce");
        ShippedExe.Span types = ShippedExe.struct("BulletTypes");
        int[] flying = new int[SLOTS], bursts = new int[SLOTS], force = new int[SLOTS];
        int[][] flightSteps = new int[SLOTS][], burstSteps = new int[SLOTS][];
        for (int i = 0; i < SLOTS; i++) {
            flying[i] = x.s16(sizes.hunk(), sizes.at() + 4 * i) & 0xffff;
            bursts[i] = x.s16(sizes.hunk(), sizes.at() + 4 * i + 2) & 0xffff;
            force[i] = x.s16(forces.hunk(), forces.at() + 2 * i);
            flightSteps[i] = list(x, x.pointer(types.hunk(), types.at() + 8 * i));
            burstSteps[i] = list(x, x.pointer(types.hunk(), types.at() + 8 * i + 4));
        }
        return new BulletAnims(flying, bursts, force, flightSteps, burstSteps);
    }

    /** Une liste d'étapes, quatre nombres par étape, jusqu'à la taille -1. */
    private static int[] list(ShippedExe x, ShippedExe.Span at) {
        if (at == null) {
            return new int[0];
        }
        List<Integer> flat = new ArrayList<>();
        for (int p = at.at(); x.s16(at.hunk(), p) != -1; p += 8) {
            flat.add(x.s16(at.hunk(), p) & 0xffff);
            flat.add(x.s16(at.hunk(), p + 2));
            flat.add(x.s16(at.hunk(), p + 4));
            flat.add(x.s16(at.hunk(), p + 6));
        }
        return flat.stream().mapToInt(Integer::intValue).toArray();
    }

    /** Rebuilds what the parser found, four numbers to a step. */
    BulletAnims(int[] flying, int[] bursts, int[] forces,
                        int[][] flightSteps, int[][] burstSteps) {
        System.arraycopy(flying, 0, flyingSize, 0, SLOTS);
        System.arraycopy(bursts, 0, burstSize, 0, SLOTS);
        System.arraycopy(forces, 0, force, 0, SLOTS);
        for (int i = 0; i < SLOTS; i++) {
            flight[i] = steps(flightSteps[i]);
            burst[i] = steps(burstSteps[i]);
        }
    }

    private static Step[] steps(int[] flat) {
        Step[] out = new Step[flat.length / 4];
        for (int i = 0; i < out.length; i++) {
            out[i] = new Step(flat[i * 4], flat[i * 4 + 1],
                              flat[i * 4 + 2], flat[i * 4 + 3]);
        }
        return out;
    }

    public Step[] flight(int shot) {
        return shot >= 0 && shot < SLOTS ? flight[shot] : new Step[0];
    }

    public Step[] burst(int shot) {
        return shot >= 0 && shot < SLOTS ? burst[shot] : new Step[0];
    }

    public int flyingSize(int shot) {
        return shot >= 0 && shot < SLOTS ? flyingSize[shot] : 0;
    }

    public int burstSize(int shot) {
        return shot >= 0 && shot < SLOTS ? burstSize[shot] : 0;
    }

    /** {@code ExplosiveForce}: nought means it does not blast. */
    public int force(int shot) {
        return shot >= 0 && shot < SLOTS ? force[shot] : 0;
    }
}
