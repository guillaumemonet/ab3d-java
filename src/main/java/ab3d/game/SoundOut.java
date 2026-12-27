package ab3d.game;

/**
 * Where the mixed sound goes: the sound card on a PC, the phone's audio track on Android.
 *
 * Sixteen-bit signed stereo, little-endian, at {@link ab3d.data.Samples#RATE}. {@link #write}
 * blocks while the output is full, which is what paces the mixing.
 */
public interface SoundOut {

    /** Opens the output; false when there is none, and the game then runs silent. */
    boolean open(int sampleRate, int bufferBytes);

    /** Hands over {@code length} bytes of sound, waiting for room if need be. */
    void write(byte[] data, int length);

    /** Silences the output while the game is not on screen, or lets it play again. */
    default void pause(boolean on) {
    }

    void close();
}
