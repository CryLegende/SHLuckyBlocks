package org.Cry_Legende.sHLuckyBlocks;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import io.papermc.paper.persistence.PersistentDataContainerView;
import net.kyori.adventure.text.Component;
import org.Cry_Legende.socle.ConversionObjets;
import org.Cry_Legende.socle.DialogBlindness;
import org.Cry_Legende.socle.Dons;
import org.Cry_Legende.socle.FichierConfig;
import org.Cry_Legende.socle.FichierYaml;
import org.Cry_Legende.socle.NomsJeu;
import org.Cry_Legende.socle.Socle;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;

public final class SHLuckyBlocks extends JavaPlugin {

    static final String BYPASS = "shluckyblocks.bypass";
    /** Identifiant de profil des têtes d'un format plus ancien : 12345678-1234-1234-1234-0000000000XX (XX = couleur). */
    private static final long ANCIEN_PROFIL_HAUT = 0x1234567812341234L;
    private static final List<String> ANCIENNES_COULEURS = List.of("white", "orange", "magenta", "light_blue", "yellow",
            "lime", "pink", "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black", "tinted", "iced");

    /** Fil principal du serveur ; sur DivineMC, isPrimaryThread() répond aussi vrai sur les fils des mondes. */
    private Thread filPrincipal;
    private NamespacedKey cleCouleur;
    private volatile Reglages reglages;
    private volatile Set<String> illisibles = Set.of();
    private Poses poses;
    private Affichage affichage;
    private Butin butin;
    private Scenes scenes;
    private Editeur editeur;
    private Dialogues dialogues;
    private DialogBlindness aveuglement;
    private ConversionObjets conversion;
    /** Écritures des fichiers de couleur par l'éditeur, une à la fois, dans l'ordre des clics. */
    private ExecutorService ecritures;

