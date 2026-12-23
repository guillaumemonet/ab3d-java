package ab3d.data;

import fr.eloane.kit.amiga.HunkFile;
import fr.eloane.kit.amiga.pack.CrunchMania;
import fr.eloane.kit.amiga.pack.DepackException;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * L'exécutable du jeu sur la disquette 1, {@code abd.pk}, dépacké : les tables et les modèles 3D
 * que le jeu avait compilés en lui et qui ne sont sur aucune disquette en fichier séparé.
 *
 * <p>Le fichier est un exécutable à hunks. Le dernier hunk porte un décompacteur Crunch-Mania
 * en mode LZH, suivi d'un en-tête (taille dépackée, taille packée) et du contenu des cinq autres
 * hunks packé d'un bloc ; ces cinq-là sont vides dans le fichier. Le flux se dépacke avec
 * {@link CrunchMania#decode} du kit, puis se découpe en hunks d'après les tailles que donne
 * l'en-tête du fichier.
 *
 * <p>Après les hunks, le flux dépacké porte leur table de relocation, que le décompacteur applique
 * au chargement : pour chaque hunk à corriger (numérotés depuis zéro à partir du premier hunk
 * dépacké), des groupes faits d'un nombre, du hunk visé, puis d'autant d'écarts en mots depuis la
 * position précédente (un écart nul annonce un écart sur un long) ; un numéro négatif termine la
 * table. Le portage ne reloge rien : il s'en sert pour suivre un pointeur jusqu'à sa cible
 * ({@link #pointer}).
 *
 * <p>Où chaque table se trouve est une donnée, rangée à côté des classes dans
 * {@code abd-pk.properties}, pas dans le code. La taille dépackée qui y est notée identifie
 * l'édition : un autre exécutable est laissé de côté.
 *
 * <p>Trois tables diffèrent de leur version dans l'archive des sources publiées : les textures des
 * modèles 3D ({@code Texturemaps}), la table d'éclaircissement de l'eau ({@code brightenfile},
 * des couleurs sur douze bits, et non la table d'octets d'une version plus tardive) et les
 * couleurs du texte du menu ({@code optcop}). C'est la version livrée qui fait foi.
 */
public final class ShippedExe {

    /** Hunk, position et longueur d'une table. */
    public record Span(int hunk, int at, int length) {
    }

    private static final Layout LAYOUT = Layout.read();

    private final byte[][] hunks;
    /** Pour chaque hunk, la position de chaque pointeur et le hunk qu'il vise. */
    private final Map<Integer, Integer>[] relocs;

    private ShippedExe(byte[][] hunks, Map<Integer, Integer>[] relocs) {
        this.hunks = hunks;
        this.relocs = relocs;
    }

    /**
     * Le pointeur rangé à cette position : le hunk qu'il vise et la position dans ce hunk, ou null
     * si aucun pointeur n'est rangé là.
     */
    public Span pointer(int hunk, int at) {
        Integer target = relocs[hunk] == null ? null : relocs[hunk].get(at);
        return target == null ? null : new Span(target, be32(hunks[hunk], at), 0);
    }

    /** Un mot signé d'un hunk. */
    /**
     * Les relocations d'un hunk : position dans le hunk vers le hunk visé (numérotation du
     * fichier). Le long à cette position est un décalage dans le hunk visé, auquel le chargeur
     * ajoute l'adresse où ce hunk est placé.
     */
    public Map<Integer, Integer> relocations(int hunk) {
        return relocs[hunk] == null ? Map.of() : java.util.Collections.unmodifiableMap(relocs[hunk]);
    }

    public int s16(int hunk, int at) {
        return (short) (((hunks[hunk][at] & 0xff) << 8) | (hunks[hunk][at + 1] & 0xff));
    }

    /** Un long d'un hunk. */
    public int s32(int hunk, int at) {
        return be32(hunks[hunk], at);
    }

    /** Un octet non signé d'un hunk. */
    public int u8(int hunk, int at) {
        return hunks[hunk][at] & 0xff;
    }

    /** Le nombre de hunks, décompacteur compris. */
    public int hunkCount() {
        return hunks.length;
    }

    /** Les noms des tables prises dans l'exécutable, triés. */
    public static List<String> names() {
        return List.copyOf(LAYOUT.tables.keySet());
    }

    /** Les noms des modèles 3D pris dans l'exécutable, triés. */
    public static List<String> models() {
        return List.copyOf(LAYOUT.models.keySet());
    }

    /** Vrai si cette table vient de l'exécutable. */
    public static boolean provides(String name) {
        return LAYOUT.tables.containsKey(name);
    }

    /** Où se trouve une table ou un modèle, ou null. */
    public static Span where(String name) {
        Span s = LAYOUT.tables.get(name);
        return s != null ? s : LAYOUT.models.get(name);
    }

    /** Où commence une table à structure ({@code struct.} dans la disposition). */
    public static Span struct(String name) {
        Span s = LAYOUT.structs.get(name);
        if (s == null) {
            throw new IllegalArgumentException("pas de « " + name + " » dans abd-pk.properties");
        }
        return s;
    }

    /** Une chaîne de {@code length} octets, telle quelle. */
    public String text(int hunk, int at, int length) {
        return new String(hunks[hunk], at, length, java.nio.charset.StandardCharsets.ISO_8859_1);
    }

    /** Une chaîne terminée par un zéro. */
    public String cString(int hunk, int at) {
        int end = at;
        while (end < hunks[hunk].length && hunks[hunk][end] != 0) {
            end++;
        }
        return text(hunk, at, end - at);
    }

    /** Les octets d'une table. */
    public byte[] table(String name) {
        return slice(LAYOUT.tables.get(name));
    }

    /** Les octets d'un modèle 3D ({@code robot.vec}…), ou null s'il n'est pas dans l'exécutable. */
    public byte[] model(String name) {
        Span s = LAYOUT.models.get(name);
        return s == null ? null : slice(s);
    }

    /** Un morceau d'un hunk dépacké, pour vérifier la disposition. */
    public byte[] slice(int hunk, int at, int length) {
        byte[] out = new byte[length];
        System.arraycopy(hunks[hunk], at, out, 0, length);
        return out;
    }

    private byte[] slice(Span s) {
        return slice(s.hunk(), s.at(), s.length());
    }

    /** Taille d'un hunk dépacké. */
    public int hunkSize(int hunk) {
        return hunks[hunk] == null ? 0 : hunks[hunk].length;
    }

    /**
     * Dépacke l'exécutable, ou rend null s'il n'est pas celui de l'édition connue.
     */
    public static ShippedExe load(byte[] file) {
        if (!HunkFile.is(file)) {
            return null;
        }
        HunkFile exe;
        try {
            exe = HunkFile.read(file);
        } catch (RuntimeException e) {
            return null;
        }
        int n = exe.count();
        if (n < 3) {
            return null;
        }
        byte[] stub = exe.hunk(n - 1).data();
        // l'en-tête du flux suit le décompacteur : la taille dépackée, puis une taille packée qui
        // tient dans ce qui reste du hunk
        int header = -1;
        for (int at = 0; at + 8 <= stub.length && at < STUB_SEARCH; at += 2) {
            int packed = be32(stub, at + 4);
            if (be32(stub, at) == LAYOUT.unpacked && packed > 0 && at + 8 + packed <= stub.length) {
                header = at;
                break;
            }
        }
        if (header < 0) {
            return null;
        }
        int start = header + 8;
        byte[] out;
        try {
            out = CrunchMania.decode(stub, start, start + be32(stub, header + 4), LAYOUT.unpacked, true);
        } catch (DepackException e) {
            return null;
        }
        // les hunks du milieu, l'un après l'autre, chacun à sa taille d'allocation
        byte[][] hunks = new byte[n][];
        int at = 0;
        for (int h = 1; h < n - 1; h++) {
            int size = exe.hunk(h).allocSize();
            hunks[h] = new byte[size];
            int len = Math.min(size, out.length - at);
            if (len > 0) {
                System.arraycopy(out, at, hunks[h], 0, len);
            }
            at += size;
        }
        Map<Integer, Integer>[] relocs = readRelocs(out, at, n);
        return relocs == null ? null : new ShippedExe(hunks, relocs);
    }

    /** La table de relocation qui suit les hunks dans le flux dépacké, ou null si elle est abîmée. */
    @SuppressWarnings("unchecked")
    private static Map<Integer, Integer>[] readRelocs(byte[] d, int p, int n) {
        Map<Integer, Integer>[] out = new Map[n];
        try {
            while (true) {
                int hunk = (short) be16(d, p);
                p += 2;
                if (hunk < 0) {
                    return out;
                }
                int fileHunk = hunk + 1;
                if (fileHunk >= n - 1) {
                    return null;
                }
                Map<Integer, Integer> map = out[fileHunk] == null
                        ? (out[fileHunk] = new java.util.HashMap<>()) : out[fileHunk];
                while (true) {
                    int count = be16(d, p);
                    p += 2;
                    if (count == 0) {
                        break;
                    }
                    int target = be16(d, p) + 1;
                    p += 2;
                    int at = 0;
                    for (int i = 0; i < count; i++) {
                        int step = be16(d, p);
                        p += 2;
                        if (step == 0) {
                            step = be32(d, p);
                            p += 4;
                        }
                        at += step * 2;
                        map.put(at, target);
                    }
                }
            }
        } catch (ArrayIndexOutOfBoundsException e) {
            return null;
        }
    }

    /** Jusqu'où chercher l'en-tête du flux dans le hunk du décompacteur. */
    private static final int STUB_SEARCH = 0x400;

    private static int be16(byte[] b, int at) {
        return ((b[at] & 0xff) << 8) | (b[at + 1] & 0xff);
    }

    private static int be32(byte[] b, int at) {
        return ((b[at] & 0xff) << 24) | ((b[at + 1] & 0xff) << 16) | ((b[at + 2] & 0xff) << 8)
               | (b[at + 3] & 0xff);
    }

    /** {@code abd-pk.properties}. */
    private record Layout(int unpacked, Map<String, Span> tables, Map<String, Span> models,
                          Map<String, Span> structs) {

        static Layout read() {
            Properties p = new Properties();
            try (InputStream in = ShippedExe.class.getResourceAsStream("/ab3d/abd-pk.properties")) {
                if (in == null) {
                    throw new IllegalStateException("abd-pk.properties absent du jar");
                }
                p.load(in);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            Map<String, Span> tables = new TreeMap<>(), models = new TreeMap<>(),
                    structs = new TreeMap<>();
            for (String key : p.stringPropertyNames()) {
                if (key.startsWith("table.")) {
                    tables.put(key.substring(6), span(p.getProperty(key)));
                } else if (key.startsWith("model.")) {
                    models.put(key.substring(6), span(p.getProperty(key)));
                } else if (key.startsWith("struct.")) {
                    structs.put(key.substring(7), span(p.getProperty(key)));
                }
            }
            return new Layout(Integer.decode(p.getProperty("unpacked").trim()), tables, models,
                              structs);
        }

        private static Span span(String v) {
            String[] f = v.trim().split("\\s+");
            return new Span(Integer.decode(f[0]), Integer.decode(f[1]),
                            f.length > 2 ? Integer.decode(f[2]) : 0);
        }
    }
}
