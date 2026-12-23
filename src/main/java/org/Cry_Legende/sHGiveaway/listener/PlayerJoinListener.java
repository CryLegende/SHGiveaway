package org.Cry_Legende.sHGiveaway.listener;

import org.Cry_Legende.sHGiveaway.SHGiveaway;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

public class PlayerJoinListener implements Listener {

    private final SHGiveaway plugin;

    public PlayerJoinListener(SHGiveaway plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        plugin.onMain(() -> plugin.getGiveawayManager().handleJoin(player));
    }
}
