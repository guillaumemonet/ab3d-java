package ab3d.android;

import ab3d.game.SoundOut;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/** The sound of the phone: an {@link AudioTrack} the mixer writes into, which paces it. */
final class TrackOut implements SoundOut {

    private AudioTrack track;
    private volatile boolean paused;

    @Override
    public synchronized boolean open(int sampleRate, int bufferBytes) {
        int min = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) {
            return false;
        }
        track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(Math.max(min, bufferBytes))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        if (!paused) {
            track.play();
        }
        return true;
    }

    @Override
    public void write(byte[] data, int length) {
        AudioTrack t = track;
        if (t != null) {
            // blocks while the buffer is full, and while the track is paused
            t.write(data, 0, length, AudioTrack.WRITE_BLOCKING);
        }
    }

    @Override
    public synchronized void pause(boolean on) {
        paused = on;
        if (track != null) {
            if (on) {
                track.pause();
            } else {
                track.play();
            }
        }
    }

    @Override
    public synchronized void close() {
        if (track != null) {
            track.pause();
            track.flush();
            track.release();
            track = null;
        }
    }
}
