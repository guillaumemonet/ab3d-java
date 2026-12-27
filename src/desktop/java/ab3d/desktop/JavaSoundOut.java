package ab3d.desktop;

import ab3d.game.SoundOut;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

/** The PC's sound card, through Java Sound. */
public final class JavaSoundOut implements SoundOut {

    private SourceDataLine line;

    @Override
    public boolean open(int sampleRate, int bufferBytes) {
        try {
            AudioFormat fmt = new AudioFormat(sampleRate, 16, 2, true, false);
            line = AudioSystem.getSourceDataLine(fmt);
            line.open(fmt, bufferBytes);
            line.start();
            return true;
        } catch (Exception e) {
            line = null;
            return false;
        }
    }

    @Override
    public void write(byte[] data, int length) {
        SourceDataLine l = line;
        if (l != null) {
            l.write(data, 0, length);
        }
    }

    @Override
    public void close() {
        if (line != null) {
            line.stop();
            line.close();
            line = null;
        }
    }
}
