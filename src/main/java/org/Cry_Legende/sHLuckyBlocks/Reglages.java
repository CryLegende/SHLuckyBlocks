package org.Cry_Legende.sHLuckyBlocks;

import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.Map;
import java.util.Set;

/**
 * Tout ce qui est lu dans config.yml, messages.yml et couleurs/. Immuable : un rechargement remplace l'objet entier,
 * les fils qui le lisent voient l'ancien ou le nouveau, jamais un mélange.
 *
 * @param mondes   mondes par défaut, en minuscules
 * @param couleurs couleurs par identifiant en minuscules, dans l'ordre des fichiers
 * @param blocs    blocs posés par toutes les couleurs (tri rapide à la casse)
 */
record Reglages(Set<String> mondes, double distance, int intervalle, double taille, double hauteur,
                int animDuree, double animMontee, double animTours, double animTailleFin, int animEclat, int animParticules,
                int animRecompense, Menus menus, int versionMin, long expirationSecondes, boolean aveugler,
                Couleur.Son sonPage, Couleur.Son sonClic, Couleur.Son sonValidation, Couleur.Son sonRefus,
                YamlConfiguration messages, Map<String, Couleur> couleurs, Set<Material> blocs) {

    /** Objets et textes de l'éditeur. */
    record Menus(Material iconeTirage, int lignesCommandes, int largeurCommande, Material cadre, Material retour,
                 Material ajouter, Material pagePrecedente, Material pageSuivante, Material poids, Material modifier,
                 Material dupliquer, Material supprimer) {
    }

    Reglages avecCouleurs(Map<String, Couleur> nouvelles, Set<Material> nouveauxBlocs) {
        return new Reglages(mondes, distance, intervalle, taille, hauteur, animDuree, animMontee, animTours, animTailleFin,
                animEclat, animParticules, animRecompense, menus, versionMin, expirationSecondes, aveugler, sonPage, sonClic,
                sonValidation, sonRefus, messages, nouvelles, nouveauxBlocs);
    }

    Reglages avecMessages(YamlConfiguration nouveaux) {
        return new Reglages(mondes, distance, intervalle, taille, hauteur, animDuree, animMontee, animTours, animTailleFin,
                animEclat, animParticules, animRecompense, menus, versionMin, expirationSecondes, aveugler, sonPage, sonClic,
                sonValidation, sonRefus, nouveaux, couleurs, blocs);
    }
}
