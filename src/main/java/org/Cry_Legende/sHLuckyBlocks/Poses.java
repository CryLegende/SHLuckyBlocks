package org.Cry_Legende.sHLuckyBlocks;

import io.github.retrooper.packetevents.util.SpigotReflectionUtil;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Les lucky blocks posés. Chacun est noté dans les données de son tronçon (« x y z couleur », gardées par le monde avec
 * le tronçon) et, tant que le tronçon est chargé, dans une table en mémoire : la casse d'un bloc de verre n'y coûte
 * qu'une recherche. Aucune entité, aucun fichier du plugin.
 * <p>
 * Les tronçons se chargent sur les fils des mondes : la table est concurrente, et le tronçon d'un bloc n'est touché que
 * par l'événement de ce bloc (pose, casse, chargement, déchargement).
 */
final class Poses {

    /** Un lucky block posé. L'identifiant d'entité sert à la tête envoyée par paquets, le même pour tous les joueurs. */
    static final class Pose {
        final UUID monde;
        final int x;
        final int y;
        final int z;
        final String couleur;
        final int entite = SpigotReflectionUtil.generateEntityId();
        final UUID uuid = UUID.randomUUID();

        Pose(UUID monde, int x, int y, int z, String couleur) {
            this.monde = monde;
            this.x = x;
            this.y = y;
            this.z = z;
            this.couleur = couleur;
        }

        double distance2(Location l) {
            double dx = x + 0.5 - l.getX();
            double dy = y + 0.5 - l.getY();
            double dz = z + 0.5 - l.getZ();
            return dx * dx + dy * dy + dz * dz;
        }
    }

    /**
     * Poses d'un monde, et ce que lit le tour d'affichage (refait seulement après un changement) : toutes les poses, et
     * les mêmes rangées par tronçon pour ne regarder que les tronçons autour d'un joueur quand elles sont nombreuses.
     */
    private static final class Monde {
        final Map<Long, Pose> poses = new ConcurrentHashMap<>();
        volatile Pose[] liste = new Pose[0];
        volatile Map<Long, Pose[]> parTroncon = Map.of();
        volatile boolean change;
    }

    /** Ce que le tour d'affichage lit pour un monde. */
    record Vue(Pose[] liste, Map<Long, Pose[]> parTroncon) {
    }

    private static final Vue VIDE = new Vue(new Pose[0], Map.of());

    private static final PersistentDataType<List<String>, List<String>> LISTE = PersistentDataType.LIST.strings();
    /** Couleurs que peut porter le nom d'un support du format plus ancien. */
    private static final Set<String> ANCIENNES_COULEURS = Set.of("WHITE", "ORANGE", "MAGENTA", "LIGHT_BLUE", "YELLOW", "LIME",
            "PINK", "GRAY", "LIGHT_GRAY", "CYAN", "PURPLE", "BLUE", "BROWN", "GREEN", "RED", "BLACK", "TINTED", "ICED");

    private final SHLuckyBlocks plugin;
    private final NamespacedKey cle;
    private final Map<UUID, Monde> mondes = new ConcurrentHashMap<>();
    private final AtomicLong anciensConvertis = new AtomicLong();

    Poses(SHLuckyBlocks plugin) {
        this.plugin = plugin;
        this.cle = new NamespacedKey(plugin, "poses");
    }

    static long cle(int x, int y, int z) {
        return ((long) x & 0x7FFFFFF) | (((long) z & 0x7FFFFFF) << 27) | ((long) y << 54);
    }

    // ------------------------------------------------------------------ lecture

    Pose trouver(Block b) {
        Monde m = mondes.get(b.getWorld().getUID());
        return m == null ? null : m.poses.get(cle(b.getX(), b.getY(), b.getZ()));
    }

    static long troncon(int cx, int cz) {
        return ((long) cx & 0xFFFFFFFFL) | ((long) cz << 32);
    }

