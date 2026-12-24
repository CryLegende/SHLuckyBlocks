<div align="center">

<img src="assets/logo.png" alt="SkyHand" width="140">

# SHLuckyBlocks

*Lucky blocks de couleur : posé puis cassé, chacun tire une récompense dans la table de sa couleur, réglable en jeu par le staff.*

<img src="https://img.shields.io/badge/Paper-26.4-f2a900?style=for-the-badge" alt="Paper 26.4"> <img src="https://img.shields.io/badge/Java-25-e76f00?style=for-the-badge" alt="Java 25"> <img src="https://img.shields.io/badge/SkyHand-Opale-3aa655?style=for-the-badge" alt="SkyHand Opale">

</div>

---

## Présentation

Un lucky block est une tête de couleur. Le joueur la pose sur son île : elle devient un bloc de verre de sa couleur, la tête flottant au milieu. Quand il le casse, la tête monte en tournant, grossit puis éclate dans des flammes, et un tirage est fait dans la table de la couleur : ses commandes partent par la console. Le butin ne va pas dans l'inventaire : il jaillit du lucky block et tombe au sol, selon une mise en scène tirée au sort (éclat, fontaine, pluie, bombe, roulette). Chaque couleur est un fichier de `couleurs/`, son identifiant est le nom du fichier.

Utilisé sur : **Opale**.

## Un lucky block

