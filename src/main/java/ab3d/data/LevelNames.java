package ab3d.data;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code LEVEL_OPTS}: the sixteen level lines, from source/CONTROLLOOP.s.
 *
 * {@code READMAINMENU} copies one of them over {@code CURRENTLEVELLINE} with
 * {@code PUTINLINE}, indexed by {@code MAXLEVEL}, so they are already forty
 * characters wide and already centred -- nothing has to be laid out here.
 *
 * {@code SETPLAYERS} adds the letter a to {@code PLOPT}'s low byte to make the
 * file name, so the row number and the letter in {@code level_a} are the same
 * thing.
 */
public final class LevelNames {

    public static final int COUNT = 16;

    private final List<String> rows = new ArrayList<>();

    /** La largeur d'une ligne du menu. */
    public static final int WIDTH = 40;

    public static LevelNames load(GameData game) throws IOException {
        return fromExe(game.exe());
    }

    /** Seize lignes de quarante caractères, lues dans l'exécutable. */
    public static LevelNames fromExe(ShippedExe x) {
        ShippedExe.Span at = ShippedExe.struct("LEVEL_OPTS");
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < COUNT; i++) {
            rows.add(x.text(at.hunk(), at.at() + i * WIDTH, WIDTH));
        }
        return new LevelNames(rows);
    }

    LevelNames(List<String> rows) {
        this.rows.addAll(rows);
    }

    /** The line for a level, counting from nought as {@code MAXLEVEL} does. */
    public String line(int level) {
        return level >= 0 && level < rows.size() ? rows.get(level) : "";
    }

    /** The level plus the letter a, a byte add: the file that level lives in. */
    public static String fileName(int level) {
        return "level_" + (char) ('a' + level);
    }

    /** How many of the sixteen the source names. */
    public int count() {
        return rows.size();
    }
}
