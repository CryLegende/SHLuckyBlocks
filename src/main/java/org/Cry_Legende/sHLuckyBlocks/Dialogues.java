package org.Cry_Legende.sHLuckyBlocks;

import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.Cry_Legende.socle.DialogBlindness;
import org.Cry_Legende.socle.ViaSupport;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Saisies de l'éditeur par dialogue natif : des champs de texte (un seul ou plusieurs, multiligne pour les commandes)
 * ou une simple confirmation, avec Valider et Annuler. Échap vaut Annuler.
 * <p>
 * Un client peut envoyer n'importe quel clic personnalisé quand il veut : chaque dialogue affiché reçoit un jeton
 * aléatoire, glissé dans la clé des boutons ({@code shluckyblocks:<saisie>/<jeton>/<action>}), et un seul dialogue est
 * attendu par joueur. Un clic ne compte que si la saisie, le jeton et le joueur correspondent, une seule fois et avant
 * l'expiration ; l'action revérifie ensuite la permission et que le tirage existe encore.
 */
final class Dialogues implements Listener {

    static final String NAMESPACE = "shluckyblocks";
    private static final String VALIDER = "valider";
    private static final String ANNULER = "annuler";
    private static final int LARGEUR = 300;
    private static final SecureRandom HASARD = new SecureRandom();

    /** Ce que fait le plugin quand le joueur répond, sur le fil principal. valeurs : null pour Annuler ou Échap. */
    interface Reaction {
        void accepter(Player joueur, Map<String, String> valeurs);
    }

    /** Un champ de texte ; lignes &gt; 1 : champ multiligne de cette hauteur en lignes. */
    record Champ(String cle, String libelle, String initial, int max, int lignes) {
    }

    /** Contenu d'un dialogue (MiniMessage) : titre sur la première ligne du corps, puis le texte, puis les champs. */
    record Ecran(List<String> titre, List<String> texte, List<Champ> champs, String oui, String non) {
    }

    private record Attente(String saisie, String jeton, long fin, List<String> cles, Reaction reaction) {
    }

    private final SHLuckyBlocks plugin;
    private final DialogBlindness aveuglement;
    private final Map<UUID, Attente> attentes = new ConcurrentHashMap<>();

    Dialogues(SHLuckyBlocks plugin, DialogBlindness aveuglement) {
        this.plugin = plugin;
        this.aveuglement = aveuglement;
    }

    /** Client assez récent pour les dialogues (sans ViaVersion, tous les clients ont la version du serveur). */
    boolean possible(Player joueur) {
        try {
            if (!plugin.getServer().getPluginManager().isPluginEnabled("ViaVersion")) return true;
            return ViaSupport.protocol(joueur) >= plugin.reglages().versionMin();
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** Affiche le dialogue au tick suivant (le temps que le menu ouvert se ferme). */
    void afficher(Player joueur, String saisie, Ecran ecran, Reaction reaction) {
        byte[] octets = new byte[16];
        HASARD.nextBytes(octets);
        String jeton = HexFormat.of().formatHex(octets);
        List<String> cles = ecran.champs().stream().map(Champ::cle).toList();
        Attente attente = new Attente(saisie, jeton, System.nanoTime() + plugin.reglages().expirationSecondes() * 1_000_000_000L,
                cles, reaction);
        Dialog dialogue;
        try {
            dialogue = construire(saisie, jeton, ecran);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Dialogue « " + saisie + " » impossible pour " + joueur.getName(), e);
            return;
        }
        attentes.put(joueur.getUniqueId(), attente);
        UUID id = joueur.getUniqueId();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (attentes.get(id) != attente || !joueur.isOnline()) return;
            try {
                aveuglement.show(joueur, dialogue);
            } catch (RuntimeException e) {
                attentes.remove(id, attente);
                plugin.getLogger().log(Level.WARNING, "Affichage du dialogue « " + saisie + " » impossible pour " + joueur.getName(), e);
            }
        });
    }

