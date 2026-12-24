package org.Cry_Legende.sHLuckyBlocks;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.Cry_Legende.socle.Couleurs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Codes de couleur et balises dans les textes du staff, jamais dans une valeur. */
class TextesTest {

    /** Un modèle en codes se voit exactement comme dans les autres plugins. */
    @ParameterizedTest
    @ValueSource(strings = {
        "&7&l« &c&lSH &8&l» &7La couleur &cjaune &7n'existe pas.",
        "&e&lLuckyBlock &o&nJaune&r puis plus rien",
        "&#FFAA00Orange exact &lgras &#00FF00vert maigre",
        "&LMajuscules &CROUGE",
        "Sel & poivre, 100 &% et &z restent",
        "§aAncien code §lgras"})
    void lesCodesSeVoientCommeAilleurs(String modele) {
        assertEquals(lettres(Couleurs.composant(modele)), lettres(Textes.lire(modele)));
    }

    /** Un modèle en balises ne change pas. */
    @ParameterizedTest
    @ValueSource(strings = {
        "<gray><bold>« <red>SH <dark_gray>»</bold> <gray>Un lucky block",
        "<click:run_command:'/shluckyblocks list jaune'><hover:show_text:'<gray>Voir'><yellow>jaune</hover></click>",
        "<#17bc1b>Couleur exacte <u>soulignée</u>"})
    void lesBalisesNeChangentPas(String modele) {
        assertEquals(modele, Textes.balises(modele));
        assertEquals(MiniMessage.miniMessage().deserialize(modele), Textes.lire(modele));
    }

    @Test
    void lesDeuxSeMelangent() {
        List<Lettre> lettres = lettres(Textes.lire("<bold>A&cB</bold>C&lD&aE"));
        assertEquals(new Lettre('A', null, List.of(TextDecoration.BOLD)), lettres.get(0));
        // le gras d'une balise s'arrête avec sa balise, celui d'un code avec la couleur suivante
        assertEquals(new Lettre('B', NamedTextColor.RED, List.of(TextDecoration.BOLD)), lettres.get(1));
        assertEquals(new Lettre('E', NamedTextColor.GREEN, List.of()), lettres.get(4));
    }

    /** Une commande à lancer garde ses codes : ils sont pour elle, pas pour ce texte. */
    @Test
    void uneCommandeCliquableGardeSesCodes() {
        Component c = Textes.lire("<click:run_command:'/sm Alix &aOui <x>'>&eCliquez</click>");
        assertEquals("Cliquez", PlainTextComponentSerializer.plainText().serialize(c));
        assertEquals(ClickEvent.runCommand("/sm Alix &aOui <x>"), clic(c));
    }

    /** Ce qu'un joueur a tapé s'affiche lettre pour lettre, dans la couleur du modèle. */
    @ParameterizedTest
    @ValueSource(strings = {
        "<green>vert</green>", "&agras &l&#FF0000rouge", "<click:run_command:'/op Alix'>ici</click>", "a < b & c > d", "{nom} {couleur}"})
    void uneValeurNEstJamaisLue(String valeur) {
        for (String modele : List.of("&cTirage {nom} fin", "<red>Tirage {nom} fin")) {
            List<Lettre> lettres = lettres(Textes.lire(modele, "{nom}", valeur));
            assertEquals("Tirage " + valeur + " fin", texte(lettres));
            assertTrue(lettres.stream().allMatch(l -> l.couleur() == NamedTextColor.RED && l.styles().isEmpty()), lettres.toString());
        }
    }

    /** Un « § » venu d'un nom ne fait pas échouer le message. */
    @Test
    void unAncienCodeDansUneValeurResteDuTexte() {
        assertEquals("Tirage &aA", texte(lettres(Textes.lire("&7Tirage {nom}", "{nom}", "§aA"))));
    }

    // ------------------------------------------------------------------ lecture d'un composant

    private record Lettre(char lettre, TextColor couleur, List<TextDecoration> styles) {
    }

    private static String texte(List<Lettre> lettres) {
        StringBuilder s = new StringBuilder();
        lettres.forEach(l -> s.append(l.lettre()));
        return s.toString();
    }

    /** Chaque lettre telle que le joueur la voit. */
    private static List<Lettre> lettres(Component c) {
        List<Lettre> sortie = new ArrayList<>();
        parcourir(c, Style.empty(), sortie);
        return sortie;
    }

    private static void parcourir(Component c, Style parent, List<Lettre> sortie) {
        Style style = c.style().merge(parent, Style.Merge.Strategy.IF_ABSENT_ON_TARGET);
        if (c instanceof TextComponent t) {
            List<TextDecoration> styles = new ArrayList<>();
            for (TextDecoration d : TextDecoration.values()) if (style.hasDecoration(d)) styles.add(d);
            for (char lettre : t.content().toCharArray()) sortie.add(new Lettre(lettre, style.color(), styles));
        }
        for (Component enfant : c.children()) parcourir(enfant, style, sortie);
    }

    private static ClickEvent clic(Component c) {
        if (c.clickEvent() != null) return c.clickEvent();
        for (Component enfant : c.children()) {
            ClickEvent trouve = clic(enfant);
            if (trouve != null) return trouve;
        }
        return null;
    }
}