    /** Poses du monde, pour le tour d'affichage (fil principal). */
    Vue duMonde(UUID monde) {
        Monde m = mondes.get(monde);
        if (m == null) return VIDE;
        if (m.change) {
            m.change = false;
            Pose[] liste = m.poses.values().toArray(new Pose[0]);
            Map<Long, List<Pose>> rangees = new HashMap<>();
            for (Pose p : liste) rangees.computeIfAbsent(troncon(p.x >> 4, p.z >> 4), k -> new ArrayList<>()).add(p);
            Map<Long, Pose[]> parTroncon = new HashMap<>(rangees.size() * 2);
            rangees.forEach((k, v) -> parTroncon.put(k, v.toArray(new Pose[0])));
            m.parTroncon = parTroncon;
            m.liste = liste;
        }
        return new Vue(m.liste, m.parTroncon);
    }

    /** Vrai si ce lucky block est toujours posé (même objet dans la table). */
    boolean actuelle(Pose p) {
        Monde m = mondes.get(p.monde);
        return m != null && m.poses.get(cle(p.x, p.y, p.z)) == p;
    }

    boolean vide() {
        for (Monde m : mondes.values()) {
            if (!m.poses.isEmpty() || m.liste.length > 0) return false;
        }
        return true;
    }

    int nombre() {
        int n = 0;
        for (Monde m : mondes.values()) n += m.poses.size();
        return n;
    }

    // ------------------------------------------------------------------ pose et casse

    Pose poser(Block b, Couleur couleur) {
        Pose p = new Pose(b.getWorld().getUID(), b.getX(), b.getY(), b.getZ(), couleur.id());
        PersistentDataContainer donnees = b.getChunk().getPersistentDataContainer();
        List<String> lignes = new ArrayList<>(lire(donnees));
        String debut = b.getX() + " " + b.getY() + " " + b.getZ() + " ";
        lignes.removeIf(l -> l.startsWith(debut));
        lignes.add(debut + couleur.id());
        donnees.set(cle, LISTE, lignes);
        ajouter(p);
        return p;
    }

    /** Retire le lucky block de ce bloc (données du tronçon et table) ; null s'il n'y en avait pas. */
    Pose retirer(Block b) {
        Monde m = mondes.get(b.getWorld().getUID());
        Pose p = m == null ? null : m.poses.remove(cle(b.getX(), b.getY(), b.getZ()));
        if (p != null) m.change = true;
        PersistentDataContainer donnees = b.getChunk().getPersistentDataContainer();
        List<String> lignes = lire(donnees);
        if (!lignes.isEmpty()) {
            String debut = b.getX() + " " + b.getY() + " " + b.getZ() + " ";
            List<String> restantes = new ArrayList<>(lignes);
            if (restantes.removeIf(l -> l.startsWith(debut))) {
                if (restantes.isEmpty()) donnees.remove(cle);
                else donnees.set(cle, LISTE, restantes);
            }
        }
        return p;
    }

    private void ajouter(Pose p) {
        Monde m = mondes.computeIfAbsent(p.monde, u -> new Monde());
        m.poses.put(cle(p.x, p.y, p.z), p);
        m.change = true;
    }

    private List<String> lire(PersistentDataContainer donnees) {
        List<String> lignes = donnees.get(cle, LISTE);
        return lignes == null ? List.of() : lignes;
    }

    // ------------------------------------------------------------------ tronçons

    /**
     * Tronçon chargé : ses lucky blocks entrent dans la table. Une ligne dont le bloc est devenu de l'air (retiré par un
     * outil) est oubliée ; une ligne dont la couleur manque ou dont le bloc n'est pas le verre de sa couleur (fichier de
     * couleur changé, faute de frappe) reste notée sans compter, pour revenir quand le fichier est corrigé. Une couleur
     * dont le fichier ne se lit pas compte : son bloc reste protégé en attendant.
     */
    void charger(Chunk chunk) {
        PersistentDataContainer donnees = chunk.getPersistentDataContainer();
        List<String> lignes = lire(donnees);
        if (lignes.isEmpty()) return;
        World w = chunk.getWorld();
        Map<String, Couleur> couleurs = plugin.reglages().couleurs();
        List<String> gardees = new ArrayList<>(lignes.size());
        for (String l : lignes) {
            String[] p = l.split(" ");
            if (p.length != 4) continue;
            int x;
            int y;
            int z;
            try {
                x = Integer.parseInt(p[0]);
                y = Integer.parseInt(p[1]);
                z = Integer.parseInt(p[2]);
            } catch (NumberFormatException e) {
                continue;
            }
            if (x >> 4 != chunk.getX() || z >> 4 != chunk.getZ()) continue;
            Material type = w.getBlockAt(x, y, z).getType();
            if (type.isAir()) continue;
            gardees.add(l);
            String id = p[3].toLowerCase(Locale.ROOT);
            if (compte(couleurs.get(id), type, plugin.illisibles().contains(id))) ajouter(new Pose(w.getUID(), x, y, z, id));
        }
        if (gardees.size() != lignes.size()) {
            if (gardees.isEmpty()) donnees.remove(cle);
            else donnees.set(cle, LISTE, gardees);
        }
    }

