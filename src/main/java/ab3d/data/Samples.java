package ab3d.data;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The sound effects, from {@code SFX_NAMES} in source/loadfromdisk.s and the
 * files on the second floppy.
 *
 * {@code LOAD_SFX} walks a table of name and length pairs and loads each one
 * into {@code SampleList}, so the position in that table is what every
 * sample number put in {@code Samplenum} in the game means. Reading the table rather than
 * numbering the files by hand matters because two entries are commented out --
 * and a reader that counted the files would put everything after them one slot
 * wrong, which would give the wrong sound for every event past the tenth.
 *
 * The lengths in the table are a second opinion on the same thing: every file on
 * the disk is exactly as long as the table says, except the teleport, which is a
 * thousand bytes longer than its entry claims.
 *
 * They are raw signed eight-bit mono. jg.s sets the audio period to four hundred
 * and forty-three, and the Amiga's clock divided by that is a little over eight
 * thousand samples a second.
 */
public final class Samples {

    /** Written to the audio period register: the period every channel is set to. */
    public static final int PERIOD = 443;
    /** The PAL clock, so the rate is this over the period. */
    public static final int PAL_CLOCK = 3546895;
    public static final float RATE = (float) PAL_CLOCK / PERIOD;

    /** One entry: what the table calls it, how long it says, and the bytes. */
    public record Sample(String name, int statedLength, byte[] data) {}

    private final List<Sample> samples = new ArrayList<>();

    /**
     * La table des sons, lue dans l'exécutable, et les sons eux-mêmes, lus sur la disquette 2.
     *
     * Dans l'exécutable : un pointeur vers le chemin du fichier ({@code AB3D2:sounds/...}, terminé
     * par un zéro) et sa longueur annoncée, par entrée, jusqu'à un long de -1.
     */
    public static Samples load(GameData game) throws IOException {
        ShippedExe x = game.exe();
        ShippedExe.Span table = ShippedExe.struct("SFX_NAMES");
        List<String> names = new ArrayList<>();
        List<Integer> lengths = new ArrayList<>();
        for (int p = table.at(); x.s32(table.hunk(), p) != -1; p += 8) {
            ShippedExe.Span name = x.pointer(table.hunk(), p);
            String path = name == null ? "" : x.cString(name.hunk(), name.at());
            names.add(path.substring(path.lastIndexOf('/') + 1).toLowerCase(java.util.Locale.ROOT));
            lengths.add(x.s32(table.hunk(), p + 4));
        }
        return new Samples(names.toArray(new String[0]),
                           lengths.stream().mapToInt(Integer::intValue).toArray(), game.sounds());
    }

    Samples(String[] names, int[] lengths, Path disk) throws IOException {
        Path dir = disk;
        for (int i = 0; i < names.length; i++) {
            Path file = dir.resolve(names[i]);
            byte[] data = Files.isRegularFile(file) ? Files.readAllBytes(file)
                                                    : new byte[0];
            samples.add(new Sample(names[i], lengths[i], data));
        }
    }

    public int count() {
        return samples.size();
    }

    public Sample get(int n) {
        return n >= 0 && n < samples.size() ? samples.get(n) : null;
    }

    /** Whether a slot has any sound in it at all. */
    public boolean has(int n) {
        Sample s = get(n);
        return s != null && s.data().length > 0;
    }
}
