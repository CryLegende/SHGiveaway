package org.Cry_Legende.sHGiveaway.giveaway;

import me.clip.placeholderapi.PlaceholderAPI;
import org.Cry_Legende.sHGiveaway.SHGiveaway;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Conditions « %placeholder%=valeur » lues par PlaceholderAPI. Un placeholder que personne ne donne sur ce serveur (plugin
 * absent) est ignoré.
 */
final class Conditions {

    /** Placeholders en erreur déjà signalés dans la console. */
    private static final Set<String> SIGNALES = ConcurrentHashMap.newKeySet();

    private Conditions() {
    }

    /** Ce joueur n'est ni en combat ni en mini-jeu, d'après les conditions de settings.free-when. */
    static boolean libre(SHGiveaway plugin, Player joueur) {
        List<String> conditions = plugin.getConfig().getStringList("settings.free-when");
        if (conditions.isEmpty() || !Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return true;
        for (String condition : conditions) {
            int egal = condition.lastIndexOf('=');
            if (egal > 0 && !remplie(plugin, condition.substring(0, egal).strip(), condition.substring(egal + 1).strip(), joueur)) return false;
        }
        return true;
    }

    private static boolean remplie(SHGiveaway plugin, String placeholder, String attendu, Player joueur) {
        try {
            String valeur = Lien.valeur(joueur, placeholder);
            return valeur == null || valeur.equals(placeholder) || valeur.strip().equalsIgnoreCase(attendu);
        } catch (RuntimeException | LinkageError e) {
            // Le placeholder d'un autre plugin ne doit retenir ni un tirage ni un lot
            if (SIGNALES.add(placeholder)) plugin.getLogger().log(Level.WARNING, "settings.free-when : " + placeholder + " en erreur, condition ignorée.", e);
            return true;
        }
    }

    /** Seule classe qui touche à PlaceholderAPI : sans lui elle n'est jamais chargée. */
    private static final class Lien {

        static String valeur(Player joueur, String placeholder) {
            return PlaceholderAPI.setPlaceholders(joueur, placeholder);
        }
    }
}
