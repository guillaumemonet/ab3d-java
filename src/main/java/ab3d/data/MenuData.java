package ab3d.data;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The option screens, read out of source/CONTROLLOOP.s.
 *
 * They are not a data file. Each screen is a block of thirty-two
 * quoted byte-string lines of forty characters -- laid out in the source with a
 * ruler comment above them so the author could count columns -- followed by a
 * list of three-word entries, left, top and width, naming the lines that can be
 * chosen, ending on a {@code -1}. {@code MENUDATA} pairs the two up and
 * {@code OptScrn} indexes it.
 *
 * Reading the assembly at runtime rather than copying the text here keeps the
 * one copy: the level names, the credits and the key list are all in those
 * blocks, and a transcription of them would be a second thing to keep right.
 */
public final class MenuData {

    public static final int COLUMNS = 40, ROWS = 32;

    /** Three words, left, top and width: one line that can be chosen. */
    public record Option(int left, int top, int width) {}

    /** One entry of {@code MENUDATA}. */
    public record Screen(String name, char[][] text, List<Option> options) {
        /** {@code CURRENTLEVELLINE}, which {@code PUTINLINE} rewrites. */
        public void setLine(int row, String s) {
            for (int i = 0; i < COLUMNS; i++) {
                text[row][i] = i < s.length() ? s.charAt(i) : ' ';
            }
        }
    }

    /** The screens in {@code MENUDATA} order, which is what {@code OptScrn} is. */
    public final List<Screen> screens = new ArrayList<>();
    private final Map<String, Screen> byName = new LinkedHashMap<>();

    /** {@code OptScrn} set to nought: the one the main loop starts on. */
    public static final int ONE_PLAYER = 0;

    public Screen screen(String name) {
        return byName.get(name);
    }

    /**
     * Les écrans, dans l'ordre de la table des menus ; les noms sont ceux qu'emploie le menu. Le
     * huitième, celui de la protection contre la copie, n'est pas lu : le jeu n'en a pas.
     */
    public static final String[] NAMES = {
        "ONEPLAYERMENU_TXT", "INSTRUCTIONS_TXT", "CREDITMENU_TXT", "ASKFORDISK_TXT",
        "MASTERPLAYERMENU_TXT", "SLAVEPLAYERMENU_TXT", "CONTROL_TXT",
    };

    public static MenuData load(GameData game) throws IOException {
        return fromExe(game.exe());
    }

    /**
     * Dans l'exécutable : deux pointeurs par écran, vers son texte (trente-deux lignes de quarante
     * caractères, à la suite) et vers ses choix (quatre mots chacun, gauche, haut, largeur et un
     * drapeau, jusqu'à un mot de -1).
     *
     * Un texte n'a que trente et une lignes : la trente-deuxième lue en place serait le début de ce
     * qui suit, que personne n'a choisi. Une ligne qui contient autre chose que des caractères
     * imprimables est donc laissée en blanc.
     */
    public static MenuData fromExe(ShippedExe x) {
        ShippedExe.Span table = ShippedExe.struct("MENUDATA");
        String[][] text = new String[NAMES.length][ROWS];
        int[][] options = new int[NAMES.length][];
        for (int i = 0; i < NAMES.length; i++) {
            ShippedExe.Span t = x.pointer(table.hunk(), table.at() + 8 * i);
            for (int r = 0; r < ROWS; r++) {
                String row = x.text(t.hunk(), t.at() + r * COLUMNS, COLUMNS);
                text[i][r] = row.chars().allMatch(c -> c >= 0x20 && c < 0x7f)
                        ? row : " ".repeat(COLUMNS);
            }
            ShippedExe.Span o = x.pointer(table.hunk(), table.at() + 8 * i + 4);
            List<Integer> flat = new ArrayList<>();
            for (int p = o.at(); x.s16(o.hunk(), p) >= 0; p += 8) {
                flat.add(x.s16(o.hunk(), p));
                flat.add(x.s16(o.hunk(), p + 2));
                flat.add(x.s16(o.hunk(), p + 4));
            }
            options[i] = flat.stream().mapToInt(Integer::intValue).toArray();
        }
        return new MenuData(NAMES, text, options);
    }

    /** Puts back what the parser found: a name, its rows, and its choices. */
    MenuData(String[] names, String[][] text, int[][] options) {
        for (int i = 0; i < names.length; i++) {
            char[][] rows = new char[ROWS][];
            for (int r = 0; r < ROWS; r++) {
                rows[r] = text[i][r].toCharArray();
            }
            List<Option> opts = new ArrayList<>();
            for (int o = 0; o + 2 < options[i].length; o += 3) {
                opts.add(new Option(options[i][o], options[i][o + 1],
                                    options[i][o + 2]));
            }
            Screen s = new Screen(names[i], rows, opts);
            screens.add(s);
            byName.put(names[i], s);
        }
    }

}
