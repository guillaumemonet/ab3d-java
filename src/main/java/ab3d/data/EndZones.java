package ab3d.data;

import java.io.IOException;
import java.util.regex.Pattern;

/**
 * {@code ENDZONES}, from source/jg.s: the room that finishes each level.
 *
 * The whole of the win condition is one comparison in the main loop --
 * the first word of the room {@code PLR1_Roompt} points at, its zone number,
 * against the level's word of {@code ENDZONES}, and if they are equal, on to
 * {@code end} -- so a level is over when the player walks into one particular room of
 * it. There is no exit switch and no boss: one zone number a level, sixteen of
 * them, written out with a comment above each.
 *
 * Losing is the same test the other way round. {@code PLR1_energy} at or below nought,
 * as a signed word, sends the game to the same place, and what decides between the two is a
 * single test of whether {@code Energy} is above nought ({@code wevewon}) once it gets there.
 */
public final class EndZones {

    private static final Pattern ROW =
            Pattern.compile("^\\s*dc\\.w\\s+(-?\\d+)\\s*$");

    private int[] zones;

    /**
     * Reads the table from the assembly, or takes the saved answer.
     *
     * The generated table is what this very parser produced, so the two cannot
     * disagree; reading the source is kept because it is what the checks compare
     * against, and because a changed source should still win.
     */
    public static EndZones load(GameData game) throws IOException {
        return fromExe(game.exe());
    }

    /** Seize mots, un par niveau, lus dans l'exécutable. */
    public static EndZones fromExe(ShippedExe x) {
        ShippedExe.Span at = ShippedExe.struct("ENDZONES");
        int[] zones = new int[LevelNames.COUNT];
        for (int i = 0; i < zones.length; i++) {
            zones[i] = x.s16(at.hunk(), at.at() + 2 * i);
        }
        return new EndZones(zones);
    }

    EndZones(int[] saved) {
        zones = saved.clone();
    }

    /** Which room ends the level, counting from nought as {@code MAXLEVEL} does. */
    public int of(int level) {
        return level >= 0 && level < zones.length ? zones[level] : -1;
    }

    public int count() {
        return zones.length;
    }
}
