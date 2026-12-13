package org.Cry_Legende.sHLuckyBlocks;

import org.bukkit.Material;

import java.util.List;

/**
 * Un tirage d'une couleur : ses commandes partent par la console quand il sort.
 *
 * @param id    clé du tirage dans le fichier
 * @param nom   nom pour le staff
 * @param icone objet montré dans l'éditeur, null : celui de config.yml
 */
record Tirage(String id, String nom, int poids, Material icone, List<String> commandes) {

    Tirage {
        commandes = List.copyOf(commandes);
    }

    Tirage avecPoids(int nouveau) {
        return new Tirage(id, nom, nouveau, icone, commandes);
    }
}
