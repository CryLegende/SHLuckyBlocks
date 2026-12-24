package org.Cry_Legende.sHLuckyBlocks;

import com.destroystokyo.paper.profile.ProfileProperty;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.Cry_Legende.socle.NomsJeu;
import org.Cry_Legende.socle.FichierYaml;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/** Lecture d'un fichier de couleur, et réécriture de ses tirages par l'éditeur. Options décrites dans config.yml. */
final class FichierCouleur {

    private static final PlainTextComponentSerializer TEXTE = PlainTextComponentSerializer.plainText();
    private static final Pattern EMPREINTE = Pattern.compile("[0-9a-fA-F]{40,64}");

    private FichierCouleur() {
    }

    static String texte(File fichier) throws IOException {
        String texte = Files.readString(fichier.toPath(), StandardCharsets.UTF_8);
        return !texte.isEmpty() && texte.charAt(0) == '﻿' ? texte.substring(1) : texte;
    }

    static YamlConfiguration yaml(File fichier) throws IOException, InvalidConfigurationException {
        String texte = texte(fichier);
        YamlConfiguration y = new YamlConfiguration();
        y.options().parseComments(true);
        try {
            y.loadFromString(texte);
        } catch (InvalidConfigurationException e) {
            FichierYaml.lire(fichier.getName(), texte); // la même erreur, en français et avec sa ligne
            throw e;
        }
        return y;
    }

    // ------------------------------------------------------------------ lecture

    /** Poids le plus grand accepté pour un tirage. */
    static final int POIDS_MAX = 1_000_000_000;

