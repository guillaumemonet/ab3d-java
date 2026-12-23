package ab3d.tools;

import fr.eloane.kit.adf.Adf;
import fr.eloane.kit.adf.AdfEntry;
import fr.eloane.kit.adf.AdfImages;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Ce que le kit lit sur des images de disquette (IPF, ADF, zip) : volume, empreinte,
 * numéro SPS, fichiers. Avec un second argument, compare chaque fichier à un dossier
 * d'extraction ({@code <dossier>/<volume>/…} ou {@code <dossier>/disk1|disk2/…}).
 *
 * <pre>KitDisks &lt;image ou zip&gt; [dossier d'extraction]</pre>
 */
public final class KitDisks {

    public static void main(String[] args) throws Exception {
        List<String> problems = new ArrayList<>();
        List<Adf> disks = AdfImages.read(Path.of(args[0]), problems);
        problems.forEach(p -> System.out.println("problème : " + p));
        int n = 0;
        for (Adf adf : disks) {
            n++;
            String sps = adf.ipf().map(i -> "SPS " + i.release() + " disque " + i.diskNumber()).orElse("pas d'IPF");
            System.out.printf("%s : volume %s, %s, %s, sha256 %s%n", adf.name(),
                    adf.volumeName().orElse("?"), adf.isFfs() ? "FFS" : "OFS", sps, adf.sha256());
            if (!adf.hasFileSystem()) {
                continue;
            }
            int files = 0, same = 0, differ = 0, absent = 0;
            for (AdfEntry e : adf.walk()) {
                if (!e.isFile()) {
                    continue;
                }
                files++;
                if (args.length < 2) {
                    System.out.printf("  %8d %s%n", e.size(), e.path());
                    continue;
                }
                Path old = Path.of(args[1], "disk" + n, e.path());
                if (!Files.isRegularFile(old)) {
                    absent++;
                    System.out.println("  absent de l'extraction : " + e.path());
                } else if (Arrays.equals(Files.readAllBytes(old), adf.read(e))) {
                    same++;
                } else {
                    differ++;
                    System.out.println("  différent : " + e.path());
                }
            }
            System.out.printf("  %d fichiers, %d identiques, %d différents, %d absents%n",
                    files, same, differ, absent);
        }
    }
}
