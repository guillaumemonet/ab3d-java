package ab3d.data;

import java.io.IOException;

/**
 * {@code ColBoxTable}, from source/ObjectMove: how big each kind of thing is.
 *
 * Four words each, indexed by the type byte at sixteen of an object record, and
 * the table is commented type by type -- red scurrying alien, medipack, bullet,
 * gun, key, player one, robot, and so on -- which is what confirms the dispatch
 * numbers from a second place.
 *
 * The first word is the half-width: {@code CalcPLR1InLine} compares it against
 * the sideways distance from the player's line of sight, and {@code Collision}
 * against the larger of the two distances on the ground. The second and third
 * are a vertical box -- how far below the object's height it starts, and how
 * tall it is -- which the shots and {@code Collision} test against.
 */
public final class ColBox {

    public static final int WORDS = 4;

    private int[][] rows;

    /** Le nombre de types d'objets que la table décrit. */
    public static final int TYPES = 20;

    public static ColBox load(GameData game) throws IOException {
        return fromExe(game.exe());
    }

    /** Vingt lignes de quatre mots, lues dans l'exécutable. */
    public static ColBox fromExe(ShippedExe x) {
        ShippedExe.Span at = ShippedExe.struct("ColBoxTable");
        int[] w = new int[TYPES], h = new int[TYPES], s = new int[TYPES];
        for (int i = 0; i < TYPES; i++) {
            int row = at.at() + i * WORDS * 2;
            w[i] = x.s16(at.hunk(), row);
            h[i] = x.s16(at.hunk(), row + 2);
            s[i] = x.s16(at.hunk(), row + 4);
        }
        return new ColBox(w, h, s);
    }

    ColBox(int[] width, int[] height, int[] span) {
        rows = new int[width.length][];
        for (int i = 0; i < width.length; i++) {
            rows[i] = new int[]{width[i], height[i],
                                i < span.length ? span[i] : 0, 0};
        }
    }

    /** The box's first word, compared as a signed word: how far off the line of sight still counts. */
    public int width(int type) {
        return type >= 0 && type < rows.length ? rows[type][0] : 0;
    }

    /** The box's second word, compared as a signed word: how far above or below still counts as a hit. */
    public int height(int type) {
        return type >= 0 && type < rows.length ? rows[type][1] : 0;
    }

    /**
     * The third word of the type's eight-byte entry of {@code ColBoxTable},
     * added as a 16-bit word: how tall the box is, from the bottom that
     * {@link #height} sets below the object's own height. {@code Collision}
     * is the only reader.
     */
    public int span(int type) {
        return type >= 0 && type < rows.length ? rows[type][2] : 0;
    }

    public int count() {
        return rows.length;
    }
}
