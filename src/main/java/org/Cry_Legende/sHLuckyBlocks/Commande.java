package org.Cry_Legende.sHLuckyBlocks;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * /shluckyblocks give|list|editor|reload, aussi sous /luckyblock : « luckyblock give &lt;joueur&gt; &lt;couleur&gt;
 * &lt;quantité&gt; » est la forme qu'utilisent les box, les quêtes, les tournois et les menus.
 */
final class Commande implements TabExecutor {

    private static final List<String> SOUS_COMMANDES = List.of("give", "list", "editor", "reload");
    /** Plus grande quantité d'un don : un inventaire plein. */
    private static final int QUANTITE_MAX = 2304;

    private final SHLuckyBlocks plugin;

    Commande(SHLuckyBlocks plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command commande, String label, String[] args) {
        String sous = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        // « gui » : ancien nom de l'éditeur, gardé pour l'habitude
        if (sous.equals("gui")) sous = "editor";
        if (!SOUS_COMMANDES.contains(sous) || !s.hasPermission("shluckyblocks.admin." + sous)) {
            usage(s, label);
            return true;
        }
        switch (sous) {
            case "give" -> donner(s, label, args);
            case "list" -> lister(s, args);
            case "editor" -> {
                if (!(s instanceof Player joueur)) {
                    plugin.message(s, "joueur-seulement");
                } else if (args.length >= 2 && plugin.reglages().couleurs().containsKey(args[1].toLowerCase(Locale.ROOT))) {
                    plugin.editeur().ouvrirCouleur(joueur, args[1].toLowerCase(Locale.ROOT), 0);
                } else {
                    plugin.editeur().ouvrirCouleurs(joueur);
                }
            }
            case "reload" -> recharger(s);
            default -> usage(s, label);
        }
        return true;
    }

    private void usage(CommandSender s, String label) {
        List<String> permises = SOUS_COMMANDES.stream().filter(c -> s.hasPermission("shluckyblocks.admin." + c)).toList();
        if (permises.isEmpty()) {
            plugin.message(s, "commande-inconnue");
            return;
        }
        plugin.message(s, "usage", "{commande}", label, "{sous-commandes}", String.join("|", permises));
    }

    /** give &lt;joueur&gt; &lt;couleur&gt; [quantité] */
    private void donner(CommandSender s, String label, String[] args) {
        if (args.length < 3) {
            plugin.message(s, "usage-give", "{commande}", label);
            return;
        }
        Player cible = plugin.getServer().getPlayerExact(args[1]);
        if (cible == null) {
            plugin.message(s, "joueur-absent", "{joueur}", args[1]);
            return;
        }
        Couleur couleur = plugin.reglages().couleurs().get(args[2].toLowerCase(Locale.ROOT));
        if (couleur == null) {
            plugin.message(s, "couleur-inconnue", "{couleur}", args[2]);
            return;
        }
        int quantite = 1;
        if (args.length >= 4) {
            try {
                quantite = Integer.parseInt(args[3]);
            } catch (NumberFormatException e) {
                quantite = 0;
            }
            if (quantite < 1 || quantite > QUANTITE_MAX) {
                plugin.message(s, "quantite-invalide", "{quantite}", args[3]);
                return;
            }
        }
        int n = quantite;
        // Le don se fait sur le fil du joueur (inventaire, reste posé sur lui)
        cible.getScheduler().run(plugin, t -> plugin.donner(cible, couleur, n), null);
        plugin.message(s, "donne", "{quantite}", String.valueOf(n), "{nom}", couleur.titre(), "{couleur}", couleur.id(),
                "{joueur}", cible.getName());
    }

    private void lister(CommandSender s, String[] args) {
        Reglages r = plugin.reglages();
        if (args.length >= 2) {
            Couleur c = r.couleurs().get(args[1].toLowerCase(Locale.ROOT));
            if (c == null) {
                plugin.message(s, "couleur-inconnue", "{couleur}", args[1]);
                return;
            }
            plugin.message(s, "liste.couleur-titre", "{nom}", c.titre(), "{couleur}", c.id(),
                    "{nombre}", String.valueOf(c.tirages().size()), "{total}", String.valueOf(c.total()));
            StringBuilder scenes = new StringBuilder();
            for (java.util.Map.Entry<String, Integer> e : plugin.scenes().poids(c).entrySet()) {
                if (!scenes.isEmpty()) scenes.append(", ");
                scenes.append(e.getKey()).append(' ').append(e.getValue()).append(" (").append(plugin.scenes().jouees(e.getKey())).append(')');
            }
            plugin.message(s, "liste.couleur-scenes", "{scenes}", scenes.toString());
            for (Tirage t : c.tirages()) {
                plugin.message(s, "liste.couleur-ligne", "{pourcentage}", c.pourcentage(t.poids()), "{poids}", String.valueOf(t.poids()),
                        "{nom}", t.nom(), "{tirage}", t.id(), "{sorties}", String.valueOf(plugin.sorties(c, t)));
            }
            return;
        }
        plugin.message(s, "liste.titre", "{nombre}", String.valueOf(r.couleurs().size()));
        for (Couleur c : r.couleurs().values()) {
            plugin.message(s, "liste.ligne", "{couleur}", c.id(), "{nom}", c.titre(), "{nombre}", String.valueOf(c.tirages().size()),
                    "{total}", String.valueOf(c.total()), "{sorties}", String.valueOf(plugin.sorties(c)));
        }
        long[] stats = plugin.statistiques();
        plugin.message(s, "liste.statistiques", "{casses}", String.valueOf(stats[0]), "{micro}", String.valueOf(stats[1]),
                "{poses}", String.valueOf(plugin.poses().nombre()), "{tour}", String.valueOf(plugin.affichage().statistiquesTours()[1]));
    }

    private void recharger(CommandSender s) {
        List<String> problemes = plugin.recharger();
        for (String p : problemes) {
            plugin.getLogger().warning(p);
            plugin.message(s, "recharge.probleme", "{probleme}", p);
        }
        plugin.message(s, "recharge.fait", "{nombre}", String.valueOf(plugin.reglages().couleurs().size()));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command commande, String label, String[] args) {
        if (args.length == 1) {
            return filtrer(SOUS_COMMANDES.stream().filter(c -> s.hasPermission("shluckyblocks.admin." + c)).toList(), args[0]);
        }
        String sous = args[0].toLowerCase(Locale.ROOT);
        if (!SOUS_COMMANDES.contains(sous) || !s.hasPermission("shluckyblocks.admin." + sous)) return List.of();
        List<String> couleurs = plugin.reglages().couleurs().keySet().stream().toList();
        return switch (sous) {
            case "give" -> switch (args.length) {
                case 2 -> filtrer(plugin.getServer().getOnlinePlayers().stream().map(Player::getName).toList(), args[1]);
                case 3 -> filtrer(couleurs, args[2]);
                case 4 -> filtrer(List.of("1", "16", "64"), args[3]);
                default -> List.of();
            };
            case "list", "editor" -> args.length == 2 ? filtrer(couleurs, args[1]) : List.of();
            default -> List.of();
        };
    }

    private static List<String> filtrer(List<String> choix, String debut) {
        String d = debut.toLowerCase(Locale.ROOT);
        return Stream.of(choix.toArray(String[]::new)).filter(c -> c.toLowerCase(Locale.ROOT).startsWith(d)).toList();
    }
}
