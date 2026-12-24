package org.Cry_Legende.sHLuckyBlocks;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Le butin d'un tirage, posé au sol au lieu d'arriver dans l'inventaire.
 * <p>
 * Les commandes d'un tirage donnent leurs objets comme d'habitude (give, bons, clés…) ; {@link #capturer} les reprend
 * aussitôt, dans le même tick : ce qui est apparu dans l'inventaire du joueur pendant les commandes (case vide remplie,
 * pile pareille grossie) et ce qui est tombé à ses pieds faute de place. Une case qui a changé autrement n'est pas
 * touchée : un objet à lui ne quitte jamais son inventaire. Les objets repris sont ensuite posés par {@link #poser} :
 * à lui seul un moment, increvables (lave, explosion, cactus), jamais ramassés par un monstre, sans limite de durée au
 * sol, rattrapés s'ils tombent sous le lucky block et rendus au joueur s'il ne les ramasse pas.
 */
final class Butin implements Listener {

    /** Délai de ramassage des objets factices du /give (animation de ramassage) : jamais ramassables. */
    private static final int JAMAIS = 32767;

    /** Une récompense en train de donner ses objets, sur ce fil. */
    private static final class Prise {
        final Player joueur;
        final List<Item> tombes = new ArrayList<>();

        Prise(Player joueur) {
            this.joueur = joueur;
        }
    }

    private static final ThreadLocal<Prise> EN_COURS = new ThreadLocal<>();

    private final SHLuckyBlocks plugin;

    Butin(SHLuckyBlocks plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ reprise

    /**
     * Lance l'action (les commandes du tirage) et rend les objets qu'elle a donnés au joueur, retirés de son inventaire
     * et du sol. À appeler sur le fil du joueur, qui doit être en ligne.
     */
    List<ItemStack> capturer(Player joueur, Runnable action) {
        PlayerInventory inv = joueur.getInventory();
        int[] cases = cases();
        ItemStack[] avant = new ItemStack[cases.length];
        for (int i = 0; i < cases.length; i++) {
            ItemStack s = inv.getItem(cases[i]);
            avant[i] = s == null || s.isEmpty() ? null : s.clone();
        }
        Prise prise = new Prise(joueur);
        Prise precedente = EN_COURS.get();
        EN_COURS.set(prise);
        try {
            action.run();
        } finally {
            if (precedente == null) EN_COURS.remove();
            else EN_COURS.set(precedente);
        }
        List<ItemStack> butin = new ArrayList<>();
        for (int i = 0; i < cases.length; i++) {
            ItemStack apres = inv.getItem(cases[i]);
            if (apres == null || apres.isEmpty()) continue;
            ItemStack a = avant[i];
            if (a == null) {
                butin.add(apres.clone());
                inv.setItem(cases[i], null);
            } else if (apres.getAmount() > a.getAmount() && apres.isSimilar(a)) {
                ItemStack ajout = apres.clone();
                ajout.setAmount(apres.getAmount() - a.getAmount());
                butin.add(ajout);
                inv.setItem(cases[i], a);
            }
        }
        for (Item item : prise.tombes) {
            // l'objet factice d'un /give réussi (animation de ramassage) n'est pas un objet donné
            if (!item.isValid() || item.getPickupDelay() >= JAMAIS) continue;
            ItemStack s = item.getItemStack();
            if (s.isEmpty()) continue;
            butin.add(s.clone());
            item.remove();
        }
        return butin;
    }

    /** Cases de l'inventaire où une commande range un objet : les 36 cases et la seconde main. */
    private static int[] cases() {
        int[] c = new int[37];
        for (int i = 0; i < 36; i++) c[i] = i;
        c[36] = 40;
        return c;
    }

    /** Pendant une reprise : un objet qui apparaît aux pieds du joueur (inventaire plein) fait partie du butin. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onApparition(ItemSpawnEvent event) {
        Prise p = EN_COURS.get();
        if (p == null) return;
        Location l = event.getLocation();
        Location j = p.joueur.getLocation();
        if (l.getWorld() == j.getWorld() && l.distanceSquared(j) <= 9) p.tombes.add(event.getEntity());
    }

    // ------------------------------------------------------------------ pose

    /**
     * Pose un objet du butin au sol, lancé à cette vitesse. Fil principal.
     *
     * @param delai ticks avant qu'il puisse être ramassé (le temps de le voir voler)
     * @param brille contour lumineux (gros lot)
     */
    Item poser(Location ou, ItemStack objet, Player proprio, Vector vitesse, int delai, boolean brille, int hautLuckyBlock) {
        World monde = ou.getWorld();
        if (monde == null || objet == null || objet.isEmpty()) return null;
        Reglages.ReglesButin r = plugin.reglages().butin();
        UUID id = proprio.getUniqueId();
        Item item = monde.dropItem(ou, objet, i -> {
            i.setVelocity(vitesse);
            i.setPickupDelay(Math.max(0, delai));
            if (r.reserve() > 0) i.setOwner(id);
            i.setInvulnerable(true);
            i.setCanMobPickup(false);
            i.setUnlimitedLifetime(true);
            if (brille) i.setGlowing(true);
        });
        suivre(item, id, ou.clone(), hautLuckyBlock - Math.max(1, r.rattrapage()), r);
        return item;
    }

    /** Toutes les demi-secondes, sur le fil de l'objet : rattrapage, fin de la réserve, retour au joueur. */
    private void suivre(Item item, UUID id, Location depart, int plancher, Reglages.ReglesButin r) {
        int reserve = r.reserve() * 20;
        int retour = r.retour() * 20;
        int[] age = {0};
        item.getScheduler().runAtFixedRate(plugin, tache -> {
            if (!item.isValid()) {
                tache.cancel();
                return;
            }
            age[0] += 10;
            // relu à chaque fois : reconnecté, c'est un autre objet Player, l'ancien garde la position de son départ
            Player proprio = plugin.getServer().getPlayer(id);
            boolean present = proprio != null && proprio.getWorld() == item.getWorld()
                    && proprio.getLocation().distanceSquared(depart) <= 48 * 48;
            if (item.getLocation().getY() < plancher) {
                // tombé de l'île : rendu au joueur s'il est là, sinon reposé à l'endroit du lucky block
                Location cible = present ? proprio.getLocation().add(0, 0.5, 0) : depart;
                item.setVelocity(new Vector());
                item.teleportAsync(cible);
                if (present) {
                    item.setPickupDelay(0);
                    proprio.spawnParticle(Particle.REVERSE_PORTAL, cible, 12, 0.2, 0.3, 0.2, 0.02);
                    proprio.playSound(cible, Sound.ENTITY_ENDERMAN_TELEPORT, SoundCategory.PLAYERS, 0.4f, 1.6f);
                    plugin.barre(proprio, "butin.rattrape");
                }
                return;
            }
            if (reserve > 0 && age[0] >= reserve && item.getOwner() != null) item.setOwner(null);
            if (retour > 0 && age[0] >= retour) {
                if (present) {
                    item.setPickupDelay(0);
                    item.teleportAsync(proprio.getLocation());
                }
                tache.cancel();
            }
        }, null, 10L, 10L);
    }
}