- **Objet** : tête à texture, nom et description en codes de couleur (`&e`, `&#RRVVBB`) ou en balises MiniMessage (`<yellow>`), modèle d'un pack de ressources. Il ne se porte pas sur la tête, un distributeur ne le pose pas.
- **Bloc posé** : le verre de sa couleur ; la tête au milieu n'existe que chez les joueurs proches (présentoir envoyé par paquets, éclairé même dans le noir). Le serveur ne garde aucune entité : le lucky block est noté dans les données du tronçon, rien n'est à nettoyer après un arrêt. Un piston ne le déplace pas, une explosion ou une entité ne le détruit pas.
- **Mondes** : il ne se pose et ne se casse que dans les mondes de sa couleur (par défaut ceux de `config.yml`) ; `shluckyblocks.bypass` passe outre.
- **Casse** : par le chemin du jeu (effets de casse vus de tous, outil usé), rien ne tombe ; animation par paquets vue des joueurs proches ; le tirage est remis à la fin de l'animation, ou tout de suite si le joueur s'en va ou si le serveur s'arrête.
- **Butin au sol** : les objets que les commandes du tirage donnent (`give`, bons, clés, lucky blocks…) sont repris de l'inventaire dans le même tick, avec ce qui est tombé aux pieds du joueur faute de place, et posés au sol par la mise en scène. Une case de l'inventaire qui a changé autrement n'est jamais touchée. Ce qui n'est pas un objet (argent, XP, effets, monstres) ne change pas. Le butin au sol est réservé à celui qui a cassé (`butin.reserve`, 30 s), ne brûle pas, ne saute pas, n'est jamais ramassé par un monstre, ne disparaît pas, est rattrapé s'il tombe de l'île (rendu au joueur) et rejoint le joueur au bout de `butin.retour` (90 s). Joueur déconnecté, dans un autre monde ou loin (`butin.distance`) quand le butin sort : tout arrive dans son inventaire.
- **Mises en scène** : une par casse, tirée selon les poids de `scenes.poids` (une couleur peut avoir les siens, section `scenes` de son fichier). Elles montrent le tirage déjà fait sans rien y changer :
  - `eclat` : le butin jaillit d'un coup ;
  - `fontaine` : le butin monte haut, un objet après l'autre, et retombe autour ;
  - `pluie` : le butin tombe du ciel autour du lucky block (au-dessus d'un sol, sous le plafond) ;
  - `bombe` : une TNT clignote avec un compte à rebours, puis explose sans dégât ni bloc cassé, la vue tremble et le butin est projeté plus loin ;
  - `roulette` : les icônes des tirages de la couleur défilent au-dessus du bloc, ralentissent et s'arrêtent sur le tirage sorti (couleurs avec au moins 3 icônes différentes).

  Un tirage dont la chance est de 2 % ou moins (`scenes.gros-lot.seuil`) est un gros lot : feu d'artifice, fanfare et butin qui brille. TNT, roulette et compte à rebours sont des présentoirs envoyés par paquets aux joueurs proches.
- **Tirages** : chacun a un nom pour le staff, un poids (pourcentage = poids ÷ somme des poids, 0 = mis de côté) et des commandes avec `{joueur}`.
- Un lucky block déjà donné suit le fichier de sa couleur : nom, description ou tête changés, les objets en jeu deviennent l'objet actuel à la prochaine occasion (connexion, coffre ouvert, inventaire fermé, toutes les 30 secondes). Les lucky blocks d'un format plus ancien (objets et blocs posés) sont repris de la même façon.

## Éditeur en jeu

`/shluckyblocks editor` ouvre le menu des couleurs, puis le sous-menu d'une couleur avec ses tirages et leur pourcentage :

- clic gauche / clic droit sur un tirage : poids +1 / -1, les pourcentages de toute la couleur sont recalculés tout de suite ;
- maj + clic : fiche du tirage (poids ±1 ou ±10, poids tapé dans un dialogue avec la touche Jeter, modifier nom, poids et commandes dans un dialogue avec un champ de plusieurs lignes, dupliquer, supprimer après confirmation) ;
- « Ajouter un tirage » : nom, poids et commandes dans un dialogue.

Chaque changement sert aux casses suivantes tout de suite et réécrit le fichier de la couleur d'un coup, en gardant le reste du fichier tel quel ; le fichier reste modifiable à la main (puis `/shluckyblocks reload`).

### Commande inconnue

À la validation d'un tirage, une commande dont le serveur ne connaît pas le nom est signalée dans une fenêtre : « Corriger » rouvre le tirage, « Enregistrer quand même » la garde (le plugin qui la porte peut être absent). Au démarrage et au rechargement, une ligne de la console liste les tirages qui en portent.

## Dépendances

- Requise : `packetevents` (têtes et animation envoyées par paquets).
- Optionnelle : `ViaVersion` (les clients trop anciens pour les dialogues sont prévenus).
- Ordre d'arrêt : les plugins dont un tirage lance une commande sont déclarés dans `plugin.yml` (`softdepend`). Ils démarrent avant SHLuckyBlocks et s'arrêtent après lui ; un nouveau plugin utilisé par un tirage s'y ajoute, sauf SHCrates, qui démarre après.

## Commandes

| Commande | Alias | Description | Permission |
|---|---|---|---|
| `/shluckyblocks give <joueur> <couleur> [quantité]` | `/luckyblock` | Donne des lucky blocks (couleur sans tenir compte des majuscules). Marche depuis la console. | `shluckyblocks.admin.give` |
| `/shluckyblocks list [couleur]` | `/luckyblock` | Couleurs, tirages, casses depuis le démarrage et coût d'une casse ; avec une couleur, chaque tirage avec son pourcentage et ses sorties, et le poids de chaque mise en scène (jouées depuis le démarrage). | `shluckyblocks.admin.list` |
| `/shluckyblocks editor [couleur]` | `/luckyblock` | Éditeur des tirages. | `shluckyblocks.admin.editor` |
| `/shluckyblocks reload` | `/luckyblock` | Relit `config.yml`, `messages.yml` et `couleurs/`. Un fichier illisible garde sa version précédente et le message donne le fichier et l'erreur. | `shluckyblocks.admin.reload` |

Sans argument, la commande rappelle les sous-commandes que l'on a le droit d'utiliser.

## Permissions

| Permission | Description | Par défaut |
|---|---|---|
| `shluckyblocks.admin` | Toute l'administration (parent des quatre permissions suivantes). | `op` |
| `shluckyblocks.admin.give` | `/shluckyblocks give`. | `op` |
| `shluckyblocks.admin.list` | `/shluckyblocks list`. | `op` |
| `shluckyblocks.admin.editor` | `/shluckyblocks editor`. | `op` |
| `shluckyblocks.admin.reload` | `/shluckyblocks reload`. | `op` |
| `shluckyblocks.bypass` | Poser et casser un lucky block dans tous les mondes. | `op` |

Poser et casser un lucky block ne demande aucune permission.

## Configuration

Fichiers par défaut, avec des valeurs d'exemple. Cliquez sur un fichier pour l'ouvrir :

<pre>
plugins/SHLuckyBlocks/
├── <a href="src/main/resources/config.yml">config.yml</a>       mondes, tête posée, animation, butin au sol, mises en scène, éditeur, dialogues, sons (en-tête : tout le format d'une couleur)
├── <a href="src/main/resources/messages.yml">messages.yml</a>     messages et textes de l'éditeur
└── couleurs/
    └── <a href="src/main/resources/couleurs/yellow.yml">yellow.yml</a>   une couleur : objet, bloc, effets, mises en scène, tirages
</pre>

## Compilation

Java 25 et Maven :

```bash
mvn clean package
```

Le pom parent et les classes communes viennent de [SHSocle](https://github.com/CryLegende/SHSocle) : `mvn install` dans son dossier avant la première compilation.

Le jar est généré dans `target/`.

---

<div align="center">

<sub>Développé par <b>Cry_Legende</b> pour le serveur <b>SkyHand</b> · Tous droits réservés</sub>

</div>
