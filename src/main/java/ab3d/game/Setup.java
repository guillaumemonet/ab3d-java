package ab3d.game;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * Les réglages du joueur gardés d'une partie à l'autre.
 *
 * Les disquettes ne sont plus demandées ici : le lanceur d'amiga-port-kit les cherche, propose de
 * les importer et les range dans {@code ~/.amiga-ports/ab3d/adf} (voir {@link ab3d.data.Disks}).
 */
public final class Setup {

    /** Où les réglages sont rangés. */
    public static Path home() {
        String override = System.getProperty("ab3d.home");
        if (override != null) {
            return Paths.get(override);
        }
        return Paths.get(System.getProperty("user.home"), ".ab3d-java");
    }

    private Setup() {
    }

    private static final String OPTIONS = "options.properties", KEY_GRAPHICS = "graphics";

    /** Whether the finer picture was chosen last time; it is until told otherwise. */
    public static boolean extendedGraphics() {
        Properties p = new Properties();
        try (var in = Files.newInputStream(home().resolve(OPTIONS))) {
            p.load(in);
        } catch (IOException ignored) {
            // nothing chosen yet
        }
        return !"original".equals(p.getProperty(KEY_GRAPHICS));
    }

    public static void saveExtendedGraphics(boolean extended) {
        Properties p = new Properties();
        p.setProperty(KEY_GRAPHICS, extended ? "extended" : "original");
        try {
            Files.createDirectories(home());
            try (var out = Files.newOutputStream(home().resolve(OPTIONS))) {
                p.store(out, "Alien Breed 3D");
            }
        } catch (IOException ignored) {
            // not being able to remember only means choosing again next time
        }
    }
}
