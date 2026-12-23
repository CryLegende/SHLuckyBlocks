package org.Cry_Legende.sHLuckyBlocks;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Éditeur des tirages pour le staff, dans la forme des menus SkyHand : menu des couleurs, puis un sous-menu par
 * couleur avec ses tirages et leur pourcentage, puis la fiche d'un tirage. Les saisies de texte passent par des
 * dialogues. Chaque changement est en mémoire tout de suite (les casses suivantes l'utilisent) et part dans le fichier de
 * la couleur ; les menus ouverts de cette couleur se redessinent.
 */
final class Editeur implements Listener {

    private static final int PAR_PAGE = 28;
    private static final int[] CASES_LISTE = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43};
    private static final int CASE_PRECEDENTE = 45;
    private static final int CASE_AJOUTER = 47;
    private static final int CASE_RETOUR_LISTE = 49;
    private static final int CASE_SUIVANTE = 53;
    private static final int CASE_APERCU = 13;
    private static final int CASE_POIDS = 28;
    private static final int CASE_MODIFIER = 30;
    private static final int CASE_DUPLIQUER = 32;
    private static final int CASE_SUPPRIMER = 34;
    private static final int CASE_RETOUR_FICHE = 40;
    private static final int MAX_COMMANDES = 16000;

    /** Menu ouvert par un joueur : ce qu'il montre, pour le redessiner et lire les clics. */
    private abstract static class Menu implements InventoryHolder {
        Inventory inventaire;

        @Override
        public Inventory getInventory() {
            return inventaire;
        }
    }

    private static final class MenuCouleurs extends Menu {
        final Map<Integer, String> couleurs = new HashMap<>();
    }

    private static final class MenuCouleur extends Menu {
        final String couleur;
        final int page;
        final Map<Integer, String> tirages = new HashMap<>();

        MenuCouleur(String couleur, int page) {
            this.couleur = couleur;
            this.page = page;
        }
    }

    private static final class MenuTirage extends Menu {
        final String couleur;
        final String tirage;

        MenuTirage(String couleur, String tirage) {
            this.couleur = couleur;
            this.tirage = tirage;
        }
    }

    private final SHLuckyBlocks plugin;

    Editeur(SHLuckyBlocks plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ menu des couleurs

    void ouvrirCouleurs(Player joueur) {
        Reglages r = plugin.reglages();
        List<Couleur> couleurs = new ArrayList<>(r.couleurs().values());
        int rangees = Math.clamp((couleurs.size() + 6) / 7, 1, 4);
        MenuCouleurs menu = new MenuCouleurs();
        menu.inventaire = plugin.getServer().createInventory(menu, 9 * (rangees + 2), plugin.texte(plugin.brut("editeur.titre-couleurs")));
        cadre(menu.inventaire, r);
        for (int i = 0; i < couleurs.size() && i < rangees * 7; i++) {
            Couleur c = couleurs.get(i);
            int slot = 9 * (i / 7 + 1) + 1 + i % 7;
            ItemStack icone = c.objet(1);
            icone.editPersistentDataContainer(pdc -> pdc.remove(plugin.cleCouleur()));
            icone.setData(DataComponentTypes.LORE, ItemLore.lore(lignes("editeur.couleur-lore",
                    "{nombre}", String.valueOf(c.tirages().size()), "{total}", String.valueOf(c.total()), "{couleur}", c.id())));
            menu.inventaire.setItem(slot, icone);
            menu.couleurs.put(slot, c.id());
        }
        joueur.openInventory(menu.inventaire);
    }

    // ------------------------------------------------------------------ sous-menu d'une couleur

    void ouvrirCouleur(Player joueur, String id, int page) {
        Couleur c = plugin.reglages().couleurs().get(id);
        if (c == null) {
            ouvrirCouleurs(joueur);
            return;
        }
        int pages = pages(c);
        MenuCouleur menu = new MenuCouleur(id, Math.clamp(page, 0, pages - 1));
        menu.inventaire = plugin.getServer().createInventory(menu, 54, titreCouleur(c, menu.page, pages));
        dessinerCouleur(menu, c);
        joueur.openInventory(menu.inventaire);
    }

    private static int pages(Couleur c) {
        return Math.max(1, (c.tirages().size() + PAR_PAGE - 1) / PAR_PAGE);
    }

    private Component titreCouleur(Couleur c, int page, int pages) {
        return plugin.texte(plugin.brut("editeur.titre-couleur"), "{nom}", c.titre(), "{page}", String.valueOf(page + 1),
                "{pages}", String.valueOf(pages));
    }

    private void dessinerCouleur(MenuCouleur menu, Couleur c) {
        Reglages r = plugin.reglages();
        Inventory inv = menu.inventaire;
        inv.clear();
        menu.tirages.clear();
        cadre(inv, r);
        int debut = menu.page * PAR_PAGE;
        for (int i = 0; i < PAR_PAGE && debut + i < c.tirages().size(); i++) {
            Tirage t = c.tirages().get(debut + i);
            inv.setItem(CASES_LISTE[i], objetTirage(c, t, "editeur.tirage-lore", r.menus().lignesCommandes()));
            menu.tirages.put(CASES_LISTE[i], t.id());
        }
        int pages = pages(c);
        if (menu.page > 0) inv.setItem(CASE_PRECEDENTE, bouton(r.menus().pagePrecedente(), "editeur.page-precedente", null));
        if (menu.page < pages - 1) inv.setItem(CASE_SUIVANTE, bouton(r.menus().pageSuivante(), "editeur.page-suivante", null));
        inv.setItem(CASE_AJOUTER, bouton(r.menus().ajouter(), "editeur.ajouter-nom", "editeur.ajouter-lore"));
        inv.setItem(CASE_RETOUR_LISTE, bouton(r.menus().retour(), "editeur.retour", null));
    }

    private ItemStack objetTirage(Couleur c, Tirage t, String cleLore, int maxCommandes) {
        Reglages r = plugin.reglages();
        ItemStack objet = ItemStack.of(t.icone() != null ? t.icone() : r.menus().iconeTirage());
        objet.setData(DataComponentTypes.CUSTOM_NAME, plugin.texte(plugin.brut("editeur.tirage-nom"), "{nom}", t.nom())
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        String[] valeurs = {"{tirage}", t.id(), "{poids}", String.valueOf(t.poids()), "{total}", String.valueOf(c.total()),
                "{pourcentage}", c.pourcentage(t.poids()), "{nom}", t.nom()};
        List<Component> lore = new ArrayList<>();
        for (String ligne : plugin.lignes(cleLore)) {
            if (ligne.strip().equals("{commandes}")) {
                lore.addAll(commandes(t, maxCommandes, r.menus().largeurCommande()));
            } else if (t.poids() == 0 && ligne.contains("{pourcentage}")) {
                lore.add(italique(plugin.texte(plugin.brut("editeur.tirage-mis-de-cote"))));
            } else {
                lore.add(italique(plugin.texte(ligne, valeurs)));
            }
        }
        objet.setData(DataComponentTypes.LORE, ItemLore.lore(lore));
        objet.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay()
                .hiddenComponents(Set.of(DataComponentTypes.ATTRIBUTE_MODIFIERS, DataComponentTypes.ENCHANTMENTS,
                        DataComponentTypes.STORED_ENCHANTMENTS, DataComponentTypes.POTION_CONTENTS)).build());
        return objet;
    }

    private List<Component> commandes(Tirage t, int max, int largeur) {
        List<Component> lignes = new ArrayList<>();
        if (t.commandes().isEmpty()) {
            lignes.add(italique(plugin.texte(plugin.brut("editeur.commandes-aucune"))));
            return lignes;
        }
        int montrees = Math.min(max, t.commandes().size());
        for (int i = 0; i < montrees; i++) {
            String c = t.commandes().get(i);
            if (c.length() > largeur) c = c.substring(0, largeur - 1) + "…";
            lignes.add(italique(plugin.texte(plugin.brut("editeur.commande-ligne"), "{commande}", c)));
        }
        if (t.commandes().size() > montrees) {
            lignes.add(italique(plugin.texte(plugin.brut("editeur.commandes-reste"), "{reste}",
                    String.valueOf(t.commandes().size() - montrees))));
        }
        return lignes;
    }

    // ------------------------------------------------------------------ fiche d'un tirage

    void ouvrirTirage(Player joueur, String couleur, String tirage) {
        Couleur c = plugin.reglages().couleurs().get(couleur);
        Tirage t = c == null ? null : c.tirage(tirage);
        if (t == null) {
            ouvrirCouleur(joueur, couleur, 0);
            return;
        }
        MenuTirage menu = new MenuTirage(couleur, tirage);
        menu.inventaire = plugin.getServer().createInventory(menu, 45, plugin.texte(plugin.brut("editeur.titre-tirage"), "{nom}", c.titre()));
        dessinerTirage(menu, c, t);
        joueur.openInventory(menu.inventaire);
    }

    private void dessinerTirage(MenuTirage menu, Couleur c, Tirage t) {
        Reglages r = plugin.reglages();
        Inventory inv = menu.inventaire;
        inv.clear();
        cadre(inv, r);
        inv.setItem(CASE_APERCU, objetTirage(c, t, "editeur.tirage-lore", Integer.MAX_VALUE));
        String[] valeurs = {"{poids}", String.valueOf(t.poids()), "{pourcentage}", c.pourcentage(t.poids()),
                "{total}", String.valueOf(c.total())};
        inv.setItem(CASE_POIDS, bouton(r.menus().poids(), "editeur.poids-nom", "editeur.poids-lore", valeurs));
        inv.setItem(CASE_MODIFIER, bouton(r.menus().modifier(), "editeur.modifier-nom", "editeur.modifier-lore"));
        inv.setItem(CASE_DUPLIQUER, bouton(r.menus().dupliquer(), "editeur.dupliquer-nom", "editeur.dupliquer-lore"));
        inv.setItem(CASE_SUPPRIMER, bouton(r.menus().supprimer(), "editeur.supprimer-nom", "editeur.supprimer-lore"));
        inv.setItem(CASE_RETOUR_FICHE, bouton(r.menus().retour(), "editeur.retour", null));
    }

    // ------------------------------------------------------------------ objets des menus

    private void cadre(Inventory inv, Reglages r) {
        ItemStack vitre = ItemStack.of(r.menus().cadre());
        vitre.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay().hideTooltip(true).build());
        int taille = inv.getSize();
        for (int i = 0; i < taille; i++) {
            int ligne = i / 9;
            int colonne = i % 9;
            if (ligne == 0 || ligne == taille / 9 - 1 || colonne == 0 || colonne == 8) inv.setItem(i, vitre);
        }
    }

    private ItemStack bouton(Material materiau, String cleNom, String cleLore, String... valeurs) {
        ItemStack objet = ItemStack.of(materiau);
        objet.setData(DataComponentTypes.CUSTOM_NAME, italique(plugin.texte(plugin.brut(cleNom), valeurs)));
        if (cleLore != null) objet.setData(DataComponentTypes.LORE, ItemLore.lore(lignes(cleLore, valeurs)));
        objet.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay()
                .hiddenComponents(Set.of(DataComponentTypes.ATTRIBUTE_MODIFIERS, DataComponentTypes.ENCHANTMENTS)).build());
        return objet;
    }

    private List<Component> lignes(String cle, String... valeurs) {
        List<Component> lignes = new ArrayList<>();
        for (String l : plugin.lignes(cle)) lignes.add(italique(plugin.texte(l, valeurs)));
        return lignes;
    }

    private static Component italique(Component c) {
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    // ------------------------------------------------------------------ clics

    @EventHandler
    public void onClic(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof Menu menu)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player joueur) || event.getClickedInventory() != menu.inventaire) return;
        if (!joueur.hasPermission("shluckyblocks.admin.editor")) {
            joueur.closeInventory();
            return;
        }
        int slot = event.getSlot();
        ClickType clic = event.getClick();
        switch (menu) {
            case MenuCouleurs m -> {
                String id = m.couleurs.get(slot);
                if (id == null) return;
                page(joueur);
                ouvrirCouleur(joueur, id, 0);
            }
            case MenuCouleur m -> clicCouleur(joueur, m, slot, clic);
            case MenuTirage m -> clicTirage(joueur, m, slot, clic);
            default -> {
            }
        }
    }

    @EventHandler
    public void onGlisser(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof Menu) event.setCancelled(true);
    }

    private void clicCouleur(Player joueur, MenuCouleur m, int slot, ClickType clic) {
        Couleur c = plugin.reglages().couleurs().get(m.couleur);
        if (c == null) {
            ouvrirCouleurs(joueur);
            return;
        }
        switch (slot) {
            case CASE_RETOUR_LISTE -> {
                page(joueur);
                ouvrirCouleurs(joueur);
                return;
            }
            case CASE_PRECEDENTE -> {
                if (m.page > 0) {
                    page(joueur);
                    ouvrirCouleur(joueur, m.couleur, m.page - 1);
                }
                return;
            }
            case CASE_SUIVANTE -> {
                if (m.page < pages(c) - 1) {
                    page(joueur);
                    ouvrirCouleur(joueur, m.couleur, m.page + 1);
                }
                return;
            }
            case CASE_AJOUTER -> {
                dialogueTirage(joueur, c, null, null, null, null, null);
                return;
            }
            default -> {
            }
        }
        String id = m.tirages.get(slot);
        Tirage t = id == null ? null : c.tirage(id);
        if (t == null) return;
        if (clic.isShiftClick()) {
            page(joueur);
            ouvrirTirage(joueur, c.id(), t.id());
        } else if (clic.isLeftClick()) {
            changerPoids(joueur, c, t, t.poids() + 1);
        } else if (clic.isRightClick()) {
            changerPoids(joueur, c, t, t.poids() - 1);
        }
    }

    private void clicTirage(Player joueur, MenuTirage m, int slot, ClickType clic) {
        Couleur c = plugin.reglages().couleurs().get(m.couleur);
        Tirage t = c == null ? null : c.tirage(m.tirage);
        if (t == null) {
            plugin.message(joueur, "editeur.tirage-disparu");
            ouvrirCouleur(joueur, m.couleur, 0);
            return;
        }
        switch (slot) {
            case CASE_RETOUR_FICHE -> {
                page(joueur);
                ouvrirCouleur(joueur, c.id(), c.index(t.id()) / PAR_PAGE);
            }
            case CASE_POIDS -> {
                if (clic == ClickType.DROP || clic == ClickType.CONTROL_DROP) {
                    dialoguePoids(joueur, c, t, null);
                } else {
                    int pas = clic.isShiftClick() ? 10 : 1;
                    if (clic.isLeftClick()) changerPoids(joueur, c, t, t.poids() + pas);
                    else if (clic.isRightClick()) changerPoids(joueur, c, t, t.poids() - pas);
                }
            }
            case CASE_MODIFIER -> dialogueTirage(joueur, c, t, null, null, null, null);
            case CASE_DUPLIQUER -> dupliquer(joueur, c, t);
            case CASE_SUPPRIMER -> dialogueSuppression(joueur, c, t);
            default -> {
            }
        }
    }

    // ------------------------------------------------------------------ changements

    private void changerPoids(Player joueur, Couleur c, Tirage t, int poids) {
        int nouveau = Math.max(0, poids);
        if (nouveau == t.poids()) return;
        List<Tirage> tirages = new ArrayList<>(c.tirages());
        tirages.set(c.index(t.id()), t.avecPoids(nouveau));
        if (plugin.changerTirages(c.id(), tirages, joueur) == null) return;
        plugin.jouer(joueur, plugin.reglages().sonClic());
        rafraichir(c.id());
    }

    private void dupliquer(Player joueur, Couleur c, Tirage t) {
        String id = idLibre(c, t.id());
        String nom = t.nom() + " (copie)";
        List<Tirage> tirages = new ArrayList<>(c.tirages());
        tirages.add(c.index(t.id()) + 1, new Tirage(id, nom, t.poids(), t.icone(), t.commandes()));
        if (plugin.changerTirages(c.id(), tirages, joueur) == null) return;
        plugin.jouer(joueur, plugin.reglages().sonValidation());
        plugin.message(joueur, "editeur.duplique", "{nom}", nom, "{couleur}", c.id());
        rafraichir(c.id());
        ouvrirTirage(joueur, c.id(), id);
    }

    /**
     * Dialogue d'un tirage : nouveau (t null) ou modifié. Les valeurs non nulles remplacent celles du tirage (dialogue
     * rouvert après une erreur, avec ce que le joueur avait écrit).
     */
    private void dialogueTirage(Player joueur, Couleur c, Tirage t, String nom, String poids, String commandes, String erreur) {
        if (!dialoguesPossibles(joueur, c)) return;
        String n = nom != null ? nom : t != null ? t.nom() : "";
        String p = poids != null ? poids : t != null ? String.valueOf(t.poids()) : "1";
        String cmds = commandes != null ? commandes : t != null ? String.join("\n", t.commandes()) : "";
        List<String> texte = new ArrayList<>();
        if (erreur != null) texte.add(erreur);
        texte.add(plugin.brut("editeur.dialogue-aide"));
        String titre = t == null ? plugin.brut("editeur.dialogue-ajouter") : plugin.brut("editeur.dialogue-modifier");
        Dialogues.Ecran ecran = new Dialogues.Ecran(
                List.of(plugin.brut("editeur.dialogue-entete"), SHLuckyBlocks.remplacer(titre, "{nom}", echapper(t == null ? c.titre() : t.nom()))),
                texte,
                List.of(new Dialogues.Champ("nom", plugin.brut("editeur.champ-nom"), n, 64, 1),
                        new Dialogues.Champ("poids", plugin.brut("editeur.champ-poids"), p, 9, 1),
                        new Dialogues.Champ("commandes", plugin.brut("editeur.champ-commandes"), cmds, MAX_COMMANDES, 12)),
                plugin.brut("editeur.valider"), plugin.brut("editeur.annuler"));
        String idTirage = t == null ? null : t.id();
        plugin.dialogues().afficher(joueur, t == null ? "ajouter" : "modifier", ecran, (j, valeurs) -> {
            if (valeurs == null) {
                retour(j, c.id(), idTirage);
                return;
            }
            if (!j.hasPermission("shluckyblocks.admin.editor")) return;
            Couleur actuelle = plugin.reglages().couleurs().get(c.id());
            Tirage ancien = idTirage == null || actuelle == null ? null : actuelle.tirage(idTirage);
            if (actuelle == null || (idTirage != null && ancien == null)) {
                plugin.message(j, "editeur.tirage-disparu");
                return;
            }
            String nomLu = valeurs.getOrDefault("nom", "").strip();
            String poidsLu = valeurs.getOrDefault("poids", "").strip();
            String cmdsLues = valeurs.getOrDefault("commandes", "");
            Integer poidsEntier = poids(poidsLu);
            if (nomLu.isEmpty() || poidsEntier == null) {
                String e = nomLu.isEmpty() ? plugin.brut("editeur.nom-vide")
                        : SHLuckyBlocks.remplacer(plugin.brut("editeur.poids-invalide"), "{poids}", echapper(poidsLu));
                plugin.jouer(j, plugin.reglages().sonRefus());
                dialogueTirage(j, actuelle, ancien, nomLu, poidsLu, cmdsLues, e);
                return;
            }
            List<String> lignes = new ArrayList<>();
            for (String l : cmdsLues.split("\\R")) {
                String s = l.strip();
                if (s.startsWith("/")) s = s.substring(1).strip();
                if (!s.isEmpty()) lignes.add(s);
            }
            List<String> inconnues = plugin.commandesInconnues(lignes);
            if (inconnues.isEmpty()) {
                enregistrerTirage(j, c.id(), idTirage, nomLu, poidsEntier, lignes);
            } else {
                dialogueInconnues(j, c, idTirage, nomLu, poidsEntier, poidsLu, cmdsLues, lignes, inconnues);
            }
        });
    }

    /**
     * Des commandes dont le serveur ne connaît pas le nom : rien n'est encore écrit. « Enregistrer » les garde quand même (le
     * plugin qui les porte peut être absent pour le moment), « Corriger » rouvre le tirage tel qu'il vient d'être écrit.
     */
    private void dialogueInconnues(Player joueur, Couleur c, String idTirage, String nom, int poids, String poidsLu, String saisie,
                                   List<String> lignes, List<String> inconnues) {
        List<String> texte = new ArrayList<>();
        texte.add(plugin.brut("editeur.inconnues-texte"));
        for (String commande : inconnues.subList(0, Math.min(8, inconnues.size()))) {
            texte.add(SHLuckyBlocks.remplacer(plugin.brut("editeur.inconnues-ligne"), "{commande}", echapper(commande)));
        }
        Dialogues.Ecran ecran = new Dialogues.Ecran(
                List.of(plugin.brut("editeur.dialogue-entete"), plugin.brut("editeur.inconnues-titre")), texte, List.of(),
                plugin.brut("editeur.inconnues-enregistrer"), plugin.brut("editeur.inconnues-corriger"));
        plugin.jouer(joueur, plugin.reglages().sonRefus());
        plugin.dialogues().afficher(joueur, "inconnues", ecran, (j, valeurs) -> {
            if (!j.hasPermission("shluckyblocks.admin.editor")) return;
            if (valeurs != null) {
                enregistrerTirage(j, c.id(), idTirage, nom, poids, lignes);
                return;
            }
            Couleur actuelle = plugin.reglages().couleurs().get(c.id());
            if (actuelle != null) {
                dialogueTirage(j, actuelle, idTirage == null ? null : actuelle.tirage(idTirage), nom, poidsLu, saisie, null);
            }
        });
    }

    private void enregistrerTirage(Player j, String couleur, String idTirage, String nomLu, int poidsEntier, List<String> lignes) {
        Couleur actuelle = plugin.reglages().couleurs().get(couleur);
        Tirage ancien = idTirage == null || actuelle == null ? null : actuelle.tirage(idTirage);
        if (actuelle == null || (idTirage != null && ancien == null)) {
            plugin.message(j, "editeur.tirage-disparu");
            return;
        }
        List<Tirage> tirages = new ArrayList<>(actuelle.tirages());
        if (ancien == null) {
            tirages.add(new Tirage(idLibre(actuelle, slug(nomLu)), nomLu, poidsEntier, null, lignes));
        } else {
            tirages.set(actuelle.index(ancien.id()), new Tirage(ancien.id(), nomLu, poidsEntier, ancien.icone(), lignes));
        }
        if (plugin.changerTirages(actuelle.id(), tirages, j) == null) return;
        plugin.jouer(j, plugin.reglages().sonValidation());
        plugin.message(j, ancien == null ? "editeur.ajoute" : "editeur.enregistre", "{nom}", nomLu, "{couleur}", actuelle.id());
        rafraichir(actuelle.id());
        if (ancien == null) ouvrirCouleur(j, actuelle.id(), (tirages.size() - 1) / PAR_PAGE);
        else ouvrirTirage(j, actuelle.id(), ancien.id());
    }

    private void dialoguePoids(Player joueur, Couleur c, Tirage t, String erreur) {
        if (!dialoguesPossibles(joueur, c)) return;
        List<String> texte = erreur == null ? List.of() : List.of(erreur);
        Dialogues.Ecran ecran = new Dialogues.Ecran(
                List.of(plugin.brut("editeur.dialogue-entete"), SHLuckyBlocks.remplacer(plugin.brut("editeur.dialogue-poids"), "{nom}", echapper(t.nom()))),
                texte,
                List.of(new Dialogues.Champ("poids", plugin.brut("editeur.champ-poids"), String.valueOf(t.poids()), 9, 1)),
                plugin.brut("editeur.valider"), plugin.brut("editeur.annuler"));
        plugin.dialogues().afficher(joueur, "poids", ecran, (j, valeurs) -> {
            if (valeurs == null) {
                retour(j, c.id(), t.id());
                return;
            }
            if (!j.hasPermission("shluckyblocks.admin.editor")) return;
            Couleur actuelle = plugin.reglages().couleurs().get(c.id());
            Tirage ancien = actuelle == null ? null : actuelle.tirage(t.id());
            if (ancien == null) {
                plugin.message(j, "editeur.tirage-disparu");
                return;
            }
            String lu = valeurs.getOrDefault("poids", "").strip();
            Integer poids = poids(lu);
            if (poids == null) {
                plugin.jouer(j, plugin.reglages().sonRefus());
                dialoguePoids(j, actuelle, ancien, SHLuckyBlocks.remplacer(plugin.brut("editeur.poids-invalide"), "{poids}", echapper(lu)));
                return;
            }
            List<Tirage> tirages = new ArrayList<>(actuelle.tirages());
            tirages.set(actuelle.index(ancien.id()), ancien.avecPoids(poids));
            if (plugin.changerTirages(actuelle.id(), tirages, j) == null) return;
            plugin.jouer(j, plugin.reglages().sonValidation());
            plugin.message(j, "editeur.enregistre", "{nom}", ancien.nom(), "{couleur}", actuelle.id());
            rafraichir(actuelle.id());
            ouvrirTirage(j, actuelle.id(), ancien.id());
        });
    }

    private void dialogueSuppression(Player joueur, Couleur c, Tirage t) {
        if (!dialoguesPossibles(joueur, c)) return;
        Dialogues.Ecran ecran = new Dialogues.Ecran(
                List.of(plugin.brut("editeur.dialogue-entete"), SHLuckyBlocks.remplacer(plugin.brut("editeur.dialogue-supprimer"), "{nom}", echapper(t.nom()))),
                List.of(plugin.brut("editeur.dialogue-supprimer-texte")),
                List.of(), plugin.brut("editeur.oui"), plugin.brut("editeur.non"));
        plugin.dialogues().afficher(joueur, "supprimer", ecran, (j, valeurs) -> {
            if (valeurs == null) {
                retour(j, c.id(), t.id());
                return;
            }
            if (!j.hasPermission("shluckyblocks.admin.editor")) return;
            Couleur actuelle = plugin.reglages().couleurs().get(c.id());
            if (actuelle == null || actuelle.tirage(t.id()) == null) {
                plugin.message(j, "editeur.tirage-disparu");
                return;
            }
            int index = actuelle.index(t.id());
            List<Tirage> tirages = new ArrayList<>(actuelle.tirages());
            tirages.remove(index);
            if (plugin.changerTirages(actuelle.id(), tirages, j) == null) return;
            plugin.jouer(j, plugin.reglages().sonValidation());
            plugin.message(j, "editeur.supprime", "{nom}", t.nom(), "{couleur}", actuelle.id());
            rafraichir(actuelle.id());
            ouvrirCouleur(j, actuelle.id(), Math.max(0, index - 1) / PAR_PAGE);
        });
    }

    /** Dialogue annulé : retour à la fiche du tirage, ou au sous-menu de la couleur pour un ajout. */
    private void retour(Player joueur, String couleur, String tirage) {
        if (tirage == null) ouvrirCouleur(joueur, couleur, 0);
        else ouvrirTirage(joueur, couleur, tirage);
    }

    private boolean dialoguesPossibles(Player joueur, Couleur c) {
        if (plugin.dialogues().possible(joueur)) {
            joueur.closeInventory();
            return true;
        }
        plugin.jouer(joueur, plugin.reglages().sonRefus());
        plugin.message(joueur, "editeur.client-ancien", "{couleur}", c.id());
        return false;
    }

    private static Integer poids(String texte) {
        try {
            int p = Integer.parseInt(texte.replace(" ", ""));
            return p < 0 || p > FichierCouleur.POIDS_MAX ? null : p;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Valeur écrite par un joueur, glissée dans un texte MiniMessage : ses balises ne sont pas lues. */
    private static String echapper(String texte) {
        return net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().escapeTags(texte);
    }

    /** Identifiant d'un tirage tiré de son nom : minuscules sans accents, tirets. */
    static String slug(String nom) {
        String s = Normalizer.normalize(nom, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (s.length() > 40) s = s.substring(0, 40).replaceAll("-+$", "");
        return s.isEmpty() ? "tirage" : s;
    }

    private static String idLibre(Couleur c, String base) {
        Set<String> pris = new HashSet<>();
        c.tirages().forEach(t -> pris.add(t.id()));
        if (!pris.contains(base)) return base;
        int n = 2;
        while (pris.contains(base + "-" + n)) n++;
        return base + "-" + n;
    }

    private void page(Player joueur) {
        plugin.jouer(joueur, plugin.reglages().sonPage());
    }

    // ------------------------------------------------------------------ menus ouverts

    /** Redessine les menus ouverts de cette couleur (pourcentages, noms, nombre de pages). */
    void rafraichir(String couleur) {
        Couleur c = plugin.reglages().couleurs().get(couleur);
        for (Player j : plugin.getServer().getOnlinePlayers()) {
            Object holder = j.getOpenInventory().getTopInventory().getHolder(false);
            if (holder instanceof MenuCouleur m && m.couleur.equals(couleur)) {
                if (c == null || m.page >= pages(c)) ouvrirCouleur(j, couleur, m.page);
                else dessinerCouleur(m, c);
            } else if (holder instanceof MenuTirage m && m.couleur.equals(couleur)) {
                Tirage t = c == null ? null : c.tirage(m.tirage);
                if (t == null) ouvrirCouleur(j, couleur, 0);
                else dessinerTirage(m, c, t);
            }
        }
    }

    /** Après un rechargement : chaque menu ouvert est redessiné, ou fermé si sa couleur n'existe plus. */
    void rafraichirTout() {
        for (Player j : plugin.getServer().getOnlinePlayers()) {
            Object holder = j.getOpenInventory().getTopInventory().getHolder(false);
            switch (holder) {
                case MenuCouleurs m -> ouvrirCouleurs(j);
                case MenuCouleur m -> rafraichir(m.couleur);
                case MenuTirage m -> rafraichir(m.couleur);
                case null, default -> {
                }
            }
        }
    }

    /** Ferme les menus ouverts (arrêt ou rechargement à chaud du plugin). */
    void fermerTout() {
        for (Player j : plugin.getServer().getOnlinePlayers()) {
            if (j.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu) j.closeInventory();
        }
    }
}
