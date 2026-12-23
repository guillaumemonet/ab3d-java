package ab3d.data;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Où le jeu prend ses fichiers : les deux disquettes d'origine, montées par amiga-port-kit.
 *
 * <p>Tout ce que le jeu lit vient de là : les niveaux, les sons, les sprites, les textures sur les
 * disquettes, et ce que l'exécutable {@code abd.pk} avait compilé en lui (tables, palettes, modèles
 * 3D), dépacké de ce même exécutable par {@link ShippedExe}. Le dépôt ne porte aucune donnée du jeu.
 *
 * <p>L'arbre des sources publiées ne sert qu'au développement -- les niveaux de test des auteurs et
 * les vérifications qui comparent le portage aux sources -- et seulement s'il est désigné
 * explicitement par {@code -Dab3d.root}. Sans cette option, rien n'est lu hors des disquettes.
 */
public final class GameData {

    /** Les disquettes montées : la racine d'un volume en mémoire. */
    private final Path disks;
    /** L'arbre des sources désigné par {@code -Dab3d.root}, ou null. */
    private final Path root;

    private GameData(Path disks, Path root) {
        this.disks = disks;
        this.root = root == null ? null : root.toAbsolutePath().normalize();
    }

    private static Path mounted;

    /**
     * Les disquettes déjà montées par le lanceur ({@link #use}), ou, à défaut, cherchées et montées
     * sans fenêtre (outils, vérifications). Un seul montage par exécution.
     */
    public static synchronized GameData fromSystemProperty() {
        if (mounted == null) {
            try {
                mounted = Disks.find();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        String src = System.getProperty("ab3d.root");
        return new GameData(mounted, src == null || src.isBlank() ? null : Paths.get(src));
    }

    /** Ce que le lanceur a monté, pour toute la suite. */
    public static synchronized void use(Path volume) {
        mounted = volume;
    }

    /** Les mêmes disquettes, avec un autre arbre des sources (vérifications). */
    public GameData withRoot(Path otherRoot) {
        return new GameData(disks, otherRoot);
    }

    /** La racine des disquettes montées. */
    public Path disks() {
        return disks;
    }

    /** L'arbre des sources publiées (outils de développement), désigné par {@code -Dab3d.root}. */
    public Path root() {
        if (root == null) {
            throw new IllegalStateException(
                    "cet outil compare aux sources de Team17 : -Dab3d.root=<dossier des sources>");
        }
        return root;
    }

    /** Vrai si un arbre des sources a été désigné. */
    public boolean hasRoot() {
        return root != null;
    }

    /** Les niveaux de la disquette 2, par exemple {@code level_a}, en minuscules. */
    public java.util.List<String> diskLevels() {
        java.util.List<String> out = new java.util.ArrayList<>();
        Path dir = disks.resolve("levels");
        if (Files.isDirectory(dir)) {
            try (var s = Files.list(dir)) {
                s.filter(Files::isDirectory)
                 .filter(p -> Files.isRegularFile(p.resolve("twolev.bin")))
                 .map(p -> p.getFileName().toString().toLowerCase(java.util.Locale.ROOT))
                 .sorted()
                 .forEach(out::add);
            } catch (IOException ignored) {
                // un dossier illisible : pas de niveaux
            }
        }
        return out;
    }

    /**
     * Un fichier de {@code includes/} : celui des disquettes, sinon, pour le développement, celui
     * de l'arbre des sources.
     */
    public Path include(String name) {
        Path onDisk = disks.resolve("includes").resolve(name);
        if (Files.isRegularFile(onDisk) || root == null) {
            return onDisk;
        }
        return root.resolve("includes").resolve(name);
    }

    /**
     * Les octets d'un fichier de {@code includes/} : pris dans l'exécutable s'il y était compilé,
     * sinon sur les disquettes, sinon dans l'arbre des sources.
     *
     * @throws IOException quand aucun ne l'a
     */
    public byte[] bytes(String name) throws IOException {
        if (ShippedExe.provides(name)) {
            return exe().table(name);
        }
        Path p = include(name);
        if (Files.isRegularFile(p)) {
            return Files.readAllBytes(p);
        }
        throw new IOException("pas de « " + name + " » sur les disquettes");
    }

    private ShippedExe exe;

    /** L'exécutable de la disquette 1, dépacké une fois. */
    public synchronized ShippedExe shippedExe() {
        if (exe == null) {
            try {
                exe = ShippedExe.load(Files.readAllBytes(disks.resolve("abd.pk")));
            } catch (IOException e) {
                exe = null;
            }
        }
        return exe;
    }

    /** L'exécutable dépacké, ou une erreur s'il manque ou n'est pas de l'édition connue. */
    public ShippedExe exe() throws IOException {
        ShippedExe e = shippedExe();
        if (e == null) {
            throw new IOException("abd.pk illisible ou d'une autre édition sur la disquette 1");
        }
        return e;
    }

    /** Un modèle 3D ({@code robot.vec}…), tel que l'exécutable le porte. */
    public byte[] vector(String name) throws IOException {
        byte[] model = exe().model(name);
        if (model == null) {
            throw new IOException("pas de modèle « " + name + " » dans abd.pk");
        }
        return model;
    }

    /** Vrai si {@link #bytes} le trouverait, sans le lire. */
    public boolean has(String name) {
        return (ShippedExe.provides(name) && shippedExe() != null)
               || Files.isRegularFile(include(name));
    }

    /** Les sons, sur la disquette 2. */
    public Path sounds() {
        return disks.resolve("sounds");
    }

    /** Les niveaux livrés tels que les sources les rangent (développement). */
    public Path gameLevels() {
        return root.resolve("includes/levels/gamelevels");
    }

    /** Les niveaux de développement des sources (jacklev, mikelev, tstlev…). */
    public Path devLevels() {
        return root.resolve("includes/levels");
    }

    /**
     * Les trois fichiers d'un niveau : {@code twolev.bin} (géométrie), {@code twolev.graph.bin}
     * (graphismes, portes, ascenseurs, interrupteurs) et {@code twolev.clips} (listes de découpe).
     * Un niveau du jeu vient de la disquette 2 ; un niveau de développement, de l'arbre des sources.
     */
    public LevelFiles levelFiles(String name) throws IOException {
        Path dir = disks.resolve("levels").resolve(name);
        Path bin = dir.resolve("twolev.bin");
        if (Files.isRegularFile(bin)) {
            return new LevelFiles(bin, dir.resolve("twolev.graph.bin"), dir.resolve("twolev.clips"));
        }
        for (Path src : root == null ? new Path[0] : new Path[] { gameLevels(), devLevels() }) {
            bin = src.resolve(name + ".bin");
            if (Files.isRegularFile(bin)) {
                Path graph = src.resolve(name + ".graph.bin");
                Path clips = src.resolve(name + ".clips");
                if (!Files.isRegularFile(clips)) {
                    // clev est livré en « clev.clips.clips »
                    Path alt = src.resolve(name + ".clips.clips");
                    if (Files.isRegularFile(alt)) {
                        clips = alt;
                    }
                }
                return new LevelFiles(bin, graph, clips);
            }
        }
        throw new IOException("pas de niveau « " + name + " » sur la disquette 2");
    }

    public record LevelFiles(Path bin, Path graph, Path clips) {}
}
