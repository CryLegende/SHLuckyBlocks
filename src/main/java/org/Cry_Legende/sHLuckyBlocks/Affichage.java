package org.Cry_Legende.sHLuckyBlocks;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.netty.channel.ChannelHelper;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.util.Quaternion4f;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.util.Vector3f;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import org.Cry_Legende.socle.Numeros;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Les têtes des lucky blocks posés et l'animation de la casse, envoyées par paquets aux joueurs proches : des
 * présentoirs d'objet (item display) qui n'existent que chez eux. Le serveur ne tient aucune entité : rien n'est suivi,
 * sauvegardé ni laissé derrière un arrêt.
 * <p>
 * Chaque lucky block posé garde le même identifiant d'entité pour tous les joueurs ; un renvoi remplace donc toujours
 * ce que le client avait. Les têtes montrées à chaque joueur ne changent que sur le fil principal (tour périodique,
 * animations) ; les événements des autres fils y sont renvoyés. Un identifiant envoyé n'est jamais oublié sans le paquet
 * qui le retire du client.
 */
final class Affichage implements Listener {

    // Données des présentoirs (protocole 26.x, traduit par ViaBackwards pour les clients plus anciens)
    private static final int INTERPOLATION_DELAY = Numeros.DELAI_FONDU;
    private static final int TRANSFORMATION_DURATION = Numeros.DUREE_FONDU;
    private static final int POS_ROT_DURATION = Numeros.DUREE_DEPLACEMENT;
    private static final int SCALE = Numeros.ECHELLE;
    private static final int LEFT_ROTATION = Numeros.ROTATION_GAUCHE;
    private static final int BRIGHTNESS = Numeros.LUMIERE;
    private static final int ITEM = Numeros.OBJET;
    private static final int ITEM_CONTEXT = Numeros.CONTEXTE_OBJET;
    private static final byte CONTEXT_FIXED = 8;
    /** Lumière du bloc et du ciel au maximum : la tête reste éclairée dans le noir. */
    private static final int PLEINE_LUMIERE = (15 << 4) | (15 << 20);
    private static final Vector3d IMMOBILE = new Vector3d(0, 0, 0);
    /** Plus longue interpolation de position acceptée par le client, en ticks. */
    private static final int MAX_DEPLACEMENT = 59;
    /** Au-delà de ce nombre de lucky blocks dans un monde, le tour ne regarde que les tronçons proches de chaque joueur. */
    private static final int PAR_LISTE = 96;
    /** Pas de rotation entre deux étapes : sous 180°, le client tourne dans le bon sens. */
    private static final double PAS_ROTATION = 120.0;

    /** Une récompense en attente de la fin de l'animation : lancée une seule fois, au plus tard au départ du joueur. */
    static final class Recompense {
        final UUID joueur;
        /** Tirage sorti (mise en scène : gros lot, icône de la roulette). */
        final Tirage tirage;
        final Runnable action;
        final AtomicBoolean faite = new AtomicBoolean();

        Recompense(UUID joueur, Tirage tirage, Runnable action) {
            this.joueur = joueur;
            this.tirage = tirage;
            this.action = action;
        }

        void lancer() {
            if (faite.compareAndSet(false, true)) action.run();
        }
    }

    private static final class Animation {
        final Poses.Pose pose;
        final Couleur couleur;
        final Player casseur;
        final List<Player> spectateurs;
        final Recompense recompense;
        /** La mise en scène a commencé : c'est elle qui remet la récompense. */
        boolean scene;
        int tick;

        Animation(Poses.Pose pose, Couleur couleur, Player casseur, List<Player> spectateurs, Recompense recompense) {
            this.pose = pose;
            this.couleur = couleur;
            this.casseur = casseur;
            this.spectateurs = spectateurs;
            this.recompense = recompense;
        }
    }

    private final SHLuckyBlocks plugin;
    private final Poses poses;
    /** Têtes montrées à chaque joueur. Fil principal seulement. */
    private final Map<UUID, Set<Poses.Pose>> vues = new HashMap<>();
    /** Têtes en cours d'animation : le tour ne les retire pas. Fil principal seulement. */
    private final Set<Poses.Pose> animees = new HashSet<>();
    private final List<Animation> animations = new ArrayList<>();
    private final Map<UUID, List<Recompense>> enAttente = new ConcurrentHashMap<>();
    private volatile Map<String, com.github.retrooper.packetevents.protocol.item.ItemStack> tetes = Map.of();
    private BukkitTask tour;
    private BukkitTask animateur;
    private volatile long tours;
    private volatile long nanosTours;