    private Dialog construire(String saisie, String jeton, Ecran ecran) {
        List<DialogBody> corps = new ArrayList<>();
        List<Component> titre = ecran.titre().stream().map(plugin::texte).toList();
        corps.add(DialogBody.plainMessage(Component.join(net.kyori.adventure.text.JoinConfiguration.newlines(), titre), LARGEUR));
        for (String ligne : ecran.texte()) corps.add(DialogBody.plainMessage(plugin.texte(ligne), LARGEUR));
        List<DialogInput> champs = new ArrayList<>();
        for (Champ c : ecran.champs()) {
            int max = Math.max(1, c.max());
            TextDialogInput.Builder champ = DialogInput.text(c.cle(), plugin.texte(c.libelle())).width(LARGEUR).maxLength(max);
            if (c.lignes() > 1) champ.multiline(TextDialogInput.MultilineOptions.create(null, Math.min(512, 9 * c.lignes() + 8)));
            String initial = c.initial();
            // le client refuse (et déconnecte) un texte initial plus long que la limite
            if (initial != null && !initial.isEmpty()) champ.initial(initial.length() > max ? initial.substring(0, max) : initial);
            champs.add(champ.build());
        }
        // titre vide : l'icône d'avertissement reste seule sur sa ligne, le titre est la première ligne du corps
        DialogBase base = DialogBlindness.stayOpen(DialogBase.builder(Component.empty()))
                .canCloseWithEscape(true)
                .body(corps)
                .inputs(champs)
                .build();
        ActionButton oui = ActionButton.builder(plugin.texte(ecran.oui()))
                .action(DialogAction.customClick(cle(saisie, jeton, VALIDER), null)).build();
        ActionButton non = ActionButton.builder(plugin.texte(ecran.non()))
                .action(DialogAction.customClick(cle(saisie, jeton, ANNULER), null)).build();
        return Dialog.create(f -> f.empty().base(base).type(DialogType.confirmation(oui, non)));
    }

    private static Key cle(String saisie, String jeton, String action) {
        return Key.key(NAMESPACE, saisie + "/" + jeton + "/" + action);
    }

    void vider() {
        attentes.clear();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        attentes.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onClic(PlayerCustomClickEvent event) {
        Key id = event.getIdentifier();
        if (!NAMESPACE.equals(id.namespace()) || !(event.getCommonConnection() instanceof PlayerGameConnection jeu)) return;
        Player joueur = jeu.getPlayer();
        Map<String, String> lus = new HashMap<>();
        Attente attendue = attentes.get(joueur.getUniqueId());
        try {
            DialogResponseView vue = event.getDialogResponseView();
            if (vue != null && attendue != null) {
                for (String cle : attendue.cles()) {
                    String v = vue.getText(cle);
                    if (v != null) lus.put(cle, v);
                }
            }
        } catch (RuntimeException ignored) {
            // réponse illisible : champs vides
        }
        if (plugin.getServer().isPrimaryThread()) traiter(joueur, id, lus);
        else plugin.getServer().getScheduler().runTask(plugin, () -> traiter(joueur, id, lus));
    }

    private void traiter(Player joueur, Key id, Map<String, String> lus) {
        String[] parties = id.value().split("/", -1);
        if (parties.length != 3 || parties[1].length() != 32 || !joueur.isOnline()) return;
        if (!VALIDER.equals(parties[2]) && !ANNULER.equals(parties[2])) return;
        Attente a = attentes.get(joueur.getUniqueId());
        if (a == null || !a.saisie().equals(parties[0])
                || !MessageDigest.isEqual(a.jeton().getBytes(StandardCharsets.UTF_8), parties[1].getBytes(StandardCharsets.UTF_8))) {
            return;
        }
        if (!attentes.remove(joueur.getUniqueId(), a)) return;
        aveuglement.close(joueur);
        if (System.nanoTime() - a.fin() >= 0) {
            plugin.message(joueur, "editeur.dialogue-expire");
            return;
        }
        try {
            a.reaction().accepter(joueur, VALIDER.equals(parties[2]) ? lus : null);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Dialogue « " + parties[0] + " » de " + joueur.getName(), e);
        }
    }
}
