package org.Cry_Legende.sHLuckyBlocks;

import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Une couleur de lucky block, lue dans couleurs/&lt;id&gt;.yml. Immuable : un rechargement ou une modification de l'éditeur
 * remplace l'objet entier.
 *
 * @param fichier nom du fichier dans couleurs/, tel qu'il est écrit (majuscules comprises)
 * @param titre   nom de l'objet sans ses couleurs (listes, messages)
 * @param modele  objet donné aux joueurs, quantité 1
 * @param mondes  noms des mondes en minuscules, null : la liste de config.yml
 * @param scenes  poids des mises en scène propres à la couleur (remplacent ceux de config.yml), null : aucun
 * @param cumuls  poids cumulés des tirages, dans l'ordre (tirage = recherche dichotomique)
 */
record Couleur(String id, String fichier, String titre, ItemStack modele, Material bloc, Set<String> mondes, boolean animation,
               Particle particule, Son son, boolean lumiere, java.util.Map<String, Integer> scenes, List<Tirage> tirages,
               long[] cumuls, long total) {

    /** Son joué à un endroit ou pour un joueur. */
    record Son(Sound son, float volume, float hauteur) {
    }

    static Couleur creer(String id, String fichier, String titre, ItemStack modele, Material bloc, Set<String> mondes,
                         boolean animation, Particle particule, Son son, boolean lumiere, java.util.Map<String, Integer> scenes,
                         List<Tirage> tirages) {
        long[] cumuls = new long[tirages.size()];
        long total = 0;
        for (int i = 0; i < tirages.size(); i++) {
            total += Math.max(0, tirages.get(i).poids());
            cumuls[i] = total;
        }
        return new Couleur(id, fichier, titre, modele, bloc, mondes, animation, particule, son, lumiere, scenes, List.copyOf(tirages), cumuls, total);
    }

    /** Même couleur avec d'autres tirages (éditeur). */
    Couleur avecTirages(List<Tirage> nouveaux) {
        return creer(id, fichier, titre, modele, bloc, mondes, animation, particule, son, lumiere, scenes, nouveaux);
    }

    /** Un tirage au hasard selon les poids, null si la couleur n'a aucun poids. */
    Tirage tirer() {
        if (total <= 0) return null;
        long r = ThreadLocalRandom.current().nextLong(total);
        // premier cumul strictement supérieur à r
        int bas = 0;
        int haut = cumuls.length - 1;
        while (bas < haut) {
            int milieu = (bas + haut) >>> 1;
            if (cumuls[milieu] > r) haut = milieu;
            else bas = milieu + 1;
        }
        return tirages.get(bas);
    }

    Tirage tirage(String idTirage) {
        for (Tirage t : tirages) {
            if (t.id().equals(idTirage)) return t;
        }
        return null;
    }

    int index(String idTirage) {
        for (int i = 0; i < tirages.size(); i++) {
            if (tirages.get(i).id().equals(idTirage)) return i;
        }
        return -1;
    }

    /** Pourcentage d'un poids dans cette couleur, avec deux décimales et une virgule. */
    String pourcentage(int poids) {
        if (total <= 0 || poids <= 0) return "0";
        double p = 100.0 * poids / total;
        String texte = String.format(Locale.ROOT, "%.2f", p);
        if (texte.endsWith(".00")) texte = texte.substring(0, texte.length() - 3);
        else if (texte.endsWith("0")) texte = texte.substring(0, texte.length() - 1);
        return texte.replace('.', ',');
    }

    boolean autoriseDans(String monde, Set<String> parDefaut) {
        Set<String> liste = mondes != null ? mondes : parDefaut;
        return liste.contains(monde.toLowerCase(Locale.ROOT));
    }

    ItemStack objet(int quantite) {
        ItemStack objet = modele.clone();
        objet.setAmount(quantite);
        return objet;
    }
}
