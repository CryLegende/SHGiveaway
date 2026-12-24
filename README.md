<div align="center">

<img src="assets/logo.png" alt="SkyHand" width="140">

# SHGiveaway

*Giveaways planifiés ou répétés chaque semaine : participation automatique à la connexion et tirage à date fixe.*

<img src="https://img.shields.io/badge/Paper-26.4-f2a900?style=for-the-badge" alt="Paper 26.4"> <img src="https://img.shields.io/badge/Java-25-e76f00?style=for-the-badge" alt="Java 25"> <img src="https://img.shields.io/badge/SkyHand-Opale-3aa655?style=for-the-badge" alt="SkyHand Opale">

</div>

---

## Présentation

Un giveaway a un lot, un nombre de gagnants et une date de tirage. Les joueurs qui remplissent ses conditions y participent dès qu'ils se connectent, et lisent le nombre de participants et le temps qu'il reste. Le staff le crée en jeu dans une fenêtre, ou l'écrit dans un fichier. Il peut repartir seul chaque semaine.

Utilisé sur : **Opale**.

## Dépendances

- Obligatoires : `Vault`
- Optionnelles : `SHLogs` (journal), `PlaceholderAPI` (savoir qu'un joueur est occupé), `ViaVersion` (version du client, pour la fenêtre de création)

## Commandes

Racine d'administration `/shgiveaway` (aucun alias). Chaque sous-commande a sa permission `shgiveaway.admin.<sous-commande>` ; `shgiveaway.admin` les donne toutes, sauf `create`. Elles marchent aussi depuis la console, sauf `create`.

| Commande | Alias | Description | Permission |
|---|---|---|---|
| `/shgiveaway create` | — | Ouvre la fenêtre qui crée un giveaway. | `shgiveaway.admin.create` |
| `/shgiveaway stop <id>` | — | Arrête un giveaway créé en jeu, sans tirage. | `shgiveaway.admin.stop` |
| `/shgiveaway reload` | — | Recharge `config.yml`, `messages.yml` et `giveaways.yml` ; un fichier invalide annule le rechargement ; `data.yml` n'est pas relu. | `shgiveaway.admin.reload` |
| `/shgiveaway draw <id>` | — | Tire au sort le giveaway tout de suite. | `shgiveaway.admin.draw` |
| `/shgiveaway status <id>` | — | État d'un giveaway. | `shgiveaway.admin.status` |
| `/shgiveaway active` | — | Giveaways actifs. | `shgiveaway.admin.active` |
| `/shgiveaway history [page]` | — | Derniers tirages. | `shgiveaway.admin.history` |
| `/shgiveaway participants <id> [page]` | — | Participants. | `shgiveaway.admin.participants` |
| `/shgiveaway check <id> <joueur\|uuid>` | — | Dit pourquoi un joueur participe ou non, condition par condition. | `shgiveaway.admin.check` |
| `/shgiveaway add <id> <joueur\|uuid>` | — | Inscrit un joueur. | `shgiveaway.admin.add` |
| `/shgiveaway remove <id> <joueur\|uuid>` | — | Désinscrit un joueur. | `shgiveaway.admin.remove` |
| `/shgiveaway blacklist add\|remove <id> <joueur\|uuid>` | — | Exclut un joueur d'un giveaway, ou le réintègre. | `shgiveaway.admin.blacklist` |
| `/shgiveaway blacklist list <id> [page]` | — | Liste les joueurs exclus d'un giveaway. | `shgiveaway.admin.blacklist` |
| `/shgiveaway pending [page]` | — | Récompenses de gagnants pas encore données (joueur, giveaway, nombre). | `shgiveaway.admin.pending` |

Les pseudos tapés sont reconnus sans tenir compte des majuscules (joueur connecté, ou déjà venu).

## Permissions

| Permission | Description | Par défaut |
|---|---|---|
| `shgiveaway.admin` | Toutes les commandes d'administration sauf `create` (parent des autres). | `op` |
| `shgiveaway.admin.create` | Créer un giveaway dont le lot est l'objet tenu en main, ou que le staff remet lui-même. | `op` |
| `shgiveaway.admin.create.commands` | Donner aussi des commandes de la console comme lot. Qui l'a peut tout lancer depuis la console : à réserver aux administrateurs. | `op` |
| `shgiveaway.admin.stop` | Arrêter un giveaway créé en jeu. | `false` |
| `shgiveaway.admin.reload` | Recharger `config.yml`, `messages.yml` et `giveaways.yml`. | `false` |
| `shgiveaway.admin.draw` | Tirer un giveaway tout de suite. | `false` |
| `shgiveaway.admin.status` | Voir l'état d'un giveaway. | `false` |
| `shgiveaway.admin.active` | Lister les giveaways actifs. | `false` |
| `shgiveaway.admin.history` | Voir les derniers tirages. | `false` |
| `shgiveaway.admin.participants` | Lister les participants d'un giveaway. | `false` |
| `shgiveaway.admin.check` | Voir pourquoi un joueur participe ou non. | `false` |
| `shgiveaway.admin.add` | Inscrire un joueur à un giveaway. | `false` |
| `shgiveaway.admin.remove` | Désinscrire un joueur d'un giveaway. | `false` |
| `shgiveaway.admin.blacklist` | Gérer les joueurs exclus d'un giveaway. | `false` |
| `shgiveaway.admin.pending` | Voir les récompenses de gagnants pas encore données. | `false` |

## Configuration

Fichiers par défaut, avec des valeurs d'exemple. Cliquez sur un fichier pour l'ouvrir :

<pre>
plugins/SHGiveaway/
├── <a href="src/main/resources/config.yml">config.yml</a>
└── <a href="src/main/resources/messages.yml">messages.yml</a>
</pre>

Le plugin écrit lui-même deux autres fichiers : `giveaways.yml` (giveaways créés en jeu, avec les mêmes options que dans `config.yml`) et `data.yml` (participants, gagnants, lots en attente, historique). Un giveaway créé en jeu quitte `giveaways.yml` 30 jours après sa fin, quand tous ses lots sont remis.

Les gagnants (tirage et remise) sont écrits dans le fichier `gagnants` du dossier `SHGiveaway` de SHLogs (`plugins/SHLogs/`), les créations et les arrêts dans le fichier `giveaways`. Sans SHLogs, les lignes passent dans la console.

## Créer en jeu

`/shgiveaway create` ouvre une fenêtre : nom du lot, ce que reçoit chaque gagnant (des commandes, une copie de l'objet tenu en main, ou un lot remis par le staff), date du tirage, nombre de gagnants, répétition. La date s'écrit comme on la dit : `26/12 20:30`, `samedi 20h30`, `demain 21h`, `26 décembre à 20h`, `dans 3 jours`. Une saisie qui peut vouloir dire deux choses, ou déjà passée, est refusée avec la raison, et rien de ce qui est tapé n'est perdu. Un aperçu montre ensuite le message des joueurs, la date en toutes lettres et le lot, avant de lancer.

Les conditions pour participer d'un giveaway créé en jeu viennent de la section `creation` de `config.yml`.

## Répétition

Avec `repeat: weekly`, un nouveau tour commence après chaque tirage : même jour et même heure la semaine suivante, à l'horloge de `settings.timezone` (l'heure d'été n'y change rien). `repeat-until` donne le dernier jour possible. Un tirage manqué pendant un arrêt du serveur a lieu une seule fois, quelques minutes après le démarrage. Repasser à `repeat: none` fait du tour en cours le dernier.

Un tirage unique se rejoue avec un nouveau tour : `round-key` (par défaut la valeur de `draw-at`) remet participants et état « tiré » à zéro quand il change.

## Tirage et récompenses

Les gagnants, leurs lots et l'historique sont écrits dans `data.yml` avant tout affichage. Le défilement de pseudos (section `draw-animation`), l'annonce et la remise viennent après et n'y changent rien : un arrêt au milieu ne refait pas le tirage. Seuls les participants connectés et libres voient le défilement ; le chat annonce les gagnants à tout le monde.

Un lot est retiré de la file avant d'être donné : il n'est donné qu'une fois. Il attend tant que son gagnant est absent, mort ou occupé (`settings.free-when`). Une commande de récompense qui ne fait rien est signalée dans la console.

## Compte trop récent

Un joueur à qui il manque du temps de jeu ou de l'ancienneté lit une fois par tour que son compte est trop récent, sans ce qui lui manque ni ce qui est exigé. Le staff a la vraie raison avec `/shgiveaway check`.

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
