package org.Cry_Legende.sHLuckyBlocks;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Les textes de messages.yml et des fichiers de couleur. Les couleurs s'y écrivent en codes ({@code &c}, {@code &l},
 * {@code &#RRVVBB}) ou en balises MiniMessage ({@code <red>}, {@code <bold>}, {@code <click:…>}), au choix et même mélangés.
 * <p>
 * Seul le modèle écrit par le staff est interprété. Une valeur glissée dedans (pseudo, commande, nom tapé en jeu) s'affiche
 * lettre pour lettre : ni ses codes ni ses balises ne sont lus.
 */
final class Textes {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    /** Un code de couleur ; ou une balise dont le contenu n'est pas un texte affiché (commande, page web), laissée telle quelle. */
    private static final Pattern CODE = Pattern.compile("<(?:click|insert|insertion):(?:'[^']*'|\"[^\"]*\"|[^'\">])*>"
            + "|[&§](?:#([0-9a-fA-F]{6})|([0-9a-fk-orA-FK-OR]))");
    private static final String[] COULEURS = {"black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray",
            "dark_gray", "blue", "green", "aqua", "red", "light_purple", "yellow", "white"};

    private Textes() {
    }

    /** Le modèle avec ses valeurs, données par paires : « {nom} », valeur. */
    static Component lire(String modele, String... valeurs) {
        String texte = balises(modele);
        for (int i = 0; i + 1 < valeurs.length; i += 2) {
            // un « § » dans une valeur ferait refuser tout le texte
            texte = texte.replace(valeurs[i], MM.escapeTags(valeurs[i + 1].replace('§', '&')));
        }
        return MM.deserialize(texte);
    }

    /**
     * Les codes du modèle en balises. Comme dans le jeu, une couleur enlève le gras, l'italique… mis par les codes d'avant, et
     * {@code &r} enlève tout. Les balises déjà écrites ne changent pas.
     */
    static String balises(String modele) {
        Matcher m = CODE.matcher(modele);
        StringBuilder sortie = new StringBuilder();
        List<String> styles = new ArrayList<>();
        while (m.find()) {
            String hexa = m.group(1);
            String remplacement;
            if (hexa != null) {
                remplacement = sans(styles) + "<#" + hexa + ">";
            } else if (m.group(2) == null) {
                remplacement = m.group();
            } else {
                char code = m.group(2).toLowerCase(Locale.ROOT).charAt(0);
                String style = switch (code) {
                    case 'k' -> "obfuscated";
                    case 'l' -> "bold";
                    case 'm' -> "strikethrough";
                    case 'n' -> "underlined";
                    case 'o' -> "italic";
                    default -> null;
                };
                if (style != null) {
                    styles.add(style);
                    remplacement = "<" + style + ">";
                } else if (code == 'r') {
                    styles.clear();
                    remplacement = "<reset>";
                } else {
                    remplacement = sans(styles) + "<" + COULEURS[Character.digit(code, 16)] + ">";
                }
            }
            m.appendReplacement(sortie, Matcher.quoteReplacement(remplacement));
        }
        return m.appendTail(sortie).toString().replace("§", "");
    }

    /** Les balises qui arrêtent ces styles, oubliés ensuite. */
    private static String sans(List<String> styles) {
        StringBuilder s = new StringBuilder();
        for (String style : styles) s.append("<!").append(style).append('>');
        styles.clear();
        return s.toString();
    }
}
