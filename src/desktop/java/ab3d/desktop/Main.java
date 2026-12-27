package ab3d.desktop;

import ab3d.Ab3dGame;
import ab3d.data.Disks;
import ab3d.data.GameData;
import fr.eloane.kit.display.desktop.KitWindow;
import fr.eloane.kit.launcher.PortLauncher;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * The PC start-up: the kit's launcher (logo, finding or importing the two disks), then the
 * game in the kit's window (LWJGL), with the sound card and the keyboard.
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        // Le lanceur d'amiga-port-kit : logo, recherche des deux disquettes
        // (IPF, ADF ou zip), import si elles manquent ; puis elles sont
        // montées en mémoire et le jeu ne lit plus que là.
        try {
            var config = Disks.config();
            var set = PortLauncher.launch(config, PortLauncher.Options.defaults()
                    .withDirs(Disks.dirs(config)).withExitOnQuit(false));
            if (set == null || set.isEmpty()) {
                return;                   // le joueur a quitté sans disquettes
            }
            GameData.use(Disks.mount(set));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        Ab3dGame game = new Ab3dGame(args.length > 0 ? args[0] : null, new JavaSoundOut());
        KitWindow window = KitWindow.open("Alien Breed 3D", "ab3d", Ab3dGame.GEOMETRY);
        game.init();
        // The keyboard goes to the game as raw keys, through its own bindings
        // (CONTROL OPTIONS); the pad keeps only the gamepads, so the arrows and
        // Ctrl the kit binds by default are taken off it.
        for (int key : new int[] {GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_LEFT,
                GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_KEY_RIGHT_CONTROL}) {
            window.unbind(key);
        }
        window.onKey((key, scancode, pressed, mods) -> game.key(GlfwKeys.raw(key), pressed));
        window.run(game);
        game.close();
        window.close();
    }
}
