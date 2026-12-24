package ab3d.game;

import org.lwjgl.glfw.GLFW;

/**
 * {@code KeyMap}: a byte per Amiga raw key, set while the key is down.
 *
 * The game reads the keyboard through this and nothing else --
 * a key's configured raw code indexes the bytes and one is tested -- so the configured bindings
 * are raw key codes and every routine that wants a key indexes the same array.
 * Keeping that shape here rather than binding named actions to window keys is what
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
     * GLFW key code to Amiga raw key.
     *
     * The two are unrelated numberings -- GLFW names the keys by where they sit
     * on a US keyboard, whatever the layout -- so the crossing is written out. Anything not here simply never
     * reaches the game, which is the same as a key the Amiga had no code for.
     */
    private static final int[][] CROSSING = {
        {GLFW.GLFW_KEY_GRAVE_ACCENT, 0x00},
        {GLFW.GLFW_KEY_1, 0x01}, {GLFW.GLFW_KEY_2, 0x02}, {GLFW.GLFW_KEY_3, 0x03},
        {GLFW.GLFW_KEY_4, 0x04}, {GLFW.GLFW_KEY_5, 0x05}, {GLFW.GLFW_KEY_6, 0x06},
        {GLFW.GLFW_KEY_7, 0x07}, {GLFW.GLFW_KEY_8, 0x08}, {GLFW.GLFW_KEY_9, 0x09},
        {GLFW.GLFW_KEY_0, 0x0a}, {GLFW.GLFW_KEY_MINUS, 0x0b},
        {GLFW.GLFW_KEY_EQUAL, 0x0c}, {GLFW.GLFW_KEY_BACKSLASH, 0x0d},
        {GLFW.GLFW_KEY_Q, 0x10}, {GLFW.GLFW_KEY_W, 0x11}, {GLFW.GLFW_KEY_E, 0x12},
        {GLFW.GLFW_KEY_R, 0x13}, {GLFW.GLFW_KEY_T, 0x14}, {GLFW.GLFW_KEY_Y, 0x15},
        {GLFW.GLFW_KEY_U, 0x16}, {GLFW.GLFW_KEY_I, 0x17}, {GLFW.GLFW_KEY_O, 0x18},
        {GLFW.GLFW_KEY_P, 0x19}, {GLFW.GLFW_KEY_LEFT_BRACKET, 0x1a},
        {GLFW.GLFW_KEY_RIGHT_BRACKET, 0x1b},
        {GLFW.GLFW_KEY_KP_1, 0x1d}, {GLFW.GLFW_KEY_KP_2, 0x1e},
        {GLFW.GLFW_KEY_KP_3, 0x1f},
        {GLFW.GLFW_KEY_A, 0x20}, {GLFW.GLFW_KEY_S, 0x21}, {GLFW.GLFW_KEY_D, 0x22},
        {GLFW.GLFW_KEY_F, 0x23}, {GLFW.GLFW_KEY_G, 0x24}, {GLFW.GLFW_KEY_H, 0x25},
        {GLFW.GLFW_KEY_J, 0x26}, {GLFW.GLFW_KEY_K, 0x27}, {GLFW.GLFW_KEY_L, 0x28},
        {GLFW.GLFW_KEY_SEMICOLON, 0x29}, {GLFW.GLFW_KEY_APOSTROPHE, 0x2a},
        {GLFW.GLFW_KEY_KP_4, 0x2d}, {GLFW.GLFW_KEY_KP_5, 0x2e},
        {GLFW.GLFW_KEY_KP_6, 0x2f},
        {GLFW.GLFW_KEY_Z, 0x31}, {GLFW.GLFW_KEY_X, 0x32}, {GLFW.GLFW_KEY_C, 0x33},
        {GLFW.GLFW_KEY_V, 0x34}, {GLFW.GLFW_KEY_B, 0x35}, {GLFW.GLFW_KEY_N, 0x36},
        {GLFW.GLFW_KEY_M, 0x37}, {GLFW.GLFW_KEY_COMMA, 0x38},
        {GLFW.GLFW_KEY_PERIOD, 0x39}, {GLFW.GLFW_KEY_SLASH, 0x3a},
        {GLFW.GLFW_KEY_KP_7, 0x3d}, {GLFW.GLFW_KEY_KP_8, 0x3e},
        {GLFW.GLFW_KEY_KP_9, 0x3f},
        {GLFW.GLFW_KEY_SPACE, 0x40}, {GLFW.GLFW_KEY_BACKSPACE, 0x41},
        {GLFW.GLFW_KEY_TAB, 0x42}, {GLFW.GLFW_KEY_KP_ENTER, 0x43},
        {GLFW.GLFW_KEY_ENTER, 0x44}, {GLFW.GLFW_KEY_ESCAPE, 0x45},
        {GLFW.GLFW_KEY_DELETE, 0x46}, {GLFW.GLFW_KEY_KP_SUBTRACT, 0x4a},
        {GLFW.GLFW_KEY_UP, 0x4c}, {GLFW.GLFW_KEY_DOWN, 0x4d},
        {GLFW.GLFW_KEY_RIGHT, 0x4e}, {GLFW.GLFW_KEY_LEFT, 0x4f},
        {GLFW.GLFW_KEY_F1, 0x50}, {GLFW.GLFW_KEY_F2, 0x51}, {GLFW.GLFW_KEY_F3, 0x52},
        {GLFW.GLFW_KEY_F4, 0x53}, {GLFW.GLFW_KEY_F5, 0x54}, {GLFW.GLFW_KEY_F6, 0x55},
        {GLFW.GLFW_KEY_F7, 0x56}, {GLFW.GLFW_KEY_F8, 0x57}, {GLFW.GLFW_KEY_F9, 0x58},
        {GLFW.GLFW_KEY_F10, 0x59},
        {GLFW.GLFW_KEY_KP_DIVIDE, 0x5c}, {GLFW.GLFW_KEY_KP_MULTIPLY, 0x5d},
        {GLFW.GLFW_KEY_KP_ADD, 0x5e},
        {GLFW.GLFW_KEY_LEFT_SHIFT, 0x60}, {GLFW.GLFW_KEY_RIGHT_SHIFT, 0x61},
        {GLFW.GLFW_KEY_CAPS_LOCK, 0x62}, {GLFW.GLFW_KEY_LEFT_CONTROL, 0x63},
        {GLFW.GLFW_KEY_RIGHT_CONTROL, 0x63},
        {GLFW.GLFW_KEY_LEFT_ALT, 0x64}, {GLFW.GLFW_KEY_RIGHT_ALT, 0x65},
        {GLFW.GLFW_KEY_LEFT_SUPER, 0x66}, {GLFW.GLFW_KEY_RIGHT_SUPER, 0x67},
    };

    private static final int[] TO_RAW = buildToRaw();

    private static int[] buildToRaw() {
        int max = 0;
        for (int[] pair : CROSSING) {
            max = Math.max(max, pair[0]);
        }
        int[] out = new int[max + 1];
        java.util.Arrays.fill(out, -1);
        for (int[] pair : CROSSING) {
            out[pair[0]] = pair[1];
        }
        return out;
    }

    /** The raw key a GLFW key code stands for, or -1. */
    public static int raw(int key) {
        return key >= 0 && key < TO_RAW.length ? TO_RAW[key] : -1;
    }

    public void set(int key, boolean pressed) {
        int r = raw(key);
        if (r >= 0 && r < SIZE) {
            down[r] = pressed;
        }
    }

    /** Whether the key's byte is set. */
    public boolean down(int rawKey) {
        return rawKey >= 0 && rawKey < SIZE && down[rawKey];
    }

    /** The key's byte cleared after the test: read it once and put it back down. */
    public boolean take(int rawKey) {
        if (!down(rawKey)) {
            return false;
        }
        down[rawKey] = false;
        return true;
    }

    public void clear() {
        java.util.Arrays.fill(down, false);
    }
}