    static Couleur lire(String id, String nomFichier, YamlConfiguration y, NamespacedKey cle, Logger log, String fichier) {
        ConfigurationSection o = y.getConfigurationSection("objet");
        if (o == null) throw new IllegalArgumentException("section objet absente");

        ItemStack objet = ItemStack.of(Material.PLAYER_HEAD);
        Component nom = Textes.lire(o.getString("nom", id));
        objet.setData(DataComponentTypes.ITEM_NAME, nom);
        List<Component> lignes = new ArrayList<>();
        for (String l : o.getStringList("description")) {
            lignes.add(Textes.lire(l).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        }
        if (!lignes.isEmpty()) objet.setData(DataComponentTypes.LORE, ItemLore.lore(lignes));
        String tete = o.getString("tete", "");
        if (!tete.isBlank()) {
            objet.setData(DataComponentTypes.PROFILE, ResolvableProfile.resolvableProfile()
                    .addProperty(new ProfileProperty("textures", texture(tete.strip()))).build());
        }
        String modele = o.getString("modele", "");
        if (!modele.isBlank()) {
            try {
                objet.setData(DataComponentTypes.ITEM_MODEL, Key.key(modele.strip().toLowerCase(Locale.ROOT)));
            } catch (RuntimeException e) {
                log.warning(fichier + " objet.modele : « " + modele + " » n'est pas un identifiant valable, option ignorée.");
            }
        }
        // Ne se porte pas : la tête ne va pas dans la case du casque
        objet.unsetData(DataComponentTypes.EQUIPPABLE);
        objet.editPersistentDataContainer(pdc -> pdc.set(cle, PersistentDataType.STRING, id));

        Material bloc = NomsJeu.materiau(y.getString("bloc", "glass"), log, fichier + " bloc");
        if (bloc == null || !bloc.isBlock() || bloc.isAir()) {
            log.warning(fichier + " bloc : pas un bloc, verre ordinaire utilisé.");
            bloc = Material.GLASS;
        }

        Set<String> mondes = null;
        if (y.isList("mondes")) {
            mondes = new HashSet<>();
            for (String m : y.getStringList("mondes")) mondes.add(m.strip().toLowerCase(Locale.ROOT));
            mondes = Set.copyOf(mondes);
        }

        boolean animation = y.getBoolean("effets.animation", true);
        String nomParticule = y.getString("effets.particule", "flame");
        Particle particule = nomParticule == null || nomParticule.isBlank() ? null
                : NomsJeu.particule(nomParticule, log, fichier + " effets.particule");
        if (particule != null && particule.getDataType() != Void.class) {
            log.warning(fichier + " effets.particule : « " + nomParticule + " » demande des données, particule ignorée.");
            particule = null;
        }
        Couleur.Son son = son(y.getConfigurationSection("effets.son"), log, fichier + " effets.son");
        boolean lumiere = y.getBoolean("effets.lumiere", true);

        java.util.Map<String, Integer> scenes = null;
        ConfigurationSection sc = y.getConfigurationSection("scenes");
        if (sc != null) {
            scenes = new java.util.LinkedHashMap<>();
            for (String nomScene : sc.getKeys(false)) {
                if (!Scenes.NOMS.contains(nomScene)) {
                    log.warning(fichier + " scenes." + nomScene + " : mise en scène inconnue (" + String.join(", ", Scenes.NOMS) + "), ignorée.");
                    continue;
                }
                scenes.put(nomScene, Math.max(0, sc.getInt(nomScene, 0)));
            }
            scenes = java.util.Map.copyOf(scenes);
        }

        List<Tirage> tirages = new ArrayList<>();
        ConfigurationSection t = y.getConfigurationSection("tirages");
        if (t != null) {
            for (String idTirage : t.getKeys(false)) {
                ConfigurationSection s = t.getConfigurationSection(idTirage);
                if (s == null) {
                    log.warning(fichier + " tirages." + idTirage + " : pas une section, tirage ignoré.");
                    continue;
                }
                int poids = s.getInt("poids", 0);
                if (poids < 0) {
                    log.warning(fichier + " tirages." + idTirage + ".poids : négatif, compté 0.");
                    poids = 0;
                } else if (poids > POIDS_MAX) {
                    log.warning(fichier + " tirages." + idTirage + ".poids : plus grand que " + POIDS_MAX + ", ramené à " + POIDS_MAX + ".");
                    poids = POIDS_MAX;
                }
                Material icone = null;
                String nomIcone = s.getString("icone", "");
                if (!nomIcone.isBlank()) {
                    icone = NomsJeu.materiau(nomIcone, log, fichier + " tirages." + idTirage + ".icone");
                    if (icone != null && !icone.isItem()) icone = null;
                }
                tirages.add(new Tirage(idTirage, s.getString("nom", idTirage), poids, icone, s.getStringList("commandes")));
            }
        }
        return Couleur.creer(id, nomFichier, TEXTE.serialize(nom), objet, bloc, mondes, animation, particule, son, lumiere, scenes, tirages);
    }

    static Couleur.Son son(ConfigurationSection s, Logger log, String ou) {
        if (s == null) return null;
        String nom = s.getString("nom", "");
        if (nom == null || nom.isBlank()) return null;
        Sound son = NomsJeu.son(nom, log, ou);
        if (son == null) return null;
        return new Couleur.Son(son, (float) s.getDouble("volume", 1.0), (float) s.getDouble("hauteur", 1.0));
    }

    /** Valeur « textures » d'une tête : empreinte de la texture, adresse de la texture ou valeur déjà encodée. */
    static String texture(String tete) {
        String adresse = null;
        if (EMPREINTE.matcher(tete).matches()) adresse = "http://textures.minecraft.net/texture/" + tete.toLowerCase(Locale.ROOT);
        else if (tete.startsWith("http://") || tete.startsWith("https://")) adresse = tete;
        if (adresse == null) return tete;
        String json = "{\"textures\":{\"SKIN\":{\"url\":\"" + adresse + "\"}}}";
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------ écriture

    /**
     * Réécrit la section tirages du fichier avec ces tirages, dans cet ordre. Le reste du fichier, les commentaires et
     * les options d'un tirage que l'éditeur ne touche pas (icone…) restent. Écrit à côté puis remplace le fichier d'un
     * coup : un arrêt pendant l'écriture laisse l'ancien fichier entier.
     */
    static void ecrireTirages(File fichier, List<Tirage> tirages) throws IOException, InvalidConfigurationException {
        YamlConfiguration avant = yaml(fichier);
        YamlConfiguration y = yaml(fichier);
        y.set("tirages", null);
        ConfigurationSection section = y.createSection("tirages");
        y.setComments("tirages", avant.getComments("tirages"));
        y.setInlineComments("tirages", avant.getInlineComments("tirages"));
        ConfigurationSection anciens = avant.getConfigurationSection("tirages");
        for (Tirage t : tirages) {
            ConfigurationSection s = section.createSection(t.id());
            ConfigurationSection ancien = anciens == null ? null : anciens.getConfigurationSection(t.id());
            if (ancien != null) {
                section.setComments(t.id(), anciens.getComments(t.id()));
                for (String cle : ancien.getKeys(true)) {
                    if (ancien.isConfigurationSection(cle)) s.createSection(cle);
                    else s.set(cle, ancien.get(cle));
                    s.setComments(cle, ancien.getComments(cle));
                    s.setInlineComments(cle, ancien.getInlineComments(cle));
                }
            }
            s.set("nom", t.nom());
            s.set("poids", t.poids());
            if (t.icone() != null && !s.isString("icone")) s.set("icone", t.icone().getKey().getKey());
            s.set("commandes", new ArrayList<>(t.commandes()));
        }
        // une commande longue reste sur sa ligne (sans largeur, le texte serait replié à 80 colonnes)
        y.options().width(4096);
        String texte = y.saveToString();
        Path cible = fichier.toPath();
        Path temporaire = cible.resolveSibling(fichier.getName() + ".ecriture");
        Files.writeString(temporaire, texte, StandardCharsets.UTF_8);
        try {
            Files.move(temporaire, cible, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.deleteIfExists(temporaire);
            throw e;
        }
    }
}
