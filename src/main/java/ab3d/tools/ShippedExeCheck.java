package ab3d.tools;

import ab3d.data.GameData;
import ab3d.data.ShippedExe;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;

/**
 * Dépacke l'{@code abd.pk} de la disquette 1 et vérifie la disposition notée dans
 * {@code abd-pk.properties} : chaque table et chaque modèle pris dans l'exécutable doit être
 * identique au fichier de même nom de l'archive des sources, sauf les trois que le jeu livré porte
 * dans une autre version. La table de l'eau doit être faite de couleurs sur douze bits.
 *
 * <pre>java -Dab3d.root=../ab3d-rtg ab3d.tools.ShippedExeCheck</pre>
 */
public final class ShippedExeCheck {

    /** Les tables dont la version livrée diffère des sources publiées. */
    private static final Set<String> DIFFER = Set.of("Texturemaps", "brightenfile", "optcop");

    public static void main(String[] args) throws Exception {
        GameData game = GameData.fromSystemProperty();
        long t0 = System.nanoTime();
        ShippedExe exe = game.shippedExe();
        if (exe == null) {
            System.out.println("ÉCHEC : abd.pk illisible ou d'une autre édition");
            System.exit(1);
        }
        System.out.printf("dépacké en %.0f ms%n", (System.nanoTime() - t0) / 1e6);
        int bad = 0;
        for (String name : ShippedExe.names()) {
            bad += compare(name, exe.table(name), game.root().resolve("includes").resolve(name),
                           DIFFER.contains(name));
        }
        for (String name : ShippedExe.models()) {
            bad += compare(name, exe.model(name), game.root().resolve("newvectobj").resolve(name), false);
        }
        byte[] br = exe.table("brightenfile");
        int notColour = 0;
        for (int i = 0; i < br.length; i += 2) {
            if ((br[i] & 0xf0) != 0) {
                notColour++;
            }
        }
        System.out.println("brightenfile : " + br.length / 2 + " mots, " + notColour
                           + " qui ne sont pas des couleurs sur douze bits");
        if (notColour != 0) {
            bad++;
        }
        System.out.println(bad == 0 ? "OK" : "ÉCHEC : " + bad);
        System.exit(bad == 0 ? 0 : 1);
    }

    private static int compare(String name, byte[] got, Path source, boolean shouldDiffer)
            throws Exception {
        if (!Files.isRegularFile(source)) {
            System.out.printf("%-17s pas dans l'arbre des sources, non comparé%n", name);
            return 0;
        }
        boolean eq = Arrays.equals(Files.readAllBytes(source), got);
        boolean expected = shouldDiffer != eq;
        System.out.printf("%-17s %s%s%n", name, eq ? "identique aux sources" : "différent des sources",
                          expected ? "" : "   <-- INATTENDU");
        return expected ? 0 : 1;
    }
}
