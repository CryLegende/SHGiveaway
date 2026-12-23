package org.Cry_Legende.sHGiveaway.giveaway;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Contenu de data.yml : le tour en cours de chaque giveaway, les lots en attente et l'historique. La copie se prend sur le
 * fil principal ; son texte peut ensuite être fait et écrit ailleurs.
 */
final class Donnees {

    private record Tour(List<String> participants, List<String> winners, List<String> notified, List<String> tooRecent,
                        List<String> blacklisted, String roundKey, boolean drawn) {
    }

    private final Map<String, Tour> tours = new LinkedHashMap<>();
    private final Map<String, List<String>> lots;
    private final List<String> historique;

    private Donnees(Map<String, GiveawayState> etats, FileRecompenses recompenses, List<String> historique) {
        etats.forEach((id, etat) -> tours.put(id, new Tour(textes(etat.getParticipants()), textes(etat.getWinners()),
            textes(etat.getNotified()), textes(etat.getTooRecent()), textes(etat.getBlacklisted()), etat.getRoundKey(), etat.isDrawn())));
        this.lots = recompenses.serialiser();
        this.historique = List.copyOf(historique);
    }

    static Donnees copie(Map<String, GiveawayState> etats, FileRecompenses recompenses, List<String> historique) {
        return new Donnees(etats, recompenses, historique);
    }

    /** Texte de data.yml. */
    String texte() {
        YamlConfiguration yaml = new YamlConfiguration();
        tours.forEach((id, tour) -> {
            String chemin = "giveaways." + id + ".";
            yaml.set(chemin + "participants", tour.participants());
            yaml.set(chemin + "winners", tour.winners());
            yaml.set(chemin + "notified", tour.notified());
            yaml.set(chemin + "too-recent", tour.tooRecent());
            yaml.set(chemin + "blacklisted", tour.blacklisted());
            yaml.set(chemin + "round-key", tour.roundKey());
            yaml.set(chemin + "drawn", tour.drawn());
        });
        lots.forEach((joueur, lignes) -> yaml.set("pending-rewards." + joueur, lignes));
        yaml.set("history", historique);
        return yaml.saveToString();
    }

    /** Remplit les états, les lots en attente et l'historique depuis data.yml. */
    static void lire(YamlConfiguration yaml, Map<String, GiveawayState> etats, FileRecompenses recompenses, List<String> historique) {
        ConfigurationSection giveaways = yaml.getConfigurationSection("giveaways");
        if (giveaways != null) {
            for (String id : giveaways.getKeys(false)) {
                ConfigurationSection g = giveaways.getConfigurationSection(id);
                if (g == null) continue;
                GiveawayState etat = new GiveawayState();
                joueurs(g.getStringList("participants"), etat.getParticipants());
                joueurs(g.getStringList("winners"), etat.getWinners());
                joueurs(g.getStringList("notified"), etat.getNotified());
                joueurs(g.getStringList("too-recent"), etat.getTooRecent());
                joueurs(g.getStringList("blacklisted"), etat.getBlacklisted());
                etat.setDrawn(g.getBoolean("drawn", false));
                etat.setRoundKey(g.getString("round-key"));
                etats.put(id, etat);
            }
        }
        ConfigurationSection lots = yaml.getConfigurationSection("pending-rewards");
        if (lots != null) {
            for (String joueur : lots.getKeys(false)) {
                try {
                    recompenses.charger(UUID.fromString(joueur), lots.getStringList(joueur));
                } catch (IllegalArgumentException ignored) {
                    // pas un joueur
                }
            }
        }
        historique.addAll(yaml.getStringList("history"));
    }

    private static List<String> textes(Collection<UUID> joueurs) {
        List<String> textes = new ArrayList<>(joueurs.size());
        for (UUID joueur : joueurs) {
            textes.add(joueur.toString());
        }
        return textes;
    }

    private static void joueurs(List<String> textes, Collection<UUID> joueurs) {
        for (String texte : textes) {
            try {
                joueurs.add(UUID.fromString(texte));
            } catch (IllegalArgumentException ignored) {
                // ligne abîmée
            }
        }
    }
}