    Affichage(SHLuckyBlocks plugin, Poses poses) {
        this.plugin = plugin;
        this.poses = poses;
    }

    void demarrer() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        recharger();
    }

    /** Têtes des couleurs relues et tour relancé à son intervalle (après un rechargement). */
    void recharger() {
        Map<String, com.github.retrooper.packetevents.protocol.item.ItemStack> nouvelles = new HashMap<>();
        for (Couleur c : plugin.reglages().couleurs().values()) {
            nouvelles.put(c.id(), SpigotConversionUtil.fromBukkitItemStack(c.modele()));
        }
        tetes = Map.copyOf(nouvelles);
        if (tour != null) tour.cancel();
        long intervalle = Math.max(1, plugin.reglages().intervalle());
        tour = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tour, intervalle, intervalle);
        // les têtes déjà montrées prennent l'apparence de leur couleur rechargée
        for (Map.Entry<UUID, Set<Poses.Pose>> e : vues.entrySet()) {
            Player j = plugin.getServer().getPlayer(e.getKey());
            if (j == null || e.getValue().isEmpty()) continue;
            List<PacketWrapper<?>> paquets = new ArrayList<>();
            for (Poses.Pose p : e.getValue()) {
                if (!animees.contains(p)) paquets.add(apparence(p));
            }
            envoyer(j, paquets);
        }
    }

    /** Plugin arrêté : récompenses en attente remises, têtes retirées des clients. */
    void arreter() {
        HandlerList.unregisterAll(this);
        if (tour != null) tour.cancel();
        if (animateur != null) animateur.cancel();
        tour = null;
        animateur = null;
        for (List<Recompense> liste : enAttente.values()) liste.forEach(Recompense::lancer);
        enAttente.clear();
        for (Map.Entry<UUID, Set<Poses.Pose>> e : vues.entrySet()) {
            Player j = plugin.getServer().getPlayer(e.getKey());
            if (j != null && !e.getValue().isEmpty()) envoyer(j, List.of(retrait(e.getValue())));
        }
        vues.clear();
        animees.clear();
        animations.clear();
    }

    // ------------------------------------------------------------------ têtes posées

    /** Tour périodique : chaque joueur reçoit les têtes proches qu'il n'a pas, perd celles trop loin ou retirées. */
    private void tour() {
        if (vues.isEmpty() && poses.vide()) return;
        long debut = System.nanoTime();
        try {
            tourJoueurs();
        } finally {
            tours++;
            nanosTours += System.nanoTime() - debut;
        }
    }

    /** Tours faits depuis le démarrage et durée moyenne d'un tour, en µs (fil principal). */
    long[] statistiquesTours() {
        long n = tours;
        return new long[] {n, n == 0 ? 0 : nanosTours / n / 1000};
    }

    private void tourJoueurs() {
        double distance = plugin.reglages().distance();
        double d2 = distance * distance;
        for (Player j : plugin.getServer().getOnlinePlayers()) {
            UUID monde = j.getWorld().getUID();
            Location l = j.getLocation();
            Set<Poses.Pose> vu = vues.get(j.getUniqueId());
            List<PacketWrapper<?>> paquets = null;
            Poses.Vue vue = poses.duMonde(monde);
            if (vue.liste().length <= PAR_LISTE) {
                for (Poses.Pose p : vue.liste()) {
                    if (p.distance2(l) > d2) continue;
                    if (vu == null) {
                        vu = new HashSet<>();
                        vues.put(j.getUniqueId(), vu);
                    }
                    if (vu.add(p)) {
                        if (paquets == null) paquets = new ArrayList<>();
                        apparition(p, paquets);
                    }
                }
            } else {
                // beaucoup de lucky blocks dans ce monde : seulement les tronçons à portée du joueur
                int rayon = (int) Math.ceil(distance / 16.0);
                int cx = l.getBlockX() >> 4;
                int cz = l.getBlockZ() >> 4;
                for (int x = cx - rayon; x <= cx + rayon; x++) {
                    for (int z = cz - rayon; z <= cz + rayon; z++) {
                        Poses.Pose[] ici = vue.parTroncon().get(Poses.troncon(x, z));
                        if (ici == null) continue;
                        for (Poses.Pose p : ici) {
                            if (p.distance2(l) > d2) continue;
                            if (vu == null) {
                                vu = new HashSet<>();
                                vues.put(j.getUniqueId(), vu);
                            }
                            if (vu.add(p)) {
                                if (paquets == null) paquets = new ArrayList<>();
                                apparition(p, paquets);
                            }
                        }
                    }
                }
            }
            if (vu == null) continue;
            int[] retires = null;
            int n = 0;
            for (Iterator<Poses.Pose> it = vu.iterator(); it.hasNext(); ) {
                Poses.Pose p = it.next();
                if (animees.contains(p)) continue;
                if (p.monde.equals(monde) && poses.actuelle(p) && p.distance2(l) <= d2) continue;
                it.remove();
                if (retires == null) retires = new int[vu.size() + 1];
                retires[n++] = p.entite;
            }
            if (retires != null) {
                if (paquets == null) paquets = new ArrayList<>();
                paquets.add(new WrapperPlayServerDestroyEntities(java.util.Arrays.copyOf(retires, n)));
            }
            if (vu.isEmpty()) vues.remove(j.getUniqueId());
            if (paquets != null) envoyer(j, paquets);
        }
    }

    /** Un lucky block vient d'être posé : les joueurs proches le voient tout de suite. Fil principal. */
    void nouvelle(Poses.Pose p) {
        double distance = plugin.reglages().distance();
        double d2 = distance * distance;
        for (Player j : plugin.getServer().getOnlinePlayers()) {
            if (!j.getWorld().getUID().equals(p.monde) || p.distance2(j.getLocation()) > d2) continue;
            if (!vues.computeIfAbsent(j.getUniqueId(), u -> new HashSet<>()).add(p)) continue;
            List<PacketWrapper<?>> paquets = new ArrayList<>(2);
            apparition(p, paquets);
            envoyer(j, paquets);
        }
    }

    private void apparition(Poses.Pose p, List<PacketWrapper<?>> paquets) {
        Reglages r = plugin.reglages();
        paquets.add(new WrapperPlayServerSpawnEntity(p.entite, Optional.of(p.uuid), EntityTypes.ITEM_DISPLAY,
                new Vector3d(p.x + 0.5, p.y + r.hauteur(), p.z + 0.5), 0f, 0f, 0f, 0, Optional.of(IMMOBILE)));
        paquets.add(apparence(p));
    }

    private WrapperPlayServerEntityMetadata apparence(Poses.Pose p) {
        Reglages r = plugin.reglages();
        Couleur c = r.couleurs().get(p.couleur);
        List<EntityData<?>> donnees = new ArrayList<>(5);
        com.github.retrooper.packetevents.protocol.item.ItemStack tete = tetes.get(p.couleur);
        if (tete != null) donnees.add(new EntityData<>(ITEM, EntityDataTypes.ITEMSTACK, tete));
        donnees.add(new EntityData<>(ITEM_CONTEXT, EntityDataTypes.BYTE, CONTEXT_FIXED));
        float t = (float) r.taille();
        donnees.add(new EntityData<>(SCALE, EntityDataTypes.VECTOR3F, new Vector3f(t, t, t)));
        donnees.add(new EntityData<>(BRIGHTNESS, EntityDataTypes.INT, c != null && c.lumiere() ? PLEINE_LUMIERE : -1));
        return new WrapperPlayServerEntityMetadata(p.entite, donnees);
    }

    private static WrapperPlayServerDestroyEntities retrait(Set<Poses.Pose> liste) {
        int[] ids = new int[liste.size()];
        int i = 0;
        for (Poses.Pose p : liste) ids[i++] = p.entite;
        return new WrapperPlayServerDestroyEntities(ids);
    }

    // ------------------------------------------------------------------ casse

    /**
     * La casse d'un lucky block (déjà retiré de la table). La tête monte, tourne, grossit puis éclate chez les joueurs
     * proches ; la récompense part au tick prévu, ou tout de suite si le joueur s'en va. Fil principal.
     */
    void casse(Poses.Pose p, Couleur c, Player casseur, Recompense recompense) {
        Reglages r = plugin.reglages();
        double d2 = r.distance() * r.distance();
        List<Player> spectateurs = new CopyOnWriteArrayList<>();
        for (Player j : plugin.getServer().getOnlinePlayers()) {
            if (j == casseur || (j.getWorld().getUID().equals(p.monde) && p.distance2(j.getLocation()) <= d2)) {
                spectateurs.add(j);
            }
        }
        for (Player j : spectateurs) {
            Set<Poses.Pose> vu = vues.computeIfAbsent(j.getUniqueId(), u -> new HashSet<>());
            if (vu.add(p)) {
                List<PacketWrapper<?>> paquets = new ArrayList<>(2);
                apparition(p, paquets);
                envoyer(j, paquets);
            }
        }
        Animation a = new Animation(p, c, casseur, spectateurs, recompense);
        if (recompense != null && !casseur.isOnline()) remettre(recompense);
        else if (recompense != null && r.animRecompense() <= 0) scene(a);
        animees.add(p);
        animations.add(a);
        if (animateur == null) animateur = plugin.getServer().getScheduler().runTaskTimer(plugin, this::animer, 1L, 1L);
    }

    /** Récompense d'une casse, en attente de son tick ; lancée au départ du joueur s'il part avant. N'importe quel fil. */
    void attendre(Recompense recompense) {
        enAttente.computeIfAbsent(recompense.joueur, u -> new CopyOnWriteArrayList<>()).add(recompense);
    }

    /** La récompense quitte l'attente et part telle quelle (objets dans l'inventaire). N'importe quel fil. */
    void remettre(Recompense recompense) {
        if (recompense == null) return;
        sortir(recompense);
        recompense.lancer();
    }

    /**
     * La récompense quitte l'attente ; rend vrai si elle n'est pas encore partie : l'appelant la lance lui-même (une
     * seule fois en tout).
     */
    boolean prendre(Recompense recompense) {
        sortir(recompense);
        return recompense.faite.compareAndSet(false, true);
    }

    private void sortir(Recompense recompense) {
        List<Recompense> liste = enAttente.get(recompense.joueur);
        if (liste != null) {
            liste.remove(recompense);
            if (liste.isEmpty()) enAttente.remove(recompense.joueur, liste);
        }
    }

    /** La tête a éclaté : la mise en scène prend la récompense. */
    private void scene(Animation a) {
        if (a.scene || a.recompense == null) return;
        a.scene = true;
        plugin.scenes().lancer(a.pose, a.couleur, a.casseur, a.recompense, a.spectateurs);
    }

    /** Une étape de chaque animation en cours, à chaque tick. */
    private void animer() {
        Reglages r = plugin.reglages();
        for (Iterator<Animation> it = animations.iterator(); it.hasNext(); ) {
            Animation a = it.next();
            a.tick++;
            if (etape(a, r)) {
                it.remove();
                animees.remove(a.pose);
                for (Player j : a.spectateurs) {
                    Set<Poses.Pose> vu = vues.get(j.getUniqueId());
                    if (vu != null && vu.remove(a.pose) && j.isOnline()) {
                        envoyer(j, List.of(new WrapperPlayServerDestroyEntities(a.pose.entite)));
                    }
                    if (vu != null && vu.isEmpty()) vues.remove(j.getUniqueId());
                }
                scene(a);
            }
        }
        if (animations.isEmpty() && animateur != null) {
            animateur.cancel();
            animateur = null;
        }
    }

    /**
     * Joue le tick courant de l'animation. Tick 1 : départ de la montée ; puis une étape de rotation tous les {@code pas}
     * ticks ; à la fin de la montée, l'éclat ; rend vrai quand la tête peut être retirée.
     */
    private boolean etape(Animation a, Reglages r) {
        int duree = a.couleur.animation() ? Math.max(1, Math.min(r.animDuree(), MAX_DEPLACEMENT)) : 0;
        int eclat = Math.max(1, r.animEclat());
        int t = a.tick;
        if (a.recompense != null && t >= r.animRecompense()) scene(a);
        boolean depart = false;
        Quaternion4f rotation = null;
        float taille = 0;
        int dureeEtape = 0;
        if (duree > 0 && t <= duree) {
            int etapes = Math.max(1, (int) Math.ceil(Math.abs(r.animTours()) * 360.0 / PAS_ROTATION));
            etapes = Math.min(etapes, duree);
            int pas = Math.max(1, duree / etapes);
            depart = t == 1;
            int k = (t - 1) / pas + 1;
            if ((t - 1) % pas == 0 && k <= etapes) {
                rotation = rotationY(Math.toRadians(r.animTours() * 360.0 * k / etapes));
                taille = (float) (r.taille() + (r.animTailleFin() - r.taille()) * k / etapes);
                dureeEtape = Math.max(1, k == etapes ? duree - (t - 1) : pas);
            }
        }
        boolean finale = t == duree + 1;
        if (finale) {
            Location haut = new Location(plugin.getServer().getWorld(a.pose.monde), a.pose.x + 0.5,
                    a.pose.y + r.hauteur() + (duree > 0 ? r.animMontee() : 0), a.pose.z + 0.5);
            for (Player j : a.spectateurs) {
                if (!j.isOnline() || haut.getWorld() == null || j.getWorld() != haut.getWorld()) continue;
                if (a.couleur.particule() != null && r.animParticules() > 0) {
                    j.spawnParticle(a.couleur.particule(), haut, r.animParticules(), 0.2, 0.2, 0.2, 0.03);
                }
                Couleur.Son son = a.couleur.son();
                if (son != null) j.playSound(haut, son.son(), SoundCategory.BLOCKS, son.volume(), son.hauteur());
            }
        }
        if (depart || rotation != null || finale) {
            // un lot par joueur : un paquet est encodé par le fil réseau de chaque connexion, jamais partagé
            for (Player j : a.spectateurs) {
                if (!j.isOnline()) continue;
                List<PacketWrapper<?>> paquets = new ArrayList<>(3);
                if (depart) {
                    // montée en douceur par le client : une seule téléportation, interpolée sur toute la durée
                    paquets.add(new WrapperPlayServerEntityMetadata(a.pose.entite, List.of(
                            new EntityData<>(POS_ROT_DURATION, EntityDataTypes.INT, duree))));
                    paquets.add(new WrapperPlayServerEntityTeleport(a.pose.entite,
                            new Vector3d(a.pose.x + 0.5, a.pose.y + r.hauteur() + r.animMontee(), a.pose.z + 0.5), 0f, 0f, false));
                }
                if (rotation != null) {
                    paquets.add(new WrapperPlayServerEntityMetadata(a.pose.entite, List.of(
                            new EntityData<>(INTERPOLATION_DELAY, EntityDataTypes.INT, 0),
                            new EntityData<>(TRANSFORMATION_DURATION, EntityDataTypes.INT, dureeEtape),
                            new EntityData<>(LEFT_ROTATION, EntityDataTypes.QUATERNION, rotation),
                            new EntityData<>(SCALE, EntityDataTypes.VECTOR3F, new Vector3f(taille, taille, taille)))));
                }
                if (finale) {
                    paquets.add(new WrapperPlayServerEntityMetadata(a.pose.entite, List.of(
                            new EntityData<>(INTERPOLATION_DELAY, EntityDataTypes.INT, 0),
                            new EntityData<>(TRANSFORMATION_DURATION, EntityDataTypes.INT, eclat),
                            new EntityData<>(SCALE, EntityDataTypes.VECTOR3F, new Vector3f(0.001f, 0.001f, 0.001f)))));
                }
                envoyer(j, paquets);
            }
        }
        return t >= duree + 1 + eclat;
    }

    private static Quaternion4f rotationY(double angle) {
        double moitie = angle / 2;
        return new Quaternion4f(0f, (float) Math.sin(moitie), 0f, (float) Math.cos(moitie));
    }

    // ------------------------------------------------------------------ joueurs

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        // le tirage d'une casse dont l'animation n'est pas finie part maintenant, tant que le joueur est encore là
        List<Recompense> liste = enAttente.remove(id);
        if (liste != null) liste.forEach(Recompense::lancer);
        Player joueur = event.getPlayer();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            vues.remove(id);
            for (Animation a : animations) a.spectateurs.remove(joueur);
        });
    }

    /** Le client a quitté l'ancien monde avec ses entités ; les retirer quand même ne coûte rien et ne laisse rien. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent event) {
        oublier(event.getPlayer());
    }

    /** Réapparition : les têtes sont renvoyées au tour suivant, celles que le client garderait sont retirées d'abord. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        oublier(event.getPlayer());
    }

    private void oublier(Player j) {
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            Set<Poses.Pose> vu = vues.remove(j.getUniqueId());
            for (Animation a : animations) a.spectateurs.remove(j);
            if (vu != null && !vu.isEmpty() && j.isOnline()) envoyer(j, List.of(retrait(vu)));
        });
    }

    // ------------------------------------------------------------------ envoi

    /**
     * Envoie la liste à un joueur, d'un bloc, sur le fil réseau de sa connexion (qui encode et écrit) : le fil principal
     * ne fait que remettre le lot. Les paquets ne doivent plus changer après l'appel.
     */
    static void envoyer(Player joueur, List<PacketWrapper<?>> paquets) {
        if (paquets.isEmpty()) return;
        try {
            User user = PacketEvents.getAPI().getPlayerManager().getUser(joueur);
            Object canal = user == null ? null : user.getChannel();
            if (canal == null) return;
            ChannelHelper.runInEventLoop(canal, () -> {
                try {
                    for (PacketWrapper<?> p : paquets) user.writePacketSilently(p);
                    user.flushPackets();
                } catch (RuntimeException ignored) {
                    // joueur en cours de déconnexion
                }
            });
        } catch (RuntimeException ignored) {
            // joueur en cours de déconnexion, fil réseau arrêté
        }
    }
}
