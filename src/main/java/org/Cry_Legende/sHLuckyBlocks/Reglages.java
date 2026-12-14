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
                ReglesButin butin, ReglesScenes scenes,
                YamlConfiguration messages, Map<String, Couleur> couleurs, Set<Material> blocs) {

    /**
     * Butin posé au sol.
     *
     * @param reserve    secondes où seul celui qui a cassé peut le ramasser
     * @param retour     secondes au bout desquelles ce qui reste au sol rejoint le joueur (0 : jamais)
     * @param rattrapage blocs sous le lucky block à partir desquels un objet qui tombe est rattrapé
     * @param distance   au-delà de cette distance au lucky block, le joueur reçoit tout dans son inventaire
     */
    record ReglesButin(boolean auSol, int reserve, int retour, int rattrapage, double distance) {
    }

    /**
     * Mises en scène de la casse.
     *
     * @param poids            poids par défaut de chaque mise en scène (une couleur peut les remplacer)
     * @param rouletteMinIcones icônes de tirages différentes qu'il faut à une couleur pour la roulette
     * @param jackpotSeuil      un tirage dont la chance est à ce pourcentage ou moins est un gros lot (feu d'artifice)
     */
    record ReglesScenes(Map<String, Integer> poids, int bombeDuree, int pluieHauteur, int rouletteMinIcones,
                        double jackpotSeuil) {
    }

    /** Objets et textes de l'éditeur. */
    record Menus(Material iconeTirage, int lignesCommandes, int largeurCommande, Material cadre, Material retour,
                 Material ajouter, Material pagePrecedente, Material pageSuivante, Material poids, Material modifier,
                 Material dupliquer, Material supprimer) {
    }

    Reglages avecCouleurs(Map<String, Couleur> nouvelles, Set<Material> nouveauxBlocs) {
        return new Reglages(mondes, distance, intervalle, taille, hauteur, animDuree, animMontee, animTours, animTailleFin,
                animEclat, animParticules, animRecompense, menus, versionMin, expirationSecondes, aveugler, sonPage, sonClic,
                sonValidation, sonRefus, butin, scenes, messages, nouvelles, nouveauxBlocs);
    }

    Reglages avecMessages(YamlConfiguration nouveaux) {
        return new Reglages(mondes, distance, intervalle, taille, hauteur, animDuree, animMontee, animTours, animTailleFin,
                animEclat, animParticules, animRecompense, menus, versionMin, expirationSecondes, aveugler, sonPage, sonClic,
                sonValidation, sonRefus, butin, scenes, nouveaux, couleurs, blocs);
    }
}
