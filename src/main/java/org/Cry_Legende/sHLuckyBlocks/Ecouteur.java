package org.Cry_Legende.sHLuckyBlocks;

import io.papermc.paper.event.entity.EntityEquipmentChangedEvent;
import org.Cry_Legende.socle.Dons;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Pose, casse et protection des lucky blocks. Sur Opale ces événements arrivent sur les fils des mondes : chaque
 * gestionnaire sort tout de suite pour ce qui n'est pas un lucky block (type de l'objet ou du bloc, sans copie), et ne
 * touche qu'au bloc de son événement.
 */
final class Ecouteur implements Listener {

    private final SHLuckyBlocks plugin;

    Ecouteur(SHLuckyBlocks plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ pose

    /** Après les protections : la tête posée devient le verre de sa couleur, noté dans le tronçon. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPose(BlockPlaceEvent event) {
        ItemStack objet = event.getItemInHand();
        if (objet.getType() != Material.PLAYER_HEAD || !plugin.estLuckyBlock(objet)) {
            // une ligne restée à cet endroit (lucky block retiré par un outil) : le bloc posé ici n'en est pas un
            Block b = event.getBlockPlaced();
            if (plugin.poses().trouver(b) != null) plugin.poses().retirer(b);
            return;
        }
        Player joueur = event.getPlayer();
        Couleur c = plugin.couleurDe(objet);
        if (c == null) {
            event.setCancelled(true);
            refuser(joueur, "couleur-retiree");
            return;
        }
        Block b = event.getBlockPlaced();
        if (!c.autoriseDans(b.getWorld().getName(), plugin.reglages().mondes()) && !joueur.hasPermission(SHLuckyBlocks.BYPASS)) {
            event.setCancelled(true);
            refuser(joueur, "monde-interdit");
            return;
        }
        b.setType(c.bloc(), false);
        Poses.Pose p = plugin.poses().poser(b, c);
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!plugin.poses().actuelle(p)) return;
            if (b.getType() == c.bloc()) plugin.affichage().nouvelle(p);
            // pose refusée après coup par un autre plugin : le bloc n'est pas là et le joueur a gardé son lucky block
            else plugin.poses().retirer(b);
        });
    }

    // ------------------------------------------------------------------ casse

    /**
     * Avant les autres plugins : hors des mondes permis, la casse est refusée ; sinon le verre ne laisse rien tomber.
     * La casse elle-même suit le chemin du jeu (effets vus par tous, outil usé), le tirage part une fois qu'elle a eu
     * lieu.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCasse(BlockBreakEvent event) {
        Block b = event.getBlock();
        if (!peutEtre(b)) return;
        Poses.Pose p = plugin.poses().trouver(b);
        if (p == null) return;
        Couleur c = plugin.reglages().couleurs().get(p.couleur);
        Player joueur = event.getPlayer();
        if (c == null && plugin.illisibles().contains(p.couleur)) {
            event.setCancelled(true);
            refuser(joueur, "couleur-illisible");
            return;
        }
        if (c != null && !c.autoriseDans(b.getWorld().getName(), plugin.reglages().mondes()) && !joueur.hasPermission(SHLuckyBlocks.BYPASS)) {
            event.setCancelled(true);
            refuser(joueur, "monde-interdit");
            return;
        }
        event.setDropItems(false);
        event.setExpToDrop(0);
    }

    /** La casse a lieu : le lucky block quitte le tronçon, le tirage est fait. Une couleur retirée : un simple verre. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCasseFaite(BlockBreakEvent event) {
        Block b = event.getBlock();
        if (!plugin.reglages().blocs().contains(b.getType())) return;
        if (plugin.poses().trouver(b) == null) return;
        long debut = System.nanoTime();
        Poses.Pose p = plugin.poses().retirer(b);
        if (p == null) return;
        Couleur c = plugin.reglages().couleurs().get(p.couleur);
        if (c != null) plugin.casse(event.getPlayer(), p, c, debut);
    }

    /** Un piston ne déplace pas un lucky block (le verre partirait sans sa tête). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPiston(BlockPistonExtendEvent event) {
        if (contient(event.getBlocks())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPiston(BlockPistonRetractEvent event) {
        if (contient(event.getBlocks())) event.setCancelled(true);
    }

    /** Une explosion ne casse pas un lucky block. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplosion(EntityExplodeEvent event) {
        retirerLuckyBlocks(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplosion(BlockExplodeEvent event) {
        retirerLuckyBlocks(event.blockList());
    }

    /** Tri rapide : le bloc d'une couleur, ou n'importe lequel tant que le fichier d'une couleur ne se lit pas. */
    private boolean peutEtre(Block b) {
        return plugin.reglages().blocs().contains(b.getType()) || !plugin.illisibles().isEmpty();
    }

    private boolean contient(List<Block> blocs) {
        for (Block b : blocs) {
            if (peutEtre(b) && plugin.poses().trouver(b) != null) return true;
        }
        return false;
    }

    private void retirerLuckyBlocks(List<Block> blocs) {
        blocs.removeIf(b -> peutEtre(b) && plugin.poses().trouver(b) != null);
    }

    /** Une entité (wither, bloc qui tombe…) ne change pas un lucky block. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntiteBloc(EntityChangeBlockEvent event) {
        Block b = event.getBlock();
        if (peutEtre(b) && plugin.poses().trouver(b) != null) event.setCancelled(true);
    }

    /** Un distributeur ne pose ni ne fait porter un lucky block. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDistributeur(BlockDispenseEvent event) {
        if (plugin.estLuckyBlock(event.getItem())) event.setCancelled(true);
    }

    // ------------------------------------------------------------------ chapeau

    /** Un lucky block arrivé dans la case du casque (commande, ancien objet porté) revient dans l'inventaire. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onEquipement(EntityEquipmentChangedEvent event) {
        if (!(event.getEntity() instanceof Player joueur)) return;
        EntityEquipmentChangedEvent.EquipmentChange change = event.getEquipmentChanges().get(EquipmentSlot.HEAD);
        if (change == null || !plugin.estLuckyBlock(change.newItem())) return;
        joueur.getScheduler().run(plugin, t -> enleverChapeau(joueur), null);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player joueur = event.getPlayer();
        if (plugin.estLuckyBlock(joueur.getInventory().getHelmet())) {
            joueur.getScheduler().run(plugin, t -> enleverChapeau(joueur), null);
        }
    }

    private void enleverChapeau(Player joueur) {
        ItemStack casque = joueur.getInventory().getHelmet();
        if (!plugin.estLuckyBlock(casque)) return;
        joueur.getInventory().setHelmet(null);
        Couleur c = plugin.couleurDe(casque);
        Dons.donner(joueur, c != null ? c.objet(casque.getAmount()) : casque);
        refuser(joueur, "chapeau-interdit");
    }

    // ------------------------------------------------------------------ tronçons

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChargement(ChunkLoadEvent event) {
        plugin.poses().charger(event.getChunk());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDechargement(ChunkUnloadEvent event) {
        plugin.poses().decharger(event.getChunk());
    }

    /** Lucky blocks posés dans un format plus ancien (support invisible portant la tête) : repris à leur chargement. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntites(EntitiesLoadEvent event) {
        plugin.poses().convertirAnciens(event.getEntities());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onMonde(WorldUnloadEvent event) {
        plugin.poses().oublierMonde(event.getWorld().getUID());
    }

    // ------------------------------------------------------------------ arrêt du serveur

    /**
     * Les plugins s'arrêtent l'un après l'autre, et la commande d'un plugin déjà arrêté ne donne plus rien : le butin en
     * attente part avant le premier arrêt, quand ils sont encore tous là.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onArret(PluginDisableEvent event) {
        if (plugin.getServer().isStopping()) plugin.toutRemettre();
    }

    private void refuser(Player joueur, String cle) {
        plugin.message(joueur, cle);
        plugin.jouer(joueur, plugin.reglages().sonRefus());
    }
}
