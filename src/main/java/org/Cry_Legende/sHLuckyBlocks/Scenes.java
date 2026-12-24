package org.Cry_Legende.sHLuckyBlocks;

import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.util.Vector3f;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import io.github.retrooper.packetevents.util.SpigotReflectionUtil;
import org.Cry_Legende.socle.Dons;
import org.Cry_Legende.socle.Numeros;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * Mises en scène de la casse : ce qui se passe quand la tête a éclaté, jusqu'au butin posé au sol. Une par casse, tirée
 * selon les poids de la couleur (ou ceux de config.yml). Les objets qui flottent (bombe, roulette) sont des présentoirs
 * envoyés par paquets aux joueurs proches, comme la tête ; les objets du butin sont de vrais objets au sol, posés par
 * {@link Butin}. Fil principal ; le départ d'un joueur peut arriver d'un autre fil, la liste est donc gardée par un
 * verrou (this).
 * <ul>
 *   <li>eclat : le butin jaillit d'un coup ;</li>
 *   <li>fontaine : le butin monte haut, un objet après l'autre, et retombe autour ;</li>
 *   <li>pluie : le butin tombe du ciel autour du lucky block ;</li>
 *   <li>bombe : une TNT clignote, compte à rebours, explosion sans dégât, le butin est projeté loin ;</li>
 *   <li>roulette : les icônes des tirages défilent au-dessus du bloc, ralentissent et s'arrêtent sur le tirage sorti.</li>
 * </ul>
 * Une mise en scène ne change jamais ce qui est gagné : elle montre le tirage déjà fait.
 */
final class Scenes implements Listener {

    static final List<String> NOMS = List.of("eclat", "fontaine", "pluie", "bombe", "roulette");

    // Données des présentoirs (protocole 26.x), comme dans Affichage
    private static final int FLAGS = Numeros.DRAPEAUX;
    private static final byte BRILLANT = 0x40;
    private static final int INTERPOLATION_DELAY = Numeros.DELAI_FONDU;
    private static final int TRANSFORMATION_DURATION = Numeros.DUREE_FONDU;
    private static final int SCALE = Numeros.ECHELLE;
    private static final int BILLBOARD = Numeros.FACE_AU_JOUEUR;
    private static final int BRIGHTNESS = Numeros.LUMIERE;
    private static final int GLOW_COLOR = Numeros.COULEUR_CONTOUR;
    private static final int ITEM = Numeros.OBJET;
    private static final int ITEM_CONTEXT = Numeros.CONTEXTE_OBJET;
    private static final int TEXT = Numeros.TEXTE;
    private static final int BACKGROUND = Numeros.FOND;
    private static final int TEXT_FLAGS = Numeros.STYLE_TEXTE;
    private static final byte CONTEXT_GUI = 6;
    private static final byte CONTEXT_FIXED = 8;
    private static final byte FACE_AU_JOUEUR = 3;
    private static final int PLEINE_LUMIERE = (15 << 4) | (15 << 20);
    private static final Vector3d IMMOBILE = new Vector3d(0, 0, 0);
    /** Pas de la roulette, en ticks : elle ralentit jusqu'à s'arrêter. */
    private static final int[] PAS_ROULETTE = {2, 2, 2, 2, 2, 2, 3, 3, 3, 4, 4, 5, 6, 8};
    private static final int ARRET_ROULETTE = 16;

    private static final class Scene {
        final String type;
        final Poses.Pose pose;
        final Couleur couleur;
        final Player casseur;
        final Affichage.Recompense recompense;
        final List<Player> spectateurs;
        final Location centre;
        final boolean jackpot;
        final Deque<ItemStack> file = new ArrayDeque<>();
        final List<Location> points = new ArrayList<>();
        int tick;
        // présentoirs par paquets (bombe, roulette)
        int objet = -1;
        int texte = -1;
        List<Material> icones;
        int prochainPas;
        int pas;
        Material derniere;

