package ab3d.data;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The {@code Objects} table: a graphic slot to its sprite sheet and frame list.
 *
 * The table is at {@code Objects} in source/objdraw3.chipram, eighteen entries
 * of {wad, ptr, frames, palette}. The wad and ptr of slots 12 upwards are zero
 * in the table and filled in by the loader at runtime, so the sheet names for
 * those come from that loader's file list.
 *
 * Frame tables sit in the same file as pairs of words: the byte offset of the
 * frame's first column inside the pointer table, and a vertical offset that lets
 * two sprites share one block of columns -- the pickups declare
 * {@code dc.w 0,0} for the medikit and {@code dc.w 0,32} for the big gun, the
 * same columns read thirty-two rows apart. Rather than hard-code them they are
 * parsed out of the assembly, where the offsets are written as arithmetic:
 * {@code 64*4}, {@code 64*3*4}, {@code (128+16)*4}.
 */
public final class SpriteBank {

    /** Slot to sheet name, from the Objects table and the loader's file list. */
    /** The sheets the drawing code asks for, in slot order. */
    public static final String[] SHEETS = {
        "alien2",        // 0
        "pickups",       // 1
        "bigbullet",     // 2
        "uglymonster",   // 3  not present in the repository
        "flyingalien",   // 4
        "keys",          // 5
        "rockets",       // 6
        "barrel",        // 7
        "bigbullet",     // 8  shares the bullet sheet, explosion frames
        "newgunsinhand", // 9
        "newmarine",     // 10
        "bigscaryalien", // 11
        "lamps",         // 12
        "worm",          // 13
        "bigclaws",      // 14
        "tree",          // 15
        "newmarine",     // 16 shares the marine sheet
        "newmarine",     // 17 shares the marine sheet
    };

    /**
     * Slot to the name of its colours, the last of the four addresses the
     * {@code Objects} table gives each one.
     *
     * Three slots show another's pictures in colours of their own: the explosion
     * is the plasma ball in yellow and red, and the two later marines are the
     * first one with different lights on.
     */
    public static final String[] PALETTES = SHEETS.clone();
    static {
        PALETTES[8] = "explosion";
        PALETTES[16] = "toughmutant";
        PALETTES[17] = "flamemutant";
    }

    /** Slot to the label of its frame table in the assembly. */
    private static final String[] FRAME_LABELS = {
        "ALIEN", "PICKUPS", "BIGBULLET", "UGLYMONSTER", "FLYINGMONSTER", "KEYS",
        "ROCKETS", "BARREL", "EXPLOSION", "GUNS", "MARINE", "BIGALIEN", "LAMPS",
        "WORM", "BIGCLAWS", "TREE", "TOUGHMARINE", "FLAMEMARINE",
    };

    /** One frame: where its columns start, and how far down the sprite sits. */
    public record Frame(int ptrOffset, int downStrip) {}

    private final SpriteSheet[] sheets = new SpriteSheet[SHEETS.length];
    private final List<List<Frame>> frames = new ArrayList<>();

    public SpriteBank(GameData game) throws IOException {
        List<List<Frame>> tables = frameTables(game.exe());
        for (int i = 0; i < SHEETS.length; i++) {
            try {
                sheets[i] = SpriteSheet.load(game, SHEETS[i], PALETTES[i]);
            } catch (IOException e) {
                sheets[i] = null;        // a sheet the disks do not carry
            }
            frames.add(tables.get(i));
        }
    }

    /** Ce que la table des objets donne pour chaque emplacement : quatre pointeurs. */
    private static final int OBJECT_ENTRY = 16, FRAMES_FIELD = 8, PALETTE_FIELD = 12;

    /** La taille d'une palette de planche : quinze rangées de trente-deux couleurs sur 16 bits. */
    public static final int PALETTE_BYTES = 15 * 32 * 2;

