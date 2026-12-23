package org.Cry_Legende.sHGiveaway.giveaway;

import org.Cry_Legende.sHLogs.api.SHLogsAPI;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

/** Écrit dans SHLogs, ou dans la console sur un serveur sans SHLogs. */
public final class ActionLog {

    private ActionLog() {
    }

    public static void write(Plugin plugin, String file, String message) {
        if (Bukkit.getPluginManager().isPluginEnabled("SHLogs")) {
            try {
                SHLogsAPI.log(plugin, file, message);
                return;
            } catch (RuntimeException | LinkageError e) {
                // Un journal en panne ne doit arrêter ni un tirage ni la remise d'un lot : la ligne va dans la console
            }
        }
        plugin.getLogger().info(file + " : " + message);
    }
}
