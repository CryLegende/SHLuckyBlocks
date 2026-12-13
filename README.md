<div align="center">

<img src="assets/logo.png" alt="SkyHand" width="140">

# SHLuckyBlocks

*Lucky blocks de couleur : posé puis cassé, chacun tire une récompense dans la table de sa couleur, réglable en jeu par le staff.*

<img src="https://img.shields.io/badge/Paper-26.3-f2a900?style=for-the-badge" alt="Paper 26.3"> <img src="https://img.shields.io/badge/Java-25-e76f00?style=for-the-badge" alt="Java 25"> <img src="https://img.shields.io/badge/SkyHand-Opale-3aa655?style=for-the-badge" alt="SkyHand Opale">

</div>

---

## Présentation

Un lucky block est une tête de couleur. Le joueur la pose sur son île : elle devient un bloc de verre de sa couleur, la tête flottant au milieu. Quand il le casse, la tête monte en tournant, grossit puis éclate dans des flammes, et un tirage est fait dans la table de la couleur : ses commandes partent par la console. Chaque couleur est un fichier de `couleurs/`, son identifiant est le nom du fichier.

Prévu pour : **Opale** (pas encore installé).

## Un lucky block

- **Objet** : tête à texture, nom et description en MiniMessage, modèle d'un pack de ressources. Il ne se porte pas sur la tête, un distributeur ne le pose pas.
- **Bloc posé** : le verre de sa couleur ; la tête au milieu n'existe que chez les joueurs proches (présentoir envoyé par paquets, éclairé même dans le noir). Le serveur ne garde aucune entité : le lucky block est noté dans les données du tronçon, rien n'est à nettoyer après un arrêt. Un piston ne le déplace pas, une explosion ou une entité ne le détruit pas.
- **Mondes** : il ne se pose et ne se casse que dans les mondes de sa couleur (par défaut ceux de `config.yml`) ; `shluckyblocks.bypass` passe outre.
- **Casse** : par le chemin du jeu (effets de casse vus de tous, outil usé), rien ne tombe ; animation par paquets vue des joueurs proches ; le tirage est remis à la fin de l'animation, ou tout de suite si le joueur s'en va.
- **Tirages** : chacun a un nom pour le staff, un poids (pourcentage = poids ÷ somme des poids, 0 = mis de côté) et des commandes avec `{joueur}`.
- Un lucky block déjà donné suit le fichier de sa couleur : nom, description ou tête changés, les objets en jeu deviennent l'objet actuel à la prochaine occasion (connexion, coffre ouvert, inventaire fermé, toutes les 30 secondes). Les lucky blocks d'un format plus ancien (objets et blocs posés) sont repris de la même façon.

## Éditeur en jeu

`/shluckyblocks editor` ouvre le menu des couleurs, puis le sous-menu d'une couleur avec ses tirages et leur pourcentage :

- clic gauche / clic droit sur un tirage : poids +1 / -1, les pourcentages de toute la couleur sont recalculés tout de suite ;
- maj + clic : fiche du tirage (poids ±1 ou ±10, poids tapé dans un dialogue avec la touche Jeter, modifier nom, poids et commandes dans un dialogue avec un champ de plusieurs lignes, dupliquer, supprimer après confirmation) ;
- « Ajouter un tirage » : nom, poids et commandes dans un dialogue.

Chaque changement sert aux casses suivantes tout de suite et réécrit le fichier de la couleur d'un coup, en gardant le reste du fichier tel quel ; le fichier reste modifiable à la main (puis `/shluckyblocks reload`).

## Dépendances

- Requise : `packetevents` (têtes et animation envoyées par paquets).
- Optionnelle : `ViaVersion` (les clients trop anciens pour les dialogues sont prévenus).

## Commandes

| Commande | Alias | Description | Permission |
|---|---|---|---|
| `/shluckyblocks give <joueur> <couleur> [quantité]` | `/luckyblock` | Donne des lucky blocks (couleur sans tenir compte des majuscules). Marche depuis la console. | `shluckyblocks.admin.give` |
| `/shluckyblocks list [couleur]` | `/luckyblock` | Couleurs, tirages, casses depuis le démarrage et coût d'une casse ; avec une couleur, chaque tirage avec son pourcentage et ses sorties. | `shluckyblocks.admin.list` |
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
├── <a href="src/main/resources/config.yml">config.yml</a>       mondes, tête posée, animation, éditeur, dialogues, sons (en-tête : tout le format d'une couleur)
├── <a href="src/main/resources/messages.yml">messages.yml</a>     messages et textes de l'éditeur
└── couleurs/
    └── <a href="src/main/resources/couleurs/yellow.yml">yellow.yml</a>   une couleur : objet, bloc, effets, tirages
</pre>

## Compilation

Java 25 et Maven :

```bash
mvn clean package
```

Le jar est généré dans `target/`.

---

<div align="center">

<sub>Développé par <b>Cry_Legende</b> pour le serveur <b>SkyHand</b> · Tous droits réservés</sub>

</div>
