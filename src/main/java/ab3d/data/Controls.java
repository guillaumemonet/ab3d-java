package ab3d.data;

import java.io.IOException;

/**
 * {@code CONTROLBUFFER} and {@code KVALTOASC}, from source/CONTROLLOOP.s.
 *
 * Twelve actions, each held as one Amiga raw key code, which is what the machine
 * hands the keyboard interrupt and what {@code KeyMap} is indexed by:
 * the action's raw code indexes it and that byte is tested. {@code CHANGECONTROLS} writes
 * a new code straight into the buffer and shows its name from
 * {@code KVALTOASC}, a table of four-character labels in raw-key order.
 *
 * Both are read from the source rather than copied here, which is worth doing
 * for one reason beyond tidiness: the defaults appear twice in the original,
 * once as the bytes of {@code CONTROLBUFFER} and once as the labels printed on
 * {@code CONTROL_TXT}, and reading the bytes means the screen and the bindings
 * cannot drift apart.
 */
public final class Controls {

    /** The rows of {@code CONTROL_TXT}, in the order {@code CONTROLBUFFER} holds. */
    public enum Action {
        TURN_LEFT("TURN LEFT"), TURN_RIGHT("TURN RIGHT"),
        FORWARD("FORWARDS"), BACKWARD("BACKWARDS"),
        FIRE("FIRE"), OPERATE("OPERATE DOOR/LIFT/SWITCH"),
        RUN("RUN"), FORCE_SIDESTEP("FORCE SIDESTEP"),
        SIDESTEP_LEFT("SIDESTEP LEFT"), SIDESTEP_RIGHT("SIDESTEP RIGHT"),
        DUCK("DUCK"), LOOK_BEHIND("LOOK BEHIND");

        public final String label;

        Action(String label) {
            this.label = label;
        }
    }

    /** {@code KEY_LINES}: the first rebindable row of {@code CONTROL_TXT}. */
    public static final int FIRST_ROW = 6;
    /** The print pointer moved 32 on: the column the key's name is printed at. */
    public static final int KEY_COLUMN = 32;
    /** The option after the twelve actions, which leaves for the main menu. */
    public static final int MAIN_MENU_OPTION = Action.values().length;

    /** One raw key code per action, as {@code CONTROLBUFFER} holds them. */
    private final int[] keys = new int[Action.values().length];
    /** {@code KVALTOASC}: a four-character name per raw key code. */
    private final String[] names;

    /** Le nombre de codes clavier bruts que la table des noms couvre. */
    public static final int KEY_CODES = 120;

    public static Controls load(GameData game) throws IOException {
        return fromExe(game.exe());
    }

    /** Les douze touches par défaut et les noms des touches, lus dans l'exécutable. */
    public static Controls fromExe(ShippedExe x) {
        ShippedExe.Span keys = ShippedExe.struct("CONTROLBUFFER");
        int[] k = new int[Action.values().length];
        for (int i = 0; i < k.length; i++) {
            k[i] = x.u8(keys.hunk(), keys.at() + i);
        }
        ShippedExe.Span names = ShippedExe.struct("KVALTOASC");
        String[] n = new String[KEY_CODES];
        for (int i = 0; i < n.length; i++) {
            n[i] = x.text(names.hunk(), names.at() + 4 * i, 4);
        }
        return new Controls(k, n);
    }

    Controls(int[] saved, String[] savedNames) {
        System.arraycopy(saved, 0, keys, 0, keys.length);
        names = savedNames.clone();
    }

    public int key(Action a) {
        return keys[a.ordinal()];
    }

    /** A byte at the action's index: the new code, straight into the buffer. */
    public void bind(Action a, int rawKey) {
        keys[a.ordinal()] = rawKey;
    }

    /** A four-character label indexed by raw code: what to print for a raw key. */
    public String name(int rawKey) {
        return rawKey >= 0 && rawKey < names.length ? names[rawKey] : "    ";
    }

    /** Which action a raw key drives, or null. */
    public Action actionFor(int rawKey) {
        for (Action a : Action.values()) {
            if (keys[a.ordinal()] == rawKey) {
                return a;
            }
        }
        return null;
    }

    /** How many names the table holds, for checking it was read whole. */
    public int nameCount() {
        return names.length;
    }
}
