package ab3d.data;

import fr.eloane.kit.adf.Adf;
import fr.eloane.kit.data.DataDirs;
import fr.eloane.kit.data.DiskScanner;
import fr.eloane.kit.data.DiskSet;
import fr.eloane.kit.data.PortConfig;
import fr.eloane.kit.data.ScanResult;
import fr.eloane.kit.data.vfs.MemoryVolume;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Les deux disquettes du jeu, lues directement par amiga-port-kit : rien n'est extrait.
 *
 * <p>Les disquettes attendues sont décrites dans {@code config_adf.json} (images de préservation
 * de la SPS, release 0624). Le kit les cherche, IPF, ADF ou zip, dans {@code -Dab3d.adf},
 * {@code -Dport.adf.dir}, {@code PORT_ADF_DIR}, {@code ~/.amiga-ports/ab3d/adf} (où vont les
 * imports), {@code ./adf} et {@code ../adf}, puis les monte ensemble en mémoire, en lecture seule :
 * la disquette 1 (l'exécutable, {@code includes/}), puis la 2 (les niveaux, les sons). Comme sous
 * AmigaDOS, la casse des noms ne compte pas.
 */
public final class Disks {

    /** Les disquettes montées, dans l'ordre (identifiants de config_adf.json). */
    public static final List<String> MOUNT_ORDER = List.of("disk1", "disk2");

    private Disks() {
    }

    /** {@code config_adf.json}, rangé avec les classes. */
    public static PortConfig config() throws IOException {
        return PortConfig.locate(Disks.class.getClassLoader());
    }

    /** Les dossiers où chercher, {@code -Dab3d.adf} en tête s'il est donné. */
    public static DataDirs dirs(PortConfig config) {
        DataDirs base = DataDirs.desktop(config);
        String forced = System.getProperty("ab3d.adf");
        if (forced == null) {
            return base;
        }
        List<Path> search = new ArrayList<>();
        search.add(Path.of(forced).toAbsolutePath().normalize());
        search.addAll(base.search());
        return new DataDirs(base.storage(), search);
    }

    /** Monte les disquettes que le lanceur a trouvées ou importées. */
    public static Path mount(DiskSet set) throws IOException {
        List<Adf> disks = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String id : MOUNT_ORDER) {
            set.disk(id).ifPresentOrElse(disks::add, () -> missing.add(id));
        }
        if (!missing.isEmpty()) {
            throw new IOException("disquettes manquantes : " + missing);
        }
        return MemoryVolume.mount("ab3d", disks, (path, data) -> data);
    }

    /**
     * Sans fenêtre : cherche les disquettes dans les dossiers du kit et les monte. Pour les
     * outils et les vérifications.
     */
    public static Path find() throws IOException {
        PortConfig config = config();
        DataDirs dirs = dirs(config);
        ScanResult r = new DiskScanner(config, dirs).scan((file, problem) -> { });
        if (!r.complete()) {
            throw new IOException("disquettes introuvables : "
                    + r.missing().stream().map(PortConfig.DiskSpec::label)
                            .collect(Collectors.joining(", "))
                    + " (cherchées dans " + dirs.search() + ")");
        }
        return mount(r.disks());
    }
}