    private final AtomicLong casses = new AtomicLong();
    private final AtomicLong nanosCasses = new AtomicLong();
    private final Map<String, AtomicLong> sorties = new ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        filPrincipal = Thread.currentThread();
        Socle.demarrer(this);
        PluginManager pm = getServer().getPluginManager();
        cleCouleur = new NamespacedKey(this, "couleur");
        ecritures = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "SHLuckyBlocks-ecritures");
            t.setDaemon(true);
            return t;
        });

        List<String> problemes = new ArrayList<>();
        reglages = lire(null, problemes);
        problemes.forEach(p -> getLogger().severe(p));

        poses = new Poses(this);
        affichage = new Affichage(this, poses);
        butin = new Butin(this);
        scenes = new Scenes(this);
        aveuglement = new DialogBlindness(this, reglages.aveugler());
        dialogues = new Dialogues(this, aveuglement);
        editeur = new Editeur(this);
        conversion = new ConversionObjets(this, Set.of(Material.PLAYER_HEAD), (objet, porteur) -> actuel(objet));
        pm.registerEvents(dialogues, this);
        pm.registerEvents(editeur, this);
        pm.registerEvents(new Ecouteur(this), this);
        pm.registerEvents(butin, this);
        poses.lireCharges();
        affichage.demarrer();
        scenes.demarrer();

        Commande commande = new Commande(this);
        PluginCommand c = Objects.requireNonNull(getCommand("shluckyblocks"));
        c.setExecutor(commande);
        c.setTabCompleter(commande);
        getLogger().info(reglages.couleurs().size() + " couleur(s) chargée(s), " + poses.nombre() + " lucky block(s) posé(s) dans les tronçons chargés.");
        // au premier tick : toutes les commandes des autres plugins sont alors enregistrées
        getServer().getScheduler().runTask(this, this::controlerCommandes);
    }

    @Override
    public void onDisable() {
        if (editeur != null) editeur.fermerTout();
        toutRemettre();
        if (conversion != null) conversion.arreter();
        if (dialogues != null) dialogues.vider();
        if (aveuglement != null) aveuglement.shutdown();
        if (ecritures != null) {
            ecritures.shutdown();
            try {
                if (!ecritures.awaitTermination(5, TimeUnit.SECONDS)) getLogger().warning("Écriture d'un fichier de couleur pas finie à l'arrêt.");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (poses != null && poses.anciensConvertis() > 0) {
            getLogger().info(poses.anciensConvertis() + " lucky block(s) posé(s) d'un format plus ancien repris depuis le démarrage.");
        }
    }

    /** Les scènes et animations en cours s'arrêtent, chacun reçoit tout de suite ce qu'il attendait. Sans effet la deuxième fois. */
    void toutRemettre() {
        if (scenes != null) scenes.arreter();
        if (affichage != null) affichage.arreter();
    }

    // ------------------------------------------------------------------ chargement

    /**
     * Relit config.yml, messages.yml et couleurs/. Un fichier illisible garde sa version précédente.
     *
     * @return les problèmes rencontrés, vide si tout est rechargé
     */
    List<String> recharger() {
        List<String> problemes = new ArrayList<>();
        // les écritures de l'éditeur encore en route finissent d'abord : le rechargement lit les fichiers à jour
        try {
            ecritures.submit(() -> { }).get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            problemes.add("Écriture d'un fichier de couleur pas finie, rechargement fait quand même : " + detail(e));
        }
        reglages = lire(reglages, problemes);
        aveuglement.setEnabled(reglages.aveugler());
        affichage.recharger();
        editeur.rafraichirTout();
        controlerCommandes();
        return problemes;
    }

    private Reglages lire(Reglages avant, List<String> problemes) {
        YamlConfiguration config = fichier("config.yml", avant, problemes);
        YamlConfiguration messages = fichier("messages.yml", avant, problemes);
        if (messages == null) messages = avant != null ? avant.messages() : jar("messages.yml");
        Map<String, Couleur> couleurs = lireCouleurs(avant, problemes);
        Set<Material> blocs = EnumSet.noneOf(Material.class);
        couleurs.values().forEach(c -> blocs.add(c.bloc()));
        if (config == null) {
            if (avant != null) return avant.avecCouleurs(couleurs, Set.copyOf(blocs)).avecMessages(messages);
            config = jar("config.yml");
        }
        Set<String> mondes = new HashSet<>();
        config.getStringList("mondes").forEach(m -> mondes.add(m.strip().toLowerCase(Locale.ROOT)));
        Reglages.Menus menus = new Reglages.Menus(
                materiau(config, "editeur.icone-tirage", Material.PAPER),
                Math.max(1, config.getInt("editeur.lignes-commandes", 6)),
                Math.max(8, config.getInt("editeur.largeur-commande", 48)),
                materiau(config, "editeur.cadre", Material.BLACK_STAINED_GLASS_PANE),
                materiau(config, "editeur.retour", Material.PAPER),
                materiau(config, "editeur.ajouter", Material.LIME_DYE),
                materiau(config, "editeur.page-precedente", Material.ARROW),
                materiau(config, "editeur.page-suivante", Material.ARROW),
                materiau(config, "editeur.poids", Material.GOLD_NUGGET),
                materiau(config, "editeur.modifier", Material.WRITABLE_BOOK),
                materiau(config, "editeur.dupliquer", Material.NAME_TAG),
                materiau(config, "editeur.supprimer", Material.BARRIER));
        return new Reglages(Set.copyOf(mondes),
                Math.max(4, config.getDouble("affichage.distance", 48)),
                Math.max(1, config.getInt("affichage.intervalle", 10)),
                Math.max(0.05, config.getDouble("affichage.taille", 1.2)),
                config.getDouble("affichage.hauteur", 0.5),
                Math.max(1, config.getInt("animation.duree", 16)),
                config.getDouble("animation.montee", 1.0),
                config.getDouble("animation.tours", 1.0),
                Math.max(0.05, config.getDouble("animation.taille-fin", 1.8)),
                Math.max(1, config.getInt("animation.eclat", 3)),
                Math.max(0, config.getInt("animation.particules", 24)),
                Math.max(0, config.getInt("animation.recompense", 16)),
                menus,
                config.getInt("dialogues.version-min", 771),
                Math.max(10, config.getLong("dialogues.expiration", 600)),
                config.getBoolean("dialogues.aveugler-pendant-dialogues", true),
                FichierCouleur.son(config.getConfigurationSection("sons.page"), getLogger(), "config.yml sons.page"),
                FichierCouleur.son(config.getConfigurationSection("sons.clic"), getLogger(), "config.yml sons.clic"),
                FichierCouleur.son(config.getConfigurationSection("sons.validation"), getLogger(), "config.yml sons.validation"),
                FichierCouleur.son(config.getConfigurationSection("sons.refus"), getLogger(), "config.yml sons.refus"),
                new Reglages.ReglesButin(
                        config.getBoolean("butin.au-sol", true),
                        Math.max(0, config.getInt("butin.reserve", 30)),
                        Math.max(0, config.getInt("butin.retour", 90)),
                        Math.max(1, config.getInt("butin.rattrapage", 6)),
                        Math.max(4, config.getDouble("butin.distance", 32))),
                new Reglages.ReglesScenes(
                        poidsScenes(config),
                        Math.max(20, config.getInt("scenes.bombe.duree", 60)),
                        Math.max(3, Math.min(12, config.getInt("scenes.pluie.hauteur", 7))),
                        Math.max(2, config.getInt("scenes.roulette.icones-min", 3)),
                        Math.max(0, config.getDouble("scenes.gros-lot.seuil", 2.0))),
                messages, couleurs, Set.copyOf(blocs));
    }

    /** Poids des mises en scène dans config.yml (scenes.poids), dans l'ordre de {@link Scenes#NOMS}. */
    private Map<String, Integer> poidsScenes(YamlConfiguration config) {
        Map<String, Integer> p = new LinkedHashMap<>();
        for (String nom : Scenes.NOMS) p.put(nom, Math.max(0, config.getInt("scenes.poids." + nom, 0)));
        org.bukkit.configuration.ConfigurationSection s = config.getConfigurationSection("scenes.poids");
        if (s != null) {
            for (String cle : s.getKeys(false)) {
                if (!Scenes.NOMS.contains(cle)) getLogger().warning("config.yml scenes.poids." + cle + " : mise en scène inconnue (" + String.join(", ", Scenes.NOMS) + "), ignorée.");
            }
        }
        return Collections.unmodifiableMap(p);
    }

    private Material materiau(YamlConfiguration config, String chemin, Material defaut) {
        Material m = NomsJeu.materiau(config.getString(chemin), getLogger(), "config.yml " + chemin);
        return m == null || !m.isItem() ? defaut : m;
    }

    /** Un fichier du dossier, complété avec les options nouvelles du jar ; null s'il est illisible. */
    private YamlConfiguration fichier(String nom, Reglages avant, List<String> problemes) {
        try {
            return FichierConfig.charger(this, nom);
        } catch (IOException | InvalidConfigurationException e) {
            problemes.add(nom + " illisible, " + (avant == null ? "celui du jar sert en attendant" : "version précédente gardée") + " : " + detail(e));
            return null;
        }
    }

    private YamlConfiguration jar(String nom) {
        YamlConfiguration y = new YamlConfiguration();
        try (InputStream in = getResource(nom)) {
            if (in != null) y.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().log(Level.SEVERE, nom + " du jar illisible", e);
        }
        return y;
    }

    File dossierCouleurs() {
        return new File(getDataFolder(), "couleurs");
    }

    /** Les couleurs de couleurs/, triées par nom de fichier. Au tout premier démarrage, le dossier reçoit l'exemple. */
    private Map<String, Couleur> lireCouleurs(Reglages avant, List<String> problemes) {
        File dossier = dossierCouleurs();
        if (!dossier.isDirectory() && getResource("couleurs/yellow.yml") != null) saveResource("couleurs/yellow.yml", false);
        File[] fichiers = dossier.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (fichiers == null) fichiers = new File[0];
        Arrays.sort(fichiers);
        Map<String, Couleur> couleurs = new LinkedHashMap<>();
        Set<String> perdues = new HashSet<>();
        for (File f : fichiers) {
            String id = f.getName().substring(0, f.getName().length() - 4).toLowerCase(Locale.ROOT);
            String nom = "couleurs/" + f.getName();
            if (couleurs.containsKey(id)) {
                problemes.add(nom + " : un autre fichier porte déjà ce nom (majuscules mises à part), ignoré.");
                continue;
            }
            try {
                couleurs.put(id, FichierCouleur.lire(id, f.getName(), FichierCouleur.yaml(f), cleCouleur, getLogger(), nom));
            } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
                Couleur ancienne = avant == null ? null : avant.couleurs().get(id);
                problemes.add(nom + " illisible (" + detail(e) + ")" + (ancienne != null ? ", version précédente gardée." : ", couleur pas chargée."));
                if (ancienne != null) couleurs.put(id, ancienne);
                else perdues.add(id);
            }
        }
        illisibles = Set.copyOf(perdues);
        return Collections.unmodifiableMap(couleurs);
    }

    /** Le problème d'un fichier, sans son nom que le message donne déjà. */
    static String detail(Exception e) {
        if (e instanceof FichierYaml.Illisible i) return (i.ligne() > 0 ? "ligne " + i.ligne() + " : " : "") + i.probleme();
        Throwable t = e instanceof InvalidConfigurationException && e.getCause() != null ? e.getCause() : e;
        String m = t.getMessage();
        return m == null || m.isBlank() ? t.getClass().getSimpleName() : m.replace('\n', ' ').strip();
    }

    // ------------------------------------------------------------------ accès

    Reglages reglages() {
        return reglages;
    }

    /** Les couleurs dont le fichier ne se lit pas : leurs blocs posés ne se cassent pas en attendant qu'il soit corrigé. */
    Set<String> illisibles() {
        return illisibles;
    }

    Poses poses() {
        return poses;
    }

    Affichage affichage() {
        return affichage;
    }

    Butin butin() {
        return butin;
    }

    Scenes scenes() {
        return scenes;
    }

    Editeur editeur() {
        return editeur;
    }

    Dialogues dialogues() {
        return dialogues;
    }

    NamespacedKey cleCouleur() {
        return cleCouleur;
    }

    // ------------------------------------------------------------------ objets

    /**
     * Couleur d'un objet lucky block, actuel ou d'un format plus ancien ; null pour tout autre objet. Sortie immédiate
     * pour tout ce qui n'est pas une tête (aucune copie des données de l'objet).
     */
    Couleur couleurDe(ItemStack objet) {
        if (objet == null || objet.getType() != Material.PLAYER_HEAD) return null;
        PersistentDataContainerView donnees = objet.getPersistentDataContainer();
        String id = donnees.get(cleCouleur, PersistentDataType.STRING);
        if (id == null) id = couleurAncienne(objet);
        return id == null ? null : reglages.couleurs().get(id.toLowerCase(Locale.ROOT));
    }

    /** Vrai pour un lucky block, actuel ou ancien, même si sa couleur n'est plus chargée. */
    boolean estLuckyBlock(ItemStack objet) {
        if (objet == null || objet.getType() != Material.PLAYER_HEAD) return false;
        return objet.getPersistentDataContainer().has(cleCouleur) || couleurAncienne(objet) != null;
    }

    /** Couleur d'une tête d'un format plus ancien, d'après l'identifiant de son profil ; null sinon. */
    private static String couleurAncienne(ItemStack objet) {
        ResolvableProfile profil = objet.getData(DataComponentTypes.PROFILE);
        UUID uuid = profil == null ? null : profil.uuid();
        if (uuid == null || uuid.getMostSignificantBits() != ANCIEN_PROFIL_HAUT) return null;
        long bas = uuid.getLeastSignificantBits();
        if (bas >>> 48 != 0x1234L) return null;
        long n = bas & 0xFFFFFFFFFFFFL;
        return n < ANCIENNES_COULEURS.size() ? ANCIENNES_COULEURS.get((int) n) : null;
    }

    /** Objet actuel pour un lucky block (ancien format, ou fichier de couleur changé depuis), null pour le reste. */
    private ItemStack actuel(ItemStack objet) {
        Couleur c = couleurDe(objet);
        return c == null ? null : c.modele();
    }

    /**
     * Donne des lucky blocks. Sur le fil principal, tout de suite : un joueur qui part, un serveur qui s'arrête ou un autre
     * lucky block dont c'est le butin n'attendent pas le tick suivant. D'un autre fil, sur celui du joueur.
     */
    void donner(Player joueur, Couleur couleur, int quantite) {
        if (surFilPrincipal()) {
            Dons.donner(joueur, couleur.objet(quantite));
        } else {
            joueur.getScheduler().run(this, t -> Dons.donner(joueur, couleur.objet(quantite)), () -> getLogger().warning(
                    joueur.getName() + " est parti avant de recevoir " + quantite + " lucky block(s) " + couleur.id() + "."));
        }
    }

    boolean surFilPrincipal() {
        return Thread.currentThread() == filPrincipal;
    }

    // ------------------------------------------------------------------ casse

    /**
     * Un lucky block cassé par un joueur (fil du bloc) : tirage, puis animation et récompense sur le fil principal.
     * Le bloc est déjà retiré.
     */
    void casse(Player joueur, Poses.Pose pose, Couleur couleur, long debut) {
        Tirage tirage = couleur.tirer();
        Affichage.Recompense recompense = null;
        if (tirage != null) {
            sorties.computeIfAbsent(couleur.id() + "/" + tirage.id(), k -> new AtomicLong()).incrementAndGet();
            String nom = joueur.getName();
            List<String> commandes = new ArrayList<>(tirage.commandes().size());
            for (String c : tirage.commandes()) commandes.add(c.replace("{joueur}", nom));
            String ou = couleur.id() + "/" + tirage.id();
            recompense = new Affichage.Recompense(joueur.getUniqueId(), tirage, () -> commandes.forEach(c -> lancer(ou, c)));
        } else {
            getLogger().warning("Lucky block " + couleur.id() + " cassé par " + joueur.getName() + " : aucun tirage avec un poids.");
        }
        // noté tout de suite : un joueur qui part avant le tick suivant reçoit quand même son tirage en partant
        if (recompense != null) affichage.attendre(recompense);
        casses.incrementAndGet();
        nanosCasses.addAndGet(System.nanoTime() - debut);
        Affichage.Recompense r = recompense;
        if (!isEnabled()) {
            // plugin arrêté pendant la casse (rechargement) : le tirage part tout de suite, sans animation
            if (r != null) r.lancer();
            return;
        }
        getServer().getScheduler().runTask(this, () -> affichage.casse(pose, couleur, joueur, r));
    }

    /** Les commandes de cette liste dont le serveur ne connaît pas le nom (un nom qui contient {joueur} ne se juge pas). */
    List<String> commandesInconnues(List<String> commandes) {
        List<String> inconnues = new ArrayList<>();
        for (String commande : commandes) {
            String nom = commande.strip();
            if (nom.startsWith("/")) nom = nom.substring(1);
            int espace = nom.indexOf(' ');
            if (espace >= 0) nom = nom.substring(0, espace);
            if (!nom.isEmpty() && nom.indexOf('{') < 0 && getServer().getCommandMap().getCommand(nom.toLowerCase(Locale.ROOT)) == null) {
                inconnues.add(commande);
            }
        }
        return inconnues;
    }

    /** Une ligne en console quand des tirages portent des commandes inconnues ; rien sinon. */
    private void controlerCommandes() {
        List<String> trouvees = new ArrayList<>();
        for (Couleur couleur : reglages.couleurs().values()) {
            for (Tirage tirage : couleur.tirages()) {
                for (String commande : commandesInconnues(tirage.commandes())) {
                    trouvees.add(couleur.id() + "/" + tirage.id() + " « " + commande + " »");
                }
            }
        }
        if (!trouvees.isEmpty()) {
            getLogger().warning(trouvees.size() + " commande(s) inconnue(s) dans les tirages : "
                    + String.join(", ", trouvees.subList(0, Math.min(10, trouvees.size())))
                    + (trouvees.size() > 10 ? " … et " + (trouvees.size() - 10) + " autre(s)" : ""));
        }
    }

    private void lancer(String ou, String commande) {
        String c = commande.startsWith("/") ? commande.substring(1) : commande;
        if (c.isBlank()) return;
        try {
            if (!getServer().dispatchCommand(getServer().getConsoleSender(), c)) {
                getLogger().warning("Tirage " + ou + ", commande inconnue : " + c);
            }
        } catch (RuntimeException e) {
            getLogger().log(Level.WARNING, "Tirage " + ou + ", commande en erreur : " + c, e);
        }
    }

    long sorties(Couleur c, Tirage t) {
        AtomicLong n = sorties.get(c.id() + "/" + t.id());
        return n == null ? 0 : n.get();
    }

    long sorties(Couleur c) {
        long n = 0;
        for (Tirage t : c.tirages()) n += sorties(c, t);
        return n;
    }

    /** Casses depuis le démarrage et coût moyen de la part du plugin (sans les commandes lancées), en µs. */
    long[] statistiques() {
        long n = casses.get();
        return new long[] {n, n == 0 ? 0 : nanosCasses.get() / n / 1000};
    }

    // ------------------------------------------------------------------ éditeur

    /**
     * Remplace les tirages d'une couleur : en mémoire tout de suite, puis dans son fichier (fil d'écriture). Rend la
     * couleur à jour, ou null si elle n'est plus chargée.
     */
    Couleur changerTirages(String id, List<Tirage> tirages, CommandSender auteur) {
        Reglages r = reglages;
        Couleur avant = r.couleurs().get(id);
        if (avant == null) return null;
        Couleur apres = avant.avecTirages(tirages);
        Map<String, Couleur> couleurs = new LinkedHashMap<>(r.couleurs());
        couleurs.put(id, apres);
        reglages = r.avecCouleurs(Collections.unmodifiableMap(couleurs), r.blocs());
        File fichier = new File(dossierCouleurs(), avant.fichier());
        List<Tirage> copie = List.copyOf(tirages);
        ecritures.execute(() -> {
            try {
                FichierCouleur.ecrireTirages(fichier, copie);
            } catch (IOException | InvalidConfigurationException | RuntimeException e) {
                getLogger().log(Level.WARNING, "Écriture de couleurs/" + id + ".yml impossible", e);
                getServer().getScheduler().runTask(this, () -> message(auteur, "editeur.ecriture-impossible",
                        "{couleur}", id, "{probleme}", detail(e)));
            }
        });
        return apres;
    }

    // ------------------------------------------------------------------ textes

    void jouer(Player joueur, Couleur.Son son) {
        if (son != null) joueur.playSound(joueur, son.son(), SoundCategory.MASTER, son.volume(), son.hauteur());
    }

    /** Envoie le texte d'une clé de messages.yml avec ses valeurs ; un texte vide n'est pas envoyé. */
    void message(CommandSender destinataire, String cle, String... valeurs) {
        String t = brut(cle);
        if (!t.isEmpty()) destinataire.sendMessage(Textes.lire(t, valeurs));
    }

    /** Texte d'une clé de messages.yml dans la barre au-dessus de l'inventaire ; un texte vide n'est pas envoyé. */
    void barre(Player joueur, String cle, String... valeurs) {
        String t = brut(cle);
        if (!t.isEmpty()) joueur.sendActionBar(Textes.lire(t, valeurs));
    }

    /** Texte brut d'une clé ; une clé absente du fichier du serveur prend le texte du jar. */
    String brut(String cle) {
        String texte = reglages.messages().getString(cle);
        return texte == null ? "" : texte;
    }

    List<String> lignes(String cle) {
        return reglages.messages().getStringList(cle);
    }

    /** Texte d'une clé de messages.yml avec ses valeurs, pour un menu ou une fenêtre. */
    Component texte(String cle, String... valeurs) {
        return Textes.lire(brut(cle), valeurs);
    }
}
