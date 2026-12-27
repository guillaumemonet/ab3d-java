package ab3d.game;

/**
 * {@code KeyMap}: a byte per Amiga raw key, set while the key is down.
 *
 * The game reads the keyboard through this and nothing else --
 * a key's configured raw code indexes the bytes and one is tested -- so the configured bindings
 * are raw key codes and every routine that wants a key indexes the same array.
 * The window's keys reach it already turned into raw codes ({@code ab3d.desktop.GlfwKeys}
 * on a PC). Keeping that shape here rather than binding named actions to window keys is what
 * lets {@code CHANGECONTROLS} mean anything: rebinding writes a number into
 * {@code CONTROLBUFFER}, and the number is only useful if the key state is
 * indexed the same way.
 *
 * Clearing the key's byte appears where the original wants a key to count once
 * rather than repeat -- the duck key does it -- so clearing an entry is part of
 * reading it, not a convenience added here.
 */
public final class KeyMap {

    /** Raw key codes run from nought to 103. */
    public static final int SIZE = 0x68;

    private final boolean[] down = new boolean[SIZE];

    /**
     * Keys held through the pad (touch pad, gamepad): the raw key each held button stands
     * for, kept apart from the keyboard so that letting go of one does not lift the other.
     */
    private final boolean[] pad = new boolean[SIZE];

    /** A raw key going down or up on the keyboard. */
    public void set(int rawKey, boolean pressed) {
        if (rawKey >= 0 && rawKey < SIZE) {
            down[rawKey] = pressed;
        }
    }

    /** A raw key held, or no longer, through the pad. */
    public void pad(int rawKey, boolean held) {
        if (rawKey >= 0 && rawKey < SIZE) {
            pad[rawKey] = held;
        }
    }

    /** Whether the key's byte is set. */
    public boolean down(int rawKey) {
        return rawKey >= 0 && rawKey < SIZE && (down[rawKey] || pad[rawKey]);
    }

    /** The key's byte cleared after the test: read it once and put it back down. */
    public boolean take(int rawKey) {
        if (rawKey < 0 || rawKey >= SIZE || !down[rawKey]) {
            return false;
        }
        down[rawKey] = false;
        return true;
    }

    public void clear() {
        java.util.Arrays.fill(down, false);
        java.util.Arrays.fill(pad, false);
    }
}
