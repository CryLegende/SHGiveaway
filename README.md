<div align="center">

<img src="assets/logo.png" alt="SkyHand" width="140">

# SHGiveaway

*Giveaways planifiés : participation automatique à la connexion et tirage à date fixe.*

<img src="https://img.shields.io/badge/Paper-26.3-f2a900?style=for-the-badge" alt="Paper 26.3"> <img src="https://img.shields.io/badge/Java-25-e76f00?style=for-the-badge" alt="Java 25"> <img src="https://img.shields.io/badge/SkyHand-Opale-3aa655?style=for-the-badge" alt="SkyHand Opale">

</div>

---

## Présentation

Giveaways planifiés : participation automatique à la connexion et tirage à date fixe.

Utilisé sur : **Opale**.

## Dépendances

- Obligatoires : `Vault`
- Optionnelles : `SHLogs`, `SHNetwork` (plusieurs serveurs de jeu, voir plus bas)

## Commandes

Racine d'administration `/shgiveaway` (aucun alias). Chaque sous-commande a sa permission `shgiveaway.admin.<sous-commande>` ; `shgiveaway.admin` les donne toutes. Elles marchent aussi depuis la console.

| Commande | Alias | Description | Permission |
|---|---|---|---|
| `/shgiveaway reload` | — | Recharge `config.yml` et `messages.yml` (le bloc `reseau` demande un redémarrage) ; un fichier invalide annule le rechargement ; `data.yml` n'est pas relu. | `shgiveaway.admin.reload` |
| `/shgiveaway draw <id>` | — | Tire au sort le giveaway tout de suite. | `shgiveaway.admin.draw` |
| `/shgiveaway status <id>` | — | État d'un giveaway. | `shgiveaway.admin.status` |
| `/shgiveaway active` | — | Giveaways actifs. | `shgiveaway.admin.active` |
| `/shgiveaway history [page]` | — | Derniers tirages. | `shgiveaway.admin.history` |
| `/shgiveaway participants <id> [page]` | — | Participants. | `shgiveaway.admin.participants` |
| `/shgiveaway add <id> <joueur\|uuid>` | — | Inscrit un joueur. | `shgiveaway.admin.add` |
| `/shgiveaway remove <id> <joueur\|uuid>` | — | Désinscrit un joueur. | `shgiveaway.admin.remove` |
| `/shgiveaway blacklist add\|remove <id> <joueur\|uuid>` | — | Exclut un joueur d'un giveaway, ou le réintègre. | `shgiveaway.admin.blacklist` |
| `/shgiveaway blacklist list <id> [page]` | — | Liste les joueurs exclus d'un giveaway. | `shgiveaway.admin.blacklist` |
| `/shgiveaway import` | — | Reprend `data.yml` dans la base partagée (mode réseau). | `shgiveaway.admin.import` |
| `/shgiveaway pending [page]` | — | Récompenses de gagnants pas encore données (joueur, giveaway, nombre). | `shgiveaway.admin.pending` |

## Permissions

| Permission | Description | Par défaut |
|---|---|---|
| `shgiveaway.admin` | Toutes les commandes d'administration (parent des suivantes). | `op` |
| `shgiveaway.admin.reload` | Recharger `config.yml` et `messages.yml`. | `false` |
| `shgiveaway.admin.draw` | Tirer un giveaway tout de suite. | `false` |
| `shgiveaway.admin.status` | Voir l'état d'un giveaway. | `false` |
| `shgiveaway.admin.active` | Lister les giveaways actifs. | `false` |
| `shgiveaway.admin.history` | Voir les derniers tirages. | `false` |
| `shgiveaway.admin.participants` | Lister les participants d'un giveaway. | `false` |
| `shgiveaway.admin.add` | Inscrire un joueur à un giveaway. | `false` |
| `shgiveaway.admin.remove` | Désinscrire un joueur d'un giveaway. | `false` |
| `shgiveaway.admin.blacklist` | Gérer les joueurs exclus d'un giveaway. | `false` |
| `shgiveaway.admin.import` | Reprendre `data.yml` dans la base partagée (mode réseau). | `false` |
| `shgiveaway.admin.pending` | Voir les récompenses de gagnants pas encore données. | `false` |

## Configuration

Fichiers par défaut, avec des valeurs d'exemple. Cliquez sur un fichier pour l'ouvrir :

<pre>
plugins/SHGiveaway/
├── <a href="src/main/resources/config.yml">config.yml</a>
└── <a href="src/main/resources/messages.yml">messages.yml</a>
</pre>

Au premier démarrage, `messages.yml` est créé à partir du jar et reprend les textes de la section `messages` d'un `config.yml` qui en contient une.

Chaque gagnant (tirage et remise de la récompense à sa connexion) est écrit dans le fichier `gagnants` du dossier `SHGiveaway` de SHLogs (`plugins/SHLogs/`). Sans SHLogs, les lignes passent dans la console. `data.yml` garde l'état des giveaways et l'historique affiché par `/shgiveaway history`. Un giveaway se rejoue avec un nouveau tour : `round-key` (par défaut la valeur de `draw-at`) remet participants et état « tiré » à zéro quand il change.

## Plusieurs serveurs de jeu

Sans SHNetwork, tout est dans `data.yml` et chaque serveur tire ses giveaways. Le résultat du tirage et les récompenses de chaque gagnant, connecté ou non, sont écrits dans `data.yml` avant la moindre remise, puis retirés de la file avant d'être donnés : une récompense n'est donnée qu'une fois, et un arrêt en plein tirage ne le refait pas. Une commande de récompense qui ne fait rien est signalée dans la console.

Avec SHNetwork (et `reseau.actif: true`, par défaut), participants, gagnants, joueurs exclus et récompenses en attente sont dans la base MariaDB du bloc `reseau.base-de-donnees` (tables `giveaway_rounds`, `giveaway_players`, `giveaway_pending`). Tous les serveurs doivent avoir les mêmes giveaways dans `config.yml`.

- **Participation** : un joueur est inscrit en se connectant sur n'importe quel serveur. Le message de participation n'est envoyé qu'une fois, où que le joueur se connecte.
- **Tirage** : seul le serveur meneur (tâche `shgiveaway` de SHNetwork) lance les tirages planifiés, et un autre prend la main s'il tombe. Le tirage lui-même est une transaction : le serveur qui passe le giveaway de « à tirer » à « tiré » est le seul à choisir les gagnants, un `/shgiveaway draw` lancé sur un autre serveur au même moment ne tire pas une seconde fois. Tous les serveurs annoncent le résultat.
- **Récompenses** : les récompenses des gagnants sont écrites en base avec le tirage. Un gagnant connecté sur un serveur les reçoit tout de suite, les autres à leur prochaine connexion sur n'importe quel serveur. Chaque ligne est réclamée par un `DELETE`, donc donnée une seule fois.
- **Historique** : `/shgiveaway history` reste local à chaque serveur, alimenté par l'annonce de chaque tirage.
- **Administration** : `add`, `remove` et `blacklist` retrouvent un joueur par UUID, parmi les joueurs connectés sur le réseau, dans la table `reseau.table-comptes` (comptes connus du réseau), sinon parmi ceux déjà venus sur le serveur.

`/shgiveaway import` reprend dans la base le contenu de `data.yml` tenu en mode local (participants, gagnants, joueurs exclus, tirages faits, récompenses en attente). À lancer avant le premier tirage en mode réseau ; elle peut être relancée sans rien compter deux fois. Les giveaways déjà tirés dans `data.yml` sont repris comme tirés au premier démarrage.

Le bloc `reseau` demande un redémarrage.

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