        Scene(String type, Poses.Pose pose, Couleur couleur, Player casseur, Affichage.Recompense recompense,
              List<Player> spectateurs, Location centre, boolean jackpot) {
            this.type = type;
            this.pose = pose;
            this.couleur = couleur;
            this.casseur = casseur;
            this.recompense = recompense;
            this.spectateurs = spectateurs;
            this.centre = centre;
            this.jackpot = jackpot;
        }
    }

    private final SHLuckyBlocks plugin;
    private final List<Scene> scenes = new ArrayList<>();
    private final Map<String, Long> jouees = new java.util.concurrent.ConcurrentHashMap<>();
    private BukkitTask minuteur;

    Scenes(SHLuckyBlocks plugin) {
        this.plugin = plugin;
    }

    void demarrer() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    /** Plugin arrêté : présentoirs retirés, objets pas encore posés rendus au joueur (ou posés s'il est parti). */
    synchronized void arreter() {
        HandlerList.unregisterAll(this);
        if (minuteur != null) minuteur.cancel();
        minuteur = null;
        for (Scene s : scenes) finir(s);
        scenes.clear();
    }

    long jouees(String type) {
        Long n = jouees.get(type);
        return n == null ? 0 : n;
    }

    // ------------------------------------------------------------------ choix

    /** Poids de chaque mise en scène pour cette couleur : ceux de config.yml, remplacés par ceux de la couleur. */
    Map<String, Integer> poids(Couleur c) {
        Map<String, Integer> p = new LinkedHashMap<>(plugin.reglages().scenes().poids());
        if (c.scenes() != null) p.putAll(c.scenes());
        if (icones(c).size() < plugin.reglages().scenes().rouletteMinIcones()) p.put("roulette", 0);
        return p;
    }

    private String choisir(Couleur c) {
        Map<String, Integer> p = poids(c);
        long total = 0;
        for (int v : p.values()) total += Math.max(0, v);
        if (total <= 0) return "eclat";
        long r = ThreadLocalRandom.current().nextLong(total);
        for (Map.Entry<String, Integer> e : p.entrySet()) {
            r -= Math.max(0, e.getValue());
            if (r < 0) return e.getKey();
        }
        return "eclat";
    }

    /** Icônes différentes des tirages qui peuvent sortir (ceux qui ont un poids). */
    private List<Material> icones(Couleur c) {
        Set<Material> s = new LinkedHashSet<>();
        for (Tirage t : c.tirages()) {
            if (t.poids() > 0) s.add(icone(t));
        }
        return List.copyOf(s);
    }

    private Material icone(Tirage t) {
        return t != null && t.icone() != null ? t.icone() : plugin.reglages().menus().iconeTirage();
    }

    // ------------------------------------------------------------------ lancement