    /** Vrai si le bloc d'une ligne est bien un lucky block : le verre de sa couleur, ou tout bloc si son fichier ne se lit pas. */
    static boolean compte(Couleur c, Material type, boolean illisible) {
        return c != null ? type == c.bloc() : illisible;
    }

    /** Tronçon déchargé : ses lucky blocks quittent la table (le tour d'affichage retire leurs têtes). */
    void decharger(Chunk chunk) {
        Monde m = mondes.get(chunk.getWorld().getUID());
        if (m == null || m.poses.isEmpty()) return;
        List<String> lignes = lire(chunk.getPersistentDataContainer());
        if (lignes.isEmpty()) return;
        for (String l : lignes) {
            String[] p = l.split(" ");
            if (p.length != 4) continue;
            try {
                if (m.poses.remove(cle(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]))) != null) m.change = true;
            } catch (NumberFormatException ignored) {
                // ligne abîmée : rien en mémoire pour elle
            }
        }
    }

    void oublierMonde(UUID monde) {
        Monde m = mondes.remove(monde);
        if (m != null) {
            m.poses.clear();
            m.change = true;
        }
    }

    /** Démarrage du plugin (aussi à chaud) : les tronçons déjà chargés sont lus. */
    void lireCharges() {
        for (World w : plugin.getServer().getWorlds()) {
            for (Chunk c : w.getLoadedChunks()) charger(c);
        }
    }

    // ------------------------------------------------------------------ format plus ancien

    /**
     * Entités chargées avec leur tronçon : un support invisible nommé « COULEUR;x;y;z » porte la tête d'un lucky block
     * posé dans un format plus ancien (le verre est le bloc au-dessus de lui). Le bloc devient un lucky block d'ici
     * (même couleur, même verre) et le support est retiré. Un support sans son verre est retiré aussi.
     */
    void convertirAnciens(List<Entity> entites) {
        for (Entity e : entites) {
            if (!(e instanceof ArmorStand support) || !support.isMarker()) continue;
            net.kyori.adventure.text.Component nomComposant = support.customName();
            if (nomComposant == null) continue;
            String nom = PlainTextComponentSerializer.plainText().serialize(nomComposant);
            if (nom.indexOf(';') < 0) continue;
            String[] p = nom.split(";");
            if (p.length != 4 || !ANCIENNES_COULEURS.contains(p[0])) continue;
            ItemStack casque = support.getEquipment().getHelmet();
            if (casque.getType() != Material.PLAYER_HEAD) continue;
            Location l = support.getLocation();
            // le nom porte la position du support, comme il l'a écrite
            if (!p[1].equals(String.valueOf((int) l.getX())) || !p[2].equals(String.valueOf((int) l.getY()))
                    || !p[3].equals(String.valueOf((int) l.getZ()))) continue;
            Couleur c = plugin.reglages().couleurs().get(p[0].toLowerCase(Locale.ROOT));
            Block b = support.getWorld().getBlockAt((int) Math.floor(l.getX() - 0.5), (int) Math.floor(l.getY() + 1.2 + 1.0E-6),
                    (int) Math.floor(l.getZ() - 0.5));
            Material type = b.getType();
            if (c != null && type == c.bloc()) {
                if (trouver(b) == null) poser(b, c);
            } else if (!type.isAir()) {
                // couleur absente ou bloc d'une autre sorte : support gardé, rien n'est perdu
                continue;
            }
            // repris, ou support resté seul (son verre a disparu)
            support.remove();
            anciensConvertis.incrementAndGet();
        }
    }

    long anciensConvertis() {
        return anciensConvertis.get();
    }

}