    /** La palette d'un emplacement, lue dans l'exécutable, ou null s'il n'en a pas. */
    public static byte[] palette(ShippedExe x, int slot) {
        ShippedExe.Span table = ShippedExe.struct("Objects");
        ShippedExe.Span p = x.pointer(table.hunk(), table.at() + OBJECT_ENTRY * slot + PALETTE_FIELD);
        return p == null ? null : x.slice(p.hunk(), p.at(), PALETTE_BYTES);
    }

    /**
     * Les tables d'images, lues dans l'exécutable.
     *
     * La table des objets donne pour chaque emplacement l'adresse de sa table d'images, mais pas
     * sa longueur : une table s'arrête où commence la donnée suivante que la table des objets
     * désigne (sa palette, le plus souvent). Une image fait deux mots : le début de ses colonnes
     * et le décalage vers le bas.
     */
    public static List<List<Frame>> frameTables(ShippedExe x) {
        ShippedExe.Span table = ShippedExe.struct("Objects");
        java.util.TreeSet<Integer> starts = new java.util.TreeSet<>();
        for (int i = 0; i < SHEETS.length * 4; i++) {
            ShippedExe.Span p = x.pointer(table.hunk(), table.at() + 4 * i);
            if (p != null && p.hunk() == table.hunk()) {
                starts.add(p.at());
            }
        }
        List<List<Frame>> out = new ArrayList<>();
        for (int i = 0; i < SHEETS.length; i++) {
            ShippedExe.Span f = x.pointer(table.hunk(), table.at() + OBJECT_ENTRY * i + FRAMES_FIELD);
            List<Frame> list = new ArrayList<>();
            if (f != null) {
                Integer end = starts.higher(f.at());
                for (int p = f.at(); end != null && p < end; p += 4) {
                    list.add(new Frame(x.s16(f.hunk(), p) & 0xffff, x.s16(f.hunk(), p + 2) & 0xffff));
                }
            }
            out.add(list);
        }
        return out;
    }

    /**
     * Columns one frame of this slot occupies.
     *
     * The frame table gives it away: consecutive frames start a fixed number of
     * pointer entries apart, so the smallest positive gap between two distinct
     * offsets is the frame width. The alien's table steps by {@code 64*4} bytes,
     * the keys' by {@code 32*4}, the guns' by {@code 96*4} -- 64, 32 and 96
     * columns. The object record's texel width is a smaller number used for the
     * texture step, not the number of columns to read.
     */
    public int frameColumns(int slot, int fallback) {
        if (slot < 0 || slot >= frames.size()) {
            return fallback;
        }
        List<Frame> list = frames.get(slot);
        int best = Integer.MAX_VALUE;
        for (int i = 0; i < list.size(); i++) {
            for (int j = i + 1; j < list.size(); j++) {
                int d = Math.abs(list.get(i).ptrOffset() - list.get(j).ptrOffset());
                if (d > 0) {
                    best = Math.min(best, d);
                }
            }
        }
        return best == Integer.MAX_VALUE ? fallback : best / 4;
    }

    public SpriteSheet sheet(int slot) {
        return slot >= 0 && slot < sheets.length ? sheets[slot] : null;
    }

    /** How many frames a slot's table holds, for a table dumped out of it. */
    public int frameCount(int slot) {
        return slot >= 0 && slot < frames.size() ? frames.get(slot).size() : 0;
    }

    /** Frame {@code n} of a slot, falling back to the first when out of range. */
    public Frame frame(int slot, int n) {
        if (slot < 0 || slot >= frames.size()) {
            return new Frame(0, 0);
        }
        List<Frame> list = frames.get(slot);
        if (list.isEmpty()) {
            return new Frame(0, 0);
        }
        return list.get(n >= 0 && n < list.size() ? n : 0);
    }

    // ---- reading the frame tables out of the assembly ------------------------

    private static final Pattern LABEL = Pattern.compile("^(\\w+)_FRAMES:");
    private static final Pattern DCW = Pattern.compile(
            "^\\s*dc\\.w\\s+([0-9*+()\\s]+?)\\s*,\\s*([0-9*+()\\s]+?)\\s*$");

}