    /**
     * La tête vient d'éclater : la mise en scène commence, et c'est elle qui remet la récompense (au plus tard au départ
     * du joueur, par Affichage).
     */
    synchronized void lancer(Poses.Pose pose, Couleur couleur, Player casseur, Affichage.Recompense recompense, List<Player> spectateurs) {
        World monde = plugin.getServer().getWorld(pose.monde);
        if (monde == null || !plugin.reglages().butin().auSol()) {
            plugin.affichage().remettre(recompense);
            return;
        }
        Tirage tirage = recompense.tirage;
        double seuil = plugin.reglages().scenes().jackpotSeuil();
        boolean jackpot = tirage != null && couleur.total() > 0 && seuil > 0
                && 100.0 * tirage.poids() / couleur.total() <= seuil;
        String type = choisir(couleur);
        jouees.merge(type, 1L, Long::sum);
        Location centre = new Location(monde, pose.x + 0.5, pose.y + 0.5, pose.z + 0.5);
        Scene s = new Scene(type, pose, couleur, casseur, recompense, spectateurs, centre, jackpot);
        if (!etapeSure(s)) {
            scenes.add(s);
            if (minuteur == null) minuteur = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tour, 1L, 1L);
        }
    }

    private synchronized void tour() {
        for (Iterator<Scene> it = scenes.iterator(); it.hasNext(); ) {
            Scene s = it.next();
            s.tick++;
            if (etapeSure(s)) it.remove();
        }
        if (scenes.isEmpty() && minuteur != null) {
            minuteur.cancel();
            minuteur = null;
        }
    }

    /** Une étape ; en cas d'erreur la scène s'arrête et rien n'est perdu. Rend vrai quand elle est finie. */
    private boolean etapeSure(Scene s) {
        try {
            return etape(s);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Mise en scène " + s.type + " interrompue", e);
            finir(s);
            return true;
        }
    }

    private boolean etape(Scene s) {
        return switch (s.type) {
            case "fontaine" -> fontaine(s);
            case "pluie" -> pluie(s);
            case "bombe" -> bombe(s);
            case "roulette" -> roulette(s);
            default -> eclat(s);
        };
    }

    /** Fin forcée (erreur, arrêt du plugin) : présentoirs retirés, récompense remise, objets en attente rendus. */
    private void finir(Scene s) {
        retirer(s);
        plugin.affichage().remettre(s.recompense);
        if (s.file.isEmpty()) return;
        if (s.casseur.isOnline()) {
            Dons.donner(s.casseur, s.file);
        } else if (s.centre.getWorld() != null) {
            for (ItemStack o : s.file) s.centre.getWorld().dropItem(s.centre, o);
        }
        s.file.clear();
    }

    /** Le joueur part : les objets pas encore sortis vont dans son inventaire, tant qu'il est là. */
    @EventHandler(priority = EventPriority.MONITOR)
    public synchronized void onQuit(PlayerQuitEvent event) {
        Player j = event.getPlayer();
        for (Scene s : scenes) {
            if (s.casseur.getUniqueId().equals(j.getUniqueId()) && !s.file.isEmpty()) {
                Dons.donner(j, s.file);
                s.file.clear();
            }
        }
    }

    // ------------------------------------------------------------------ butin

    /**
     * Les commandes du tirage sont lancées et leurs objets repris. Joueur parti, dans un autre monde ou trop loin : la
     * récompense part comme avant, dans son inventaire, et rien n'est posé.
     */
    private List<ItemStack> recolter(Scene s) {
        Player j = s.casseur;
        double loin = plugin.reglages().butin().distance();
        if (!j.isOnline() || j.getWorld() != s.centre.getWorld() || j.getLocation().distanceSquared(s.centre) > loin * loin) {
            plugin.affichage().remettre(s.recompense);
            return List.of();
        }
        if (!plugin.affichage().prendre(s.recompense)) return List.of();
        return plugin.butin().capturer(j, s.recompense.action);
    }

    /** Les piles de 3 objets ou plus en morceaux (au plus {@code max}) : plus d'objets qui volent. */
    private static List<ItemStack> morceaux(List<ItemStack> objets, int max) {
        List<ItemStack> r = new ArrayList<>();
        for (ItemStack o : objets) {
            int n = o.getAmount();
            int parts = n >= 3 ? Math.min(max, n) : 1;
            int base = n / parts;
            int reste = n % parts;
            for (int i = 0; i < parts; i++) {
                ItemStack m = o.clone();
                m.setAmount(base + (i < reste ? 1 : 0));
                r.add(m);
            }
        }
        return r;
    }

    private static Vector gerbe(double hMin, double hMax, double vMin, double vMax) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double angle = r.nextDouble(Math.PI * 2);
        double h = r.nextDouble(hMin, hMax);
        return new Vector(Math.cos(angle) * h, r.nextDouble(vMin, vMax), Math.sin(angle) * h);
    }

    private void poser(Scene s, Location ou, ItemStack o, Vector v, int delai) {
        plugin.butin().poser(ou, o, s.casseur, v, delai, s.jackpot, s.pose.y);
    }

    /** Le gros lot : feu d'artifice et fanfare pour ceux qui regardent. */
    private void fanfare(Scene s, Location ou) {
        if (!s.jackpot) return;
        for (Player j : s.spectateurs) {
            if (!j.isOnline() || j.getWorld() != ou.getWorld()) continue;
            j.spawnParticle(Particle.FIREWORK, ou, 40, 0.4, 0.6, 0.4, 0.08);
            j.spawnParticle(Particle.TOTEM_OF_UNDYING, ou, 30, 0.4, 0.6, 0.4, 0.3);
            j.playSound(ou, Sound.UI_TOAST_CHALLENGE_COMPLETE, SoundCategory.PLAYERS, 0.6f, 1.0f);
        }
    }

    private void effet(Scene s, Location ou, Particle p, int n, double ecart, double vitesse) {
        for (Player j : s.spectateurs) {
            if (j.isOnline() && j.getWorld() == ou.getWorld()) j.spawnParticle(p, ou, n, ecart, ecart, ecart, vitesse);
        }
    }

    private void son(Scene s, Location ou, Sound son, float volume, float hauteur) {
        for (Player j : s.spectateurs) {
            if (j.isOnline() && j.getWorld() == ou.getWorld()) j.playSound(ou, son, SoundCategory.BLOCKS, volume, hauteur);
        }
    }

    // ------------------------------------------------------------------ éclat

    private boolean eclat(Scene s) {
        List<ItemStack> butin = recolter(s);
        for (ItemStack o : butin) poser(s, s.centre, o, gerbe(0.08, 0.16, 0.3, 0.42), 10);
        if (!butin.isEmpty()) effet(s, s.centre, Particle.POOF, 8, 0.2, 0.03);
        fanfare(s, s.centre);
        return true;
    }

    // ------------------------------------------------------------------ fontaine

    private boolean fontaine(Scene s) {
        if (s.tick == 0) {
            s.file.addAll(morceaux(recolter(s), 3));
            if (s.file.isEmpty()) return eclatVide(s);
            son(s, s.centre, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 0.6f, 1.2f);
            fanfare(s, s.centre);
        }
        if (s.tick % 3 != 0) return false;
        ItemStack o = s.file.poll();
        if (o == null) return true;
        Location bas = s.centre.clone().add(0, 0.3, 0);
        poser(s, bas, o, gerbe(0.05, 0.12, 0.55, 0.72), 16);
        effet(s, bas, Particle.FIREWORK, 6, 0.1, 0.05);
        son(s, bas, Sound.ENTITY_CHICKEN_EGG, 0.5f, Math.min(2.0f, 0.8f + 0.12f * (s.tick / 3)));
        return s.file.isEmpty();
    }

    private boolean eclatVide(Scene s) {
        effet(s, s.centre, Particle.SMOKE, 10, 0.2, 0.02);
        return true;
    }

    // ------------------------------------------------------------------ pluie

    private boolean pluie(Scene s) {
        if (s.tick == 0) {
            s.file.addAll(morceaux(recolter(s), 3));
            if (s.file.isEmpty()) return eclatVide(s);
            for (int i = 0; i < s.file.size(); i++) s.points.add(pointDePluie(s));
            son(s, s.centre, Sound.BLOCK_BEACON_ACTIVATE, 0.5f, 1.8f);
            effet(s, s.centre.clone().add(0, 1, 0), Particle.END_ROD, 12, 0.3, 0.08);
        }
        if (s.tick % 3 != 0) return false;
        ItemStack o = s.file.poll();
        if (o == null) return true;
        Location haut = s.points.isEmpty() ? s.centre : s.points.removeFirst();
        boolean auCentre = haut.equals(s.centre);
        poser(s, haut, o, auCentre ? gerbe(0.08, 0.14, 0.3, 0.4) : new Vector(0, -0.15, 0), auCentre ? 10 : 0);
        effet(s, haut, Particle.CLOUD, 6, 0.15, 0.01);
        if (s.tick == 0) fanfare(s, s.centre);
        son(s, haut, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.0f + ThreadLocalRandom.current().nextFloat() * 0.6f);
        return s.file.isEmpty();
    }

    /**
     * Endroit d'où tombe un objet : autour du lucky block, au-dessus d'un sol (6 blocs plus bas au plus) et sous le
     * plafond. Faute de mieux, le centre du bloc (l'objet jaillit alors comme un éclat).
     */
    private Location pointDePluie(Scene s) {
        World w = s.centre.getWorld();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int hauteur = plugin.reglages().scenes().pluieHauteur();
        for (int essai = 0; essai < 6; essai++) {
            double x = s.centre.getX() + r.nextDouble(-1.6, 1.6);
            double z = s.centre.getZ() + r.nextDouble(-1.6, 1.6);
            int bx = (int) Math.floor(x);
            int bz = (int) Math.floor(z);
            boolean sol = false;
            for (int dy = 0; dy >= -6 && !sol; dy--) sol = w.getBlockAt(bx, s.pose.y + dy, bz).isSolid() && dy < 0;
            if (!sol) continue;
            int h = hauteur;
            for (int dy = 1; dy <= hauteur; dy++) {
                if (w.getBlockAt(bx, s.pose.y + dy, bz).isSolid()) {
                    h = dy - 1;
                    break;
                }
            }
            if (h < 3) continue;
            return new Location(w, x, s.pose.y + h, z);
        }
        return s.centre;
    }

    // ------------------------------------------------------------------ bombe

    private boolean bombe(Scene s) {
        int duree = Math.max(20, plugin.reglages().scenes().bombeDuree());
        int reste = duree - s.tick;
        if (s.tick == 0) {
            s.objet = SpigotReflectionUtil.generateEntityId();
            s.texte = SpigotReflectionUtil.generateEntityId();
            com.github.retrooper.packetevents.protocol.item.ItemStack tnt =
                    SpigotConversionUtil.fromBukkitItemStack(new ItemStack(Material.TNT));
            for (Player j : s.spectateurs) {
                if (!j.isOnline()) continue;
                List<PacketWrapper<?>> p = new ArrayList<>(4);
                p.add(apparition(s.objet, s.centre.getX(), s.pose.y + 0.5, s.centre.getZ()));
                p.add(new WrapperPlayServerEntityMetadata(s.objet, List.of(
                        new EntityData<>(FLAGS, EntityDataTypes.BYTE, BRILLANT),
                        new EntityData<>(GLOW_COLOR, EntityDataTypes.INT, 0xFF3020),
                        new EntityData<>(ITEM, EntityDataTypes.ITEMSTACK, tnt),
                        new EntityData<>(ITEM_CONTEXT, EntityDataTypes.BYTE, CONTEXT_FIXED),
                        new EntityData<>(SCALE, EntityDataTypes.VECTOR3F, taille(1.7f)),
                        new EntityData<>(BRIGHTNESS, EntityDataTypes.INT, PLEINE_LUMIERE))));
                p.add(new WrapperPlayServerSpawnEntity(s.texte, Optional.of(UUID.randomUUID()), EntityTypes.TEXT_DISPLAY,
                        new Vector3d(s.centre.getX(), s.pose.y + 1.6, s.centre.getZ()), 0f, 0f, 0f, 0, Optional.of(IMMOBILE)));
                p.add(new WrapperPlayServerEntityMetadata(s.texte, List.of(
                        new EntityData<>(BILLBOARD, EntityDataTypes.BYTE, FACE_AU_JOUEUR),
                        new EntityData<>(BACKGROUND, EntityDataTypes.INT, 0),
                        new EntityData<>(TEXT_FLAGS, EntityDataTypes.BYTE, (byte) 0x01),
                        new EntityData<>(SCALE, EntityDataTypes.VECTOR3F, taille(2.4f)),
                        new EntityData<>(BRIGHTNESS, EntityDataTypes.INT, PLEINE_LUMIERE),
                        new EntityData<>(TEXT, EntityDataTypes.ADV_COMPONENT, compte(reste)))));
                Affichage.envoyer(j, p);
            }
            son(s, s.centre, Sound.ENTITY_TNT_PRIMED, 1.0f, 1.0f);
            if (s.casseur.isOnline()) plugin.barre(s.casseur, "scenes.bombe");
            return false;
        }
        if (reste > 0) {
            // battement de plus en plus rapide
            int rythme = reste > 40 ? 10 : reste > 20 ? 6 : 3;
            boolean change = s.tick % rythme == 0;
            boolean seconde = reste % 20 == 0;
            if (change || seconde) {
                float t = (s.tick / rythme) % 2 == 0 ? 1.7f : 2.05f;
                for (Player j : s.spectateurs) {
                    if (!j.isOnline()) continue;
                    List<PacketWrapper<?>> p = new ArrayList<>(2);
                    if (change) {
                        p.add(new WrapperPlayServerEntityMetadata(s.objet, List.of(
                                new EntityData<>(INTERPOLATION_DELAY, EntityDataTypes.INT, 0),
                                new EntityData<>(TRANSFORMATION_DURATION, EntityDataTypes.INT, rythme),
                                new EntityData<>(SCALE, EntityDataTypes.VECTOR3F, taille(t)))));
                    }
                    if (seconde) {
                        p.add(new WrapperPlayServerEntityMetadata(s.texte, List.of(
                                new EntityData<>(TEXT, EntityDataTypes.ADV_COMPONENT, compte(reste)))));
                    }
                    Affichage.envoyer(j, p);
                }
                if (change) son(s, s.centre, Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, reste > 20 ? 1.2f : 1.8f);
            }
            if (s.tick % 4 == 0) effet(s, s.centre.clone().add(0, 0.6, 0), Particle.SMOKE, 2, 0.05, 0.01);
            return false;
        }
        retirer(s);
        effet(s, s.centre, Particle.EXPLOSION_EMITTER, 1, 0, 0);
        effet(s, s.centre, Particle.EXPLOSION, 6, 0.8, 0.1);
        son(s, s.centre, Sound.ENTITY_GENERIC_EXPLODE, 0.9f, 1.0f);
        for (Player j : s.spectateurs) {
            // la vue tremble comme sous un coup, sans aucun dégât
            if (j.isOnline() && j.getWorld() == s.centre.getWorld() && j.getLocation().distanceSquared(s.centre) <= 36) {
                j.sendHurtAnimation(0f);
            }
        }
        for (ItemStack o : recolter(s)) poser(s, s.centre, o, gerbe(0.16, 0.26, 0.38, 0.5), 12);
        fanfare(s, s.centre);
        return true;
    }

    private net.kyori.adventure.text.Component compte(int ticksRestants) {
        int secondes = Math.max(1, (ticksRestants + 19) / 20);
        return plugin.texte("scenes.bombe-compte", "{secondes}", String.valueOf(secondes));
    }

    // ------------------------------------------------------------------ roulette

    private boolean roulette(Scene s) {
        double y = s.pose.y + 1.75;
        if (s.tick == 0) {
            s.icones = icones(s.couleur);
            s.objet = SpigotReflectionUtil.generateEntityId();
            s.derniere = s.icones.get(ThreadLocalRandom.current().nextInt(s.icones.size()));
            for (Player j : s.spectateurs) {
                if (!j.isOnline()) continue;
                Affichage.envoyer(j, List.of(
                        apparition(s.objet, s.centre.getX(), y, s.centre.getZ()),
                        new WrapperPlayServerEntityMetadata(s.objet, List.of(
                                new EntityData<>(ITEM, EntityDataTypes.ITEMSTACK, paquet(s.derniere)),
                                new EntityData<>(ITEM_CONTEXT, EntityDataTypes.BYTE, CONTEXT_GUI),
                                new EntityData<>(BILLBOARD, EntityDataTypes.BYTE, FACE_AU_JOUEUR),
                                new EntityData<>(SCALE, EntityDataTypes.VECTOR3F, taille(1.1f)),
                                new EntityData<>(BRIGHTNESS, EntityDataTypes.INT, PLEINE_LUMIERE)))));
            }
            s.prochainPas = PAS_ROULETTE[0];
            return false;
        }
        if (s.pas < PAS_ROULETTE.length) {
            if (s.tick < s.prochainPas) return false;
            s.pas++;
            boolean dernier = s.pas == PAS_ROULETTE.length;
            Material m;
            if (dernier) {
                m = icone(s.recompense.tirage);
            } else {
                m = s.derniere;
                for (int essai = 0; essai < 4 && m == s.derniere; essai++) {
                    m = s.icones.get(ThreadLocalRandom.current().nextInt(s.icones.size()));
                }
            }
            s.derniere = m;
            List<EntityData<?>> donnees = new ArrayList<>(5);
            donnees.add(new EntityData<>(ITEM, EntityDataTypes.ITEMSTACK, paquet(m)));
            if (dernier) {
                donnees.add(new EntityData<>(FLAGS, EntityDataTypes.BYTE, BRILLANT));
                donnees.add(new EntityData<>(INTERPOLATION_DELAY, EntityDataTypes.INT, 0));
                donnees.add(new EntityData<>(TRANSFORMATION_DURATION, EntityDataTypes.INT, 6));
                donnees.add(new EntityData<>(SCALE, EntityDataTypes.VECTOR3F, taille(1.5f)));
            }
            for (Player j : s.spectateurs) {
                if (j.isOnline()) Affichage.envoyer(j, List.of(new WrapperPlayServerEntityMetadata(s.objet, donnees)));
            }
            Location ou = new Location(s.centre.getWorld(), s.centre.getX(), y, s.centre.getZ());
            if (dernier) son(s, ou, Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 1.0f);
            else son(s, ou, Sound.BLOCK_NOTE_BLOCK_HAT, 0.6f, 0.9f + 0.06f * s.pas);
            if (!dernier) s.prochainPas = s.tick + PAS_ROULETTE[s.pas];
            else s.prochainPas = s.tick + ARRET_ROULETTE;
            return false;
        }
        if (s.tick < s.prochainPas) return false;
        retirer(s);
        Location ou = new Location(s.centre.getWorld(), s.centre.getX(), y - 0.3, s.centre.getZ());
        effet(s, ou, Particle.POOF, 8, 0.15, 0.03);
        for (ItemStack o : recolter(s)) poser(s, ou, o, gerbe(0.06, 0.14, 0.22, 0.32), 10);
        fanfare(s, ou);
        return true;
    }

    // ------------------------------------------------------------------ paquets

    private static WrapperPlayServerSpawnEntity apparition(int id, double x, double y, double z) {
        return new WrapperPlayServerSpawnEntity(id, Optional.of(UUID.randomUUID()), EntityTypes.ITEM_DISPLAY,
                new Vector3d(x, y, z), 0f, 0f, 0f, 0, Optional.of(IMMOBILE));
    }

    private static com.github.retrooper.packetevents.protocol.item.ItemStack paquet(Material m) {
        return SpigotConversionUtil.fromBukkitItemStack(new ItemStack(m));
    }

    private static Vector3f taille(float t) {
        return new Vector3f(t, t, t);
    }

    /** Retire les présentoirs de la scène chez ceux qui les voient. */
    private void retirer(Scene s) {
        int n = (s.objet >= 0 ? 1 : 0) + (s.texte >= 0 ? 1 : 0);
        if (n == 0) return;
        int[] ids = new int[n];
        int i = 0;
        if (s.objet >= 0) ids[i++] = s.objet;
        if (s.texte >= 0) ids[i] = s.texte;
        s.objet = -1;
        s.texte = -1;
        for (Player j : s.spectateurs) {
            if (j.isOnline()) Affichage.envoyer(j, List.of(new WrapperPlayServerDestroyEntities(ids)));
        }
    }
}
