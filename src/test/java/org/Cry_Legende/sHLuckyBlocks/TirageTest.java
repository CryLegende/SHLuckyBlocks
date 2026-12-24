package org.Cry_Legende.sHLuckyBlocks;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tirage selon les poids, noms de tirage et places des lucky blocks posés. */
class TirageTest {

    private static Tirage tirage(String id, int poids) {
        return new Tirage(id, id, poids, null, List.of("say " + id));
    }

    private static Couleur couleur(Tirage... tirages) {
        return Couleur.creer("jaune", "jaune.yml", "Jaune", null, Material.GLASS, null, true, null, null, true, null, List.of(tirages));
    }

    @Test
    void lesPoidsSontRespectes() {
        Couleur c = couleur(tirage("a", 1), tirage("jamais", 0), tirage("b", 3));
        Map<String, Integer> sorties = new HashMap<>();
        for (int i = 0; i < 100_000; i++) sorties.merge(c.tirer().id(), 1, Integer::sum);
        assertEquals(Set.of("a", "b"), sorties.keySet());
        assertEquals(0.25, sorties.get("a") / 100_000.0, 0.01);
        assertEquals("25", c.pourcentage(1));
        assertEquals("0", c.pourcentage(0));
    }

    @Test
    void sansPoidsRienNeSort() {
        assertNull(couleur().tirer());
        assertNull(couleur(tirage("a", 0)).tirer());
    }

    @Test
    void lesTresGrandsPoidsNeDebordentPas() {
        Couleur c = couleur(tirage("a", FichierCouleur.POIDS_MAX), tirage("b", FichierCouleur.POIDS_MAX), tirage("c", FichierCouleur.POIDS_MAX));
        assertEquals(3L * FichierCouleur.POIDS_MAX, c.total());
        Set<String> sortis = new HashSet<>();
        for (int i = 0; i < 1000; i++) sortis.add(c.tirer().id());
        assertEquals(Set.of("a", "b", "c"), sortis);
    }

    @Test
    void identifiantTireDuNom() {
        assertEquals("trois-pommes-dorees", Editeur.slug(" Trois pommes dorées ! "));
        assertEquals("tirage", Editeur.slug("???"));
    }

    /** Deux blocs différents n'ont jamais la même clé, jusqu'aux bords du monde. */
    @Test
    void chaqueBlocASaCle() {
        int[] bords = {-29_999_984, -1025, -1, 0, 1, 15, 16, 1024, 29_999_983};
        int[] hauteurs = {-64, -1, 0, 1, 255, 319, 511};
        Set<Long> cles = new HashSet<>();
        for (int x : bords) for (int z : bords) for (int y : hauteurs) cles.add(Poses.cle(x, y, z));
        assertEquals(bords.length * bords.length * hauteurs.length, cles.size());
    }

    /** Le fichier d'une couleur ne se lit pas : ses blocs posés restent des lucky blocks, donc protégés. Couleur retirée : un simple verre. */
    @Test
    void unBlocDontLeFichierNeSeLitPasCompte() {
        Couleur jaune = couleur();
        assertTrue(Poses.compte(jaune, Material.GLASS, false));
        assertFalse(Poses.compte(jaune, Material.STONE, false));
        assertTrue(Poses.compte(null, Material.GLASS, true));
        assertFalse(Poses.compte(null, Material.GLASS, false));
    }
}
