package org.Cry_Legende.sHGiveaway.giveaway;

import java.util.function.Function;
import net.milkbowl.vault.permission.Permission;
import org.Cry_Legende.sHGiveaway.FichierAtomique;
import org.Cry_Legende.sHGiveaway.NomsJeu;
import org.Cry_Legende.sHGiveaway.SHGiveaway;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.Statistic;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public class GiveawayManager {

    private static final DateTimeFormatter DRAW_INPUT_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter LOG_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String WINNERS_LOG_FILE = "gagnants";

    private final SHGiveaway plugin;
    private final Permission permission;

    private final Map<String, GiveawayDefinition> giveaways = new HashMap<>();
    private final Map<String, GiveawayState> states = new HashMap<>();
    private final Map<String, BukkitTask> tasks = new HashMap<>();
    private final FileRecompenses pendingRewards = new FileRecompenses();
    private final List<String> historyEntries = new ArrayList<>();
    private BukkitTask saveTask;

    private File dataFile;
    private FileConfiguration dataConfig;

    private ZoneId zoneId;
    private DateTimeFormatter dateFormat;
    private DateTimeFormatter timeFormat;

    public GiveawayManager(SHGiveaway plugin, Permission permission) {
        this.plugin = plugin;
        this.permission = permission;
    }

    public enum AdminEditResult {
        SUCCESS,
        GIVEAWAY_NOT_FOUND,
        PLAYER_NOT_FOUND,
        ALREADY_PRESENT,
        NOT_PRESENT,
        BLACKLISTED,
        ALREADY_BLACKLISTED,
        NOT_BLACKLISTED
    }

    public void load() {
        loadFormatting();
        loadDataFile();
        loadGiveaways();
    }

    /**
     * Applique les définitions de config.yml déjà relues par le plugin. L'état (participants, gagnants, récompenses
     * en attente, historique) reste en mémoire : data.yml n'est ni relu ni réécrit. Les tirages sont replanifiés.
     */
    public void reload() {
        cancelAllTasks();
        giveaways.clear();
        loadFormatting();
        loadGiveaways();
        scheduleAll();
    }

    public void shutdown() {
        cancelAllTasks();
        saveData();
    }

    public void scheduleAll() {
        for (GiveawayDefinition giveaway : giveaways.values()) {
            GiveawayState state = getOrCreateState(giveaway.getId());
            if (!giveaway.isEnabled() || state.isDrawn()) {
                continue;
            }

            cancelTask(giveaway.getId());
            scheduleDraw(giveaway);
        }
    }

    private void scheduleDraw(GiveawayDefinition giveaway) {
        // Attente découpée : un délai en ticks dérive dès que le serveur rame, on revérifie l'heure réelle au plus toutes les 10 minutes
        long step = Math.min(calculateDelayTicks(giveaway.getDrawAt()), 12000L);
        BukkitTask task = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (LocalDateTime.now(zoneId).isBefore(giveaway.getDrawAt())) {
                scheduleDraw(giveaway);
            } else {
                draw(giveaway.getId(), false);
            }
        }, step);
        tasks.put(giveaway.getId(), task);
    }

    public void handleJoin(Player player) {
        processPendingRewards(player);

        for (GiveawayDefinition giveaway : giveaways.values()) {
            GiveawayState state = getOrCreateState(giveaway.getId());
            if (!giveaway.isEnabled() || state.isDrawn()) {
                continue;
            }

            if (LocalDateTime.now(zoneId).isAfter(giveaway.getDrawAt())) {
                continue;
            }

            UUID uuid = player.getUniqueId();
            if (state.getBlacklisted().contains(uuid)) {
                continue;
            }

            boolean participant = state.getParticipants().contains(uuid);
            if (!participant && isEligibleOnJoin(player, giveaway)) {
                state.getParticipants().add(uuid);

                if (giveaway.isAnnounceOnJoin() && state.getNotified().add(uuid)) {
                    scheduleJoinMessage(player, giveaway, "join-added", "sounds.join-added");
                }
                scheduleSave();
                continue;
            }

            if (participant && giveaway.isAnnounceOnJoin() && state.getNotified().add(uuid)) {
                scheduleJoinMessage(player, giveaway, "join-already", "sounds.join-already");
                scheduleSave();
            }
        }
    }

    public boolean draw(String id, boolean manual) {
        GiveawayDefinition giveaway = giveaways.get(id.toLowerCase(Locale.ROOT));
        if (giveaway == null) {
            return false;
        }

        GiveawayState state = getOrCreateState(giveaway.getId());
        if (state.isDrawn()) {
            return true;
        }

        List<UUID> candidates = collectCandidates(giveaway, state);
        if (candidates.isEmpty()) {
            state.setDrawn(true);
            saveData();
            broadcastList("no-participants", giveaway, null, null, 0);
            playConfiguredSoundForAll("sounds.no-participants");
            cancelTask(giveaway.getId());
            return true;
        }

        List<OfflinePlayer> selectedWinners = new ArrayList<>();
        List<UUID> winnerIds = Tirage.choisir(candidates, giveaway.getWinnersCount(), ThreadLocalRandom.current());
        for (UUID winnerUuid : winnerIds) {
            OfflinePlayer winner = Bukkit.getOfflinePlayer(winnerUuid);
            state.getWinners().add(winnerUuid);
            selectedWinners.add(winner);
            // Les récompenses de tous les gagnants, connectés ou non, passent par la même file
            pendingRewards.ajouter(winnerUuid, giveaway.getId(), giveaway.getRewardCommands());
            boolean online = winner.getPlayer() != null && winner.getPlayer().isOnline();
            ActionLog.write(plugin, WINNERS_LOG_FILE, "DRAW | giveaway=" + giveaway.getId() + " | winner=" + printablePlayer(winner) + " | delivery=" + (online ? "immediate" : "queued_on_login"));
        }

        String winnersText = stringifyWinners(selectedWinners);
        appendHistoryEntry(giveaway, winnersText, selectedWinners.size());
        state.setDrawn(true);
        // Résultat du tirage et récompenses en file écrits avant la moindre remise : un arrêt ou une erreur en
        // cours de route ne refait pas le tirage et ne redonne rien à ceux qui ont déjà reçu
        saveData();
        cancelTask(giveaway.getId());

        for (OfflinePlayer winner : selectedWinners) {
            Player onlineWinner = winner.getPlayer();
            if (onlineWinner == null || !onlineWinner.isOnline()) {
                continue;
            }
            if (giveaway.getRewardCommands().isEmpty()) {
                // Rien à donner par commande (le staff remet le lot) : le gagnant est prévenu quand même
                sendMessageList(onlineWinner, "winner-personal-online", giveaway, winner, winner.getName(), 1);
                playConfiguredSound(onlineWinner, "sounds.winner-direct");
            } else {
                deliverQueued(onlineWinner, false);
            }
        }

        OfflinePlayer firstWinner = selectedWinners.get(0);
        broadcastList("winner-announcement", giveaway, firstWinner, winnersText, selectedWinners.size());
        // Les gagnants ont déjà leur son (winner-direct) : l'annonce ne sonne que pour les autres
        playConfiguredSoundForAll("sounds.winner-announcement", new HashSet<>(state.getWinners()));

        if (manual) {
            plugin.getLogger().info("Giveaway " + giveaway.getId() + " tiré manuellement.");
        }
        return true;
    }

    public Collection<String> getGiveawayIds() {
        return giveaways.keySet();
    }

    public boolean hasGiveaway(String id) {
        return giveaways.containsKey(id.toLowerCase(Locale.ROOT));
    }

    public String getStatus(String id) {
        GiveawayDefinition giveaway = giveaways.get(id.toLowerCase(Locale.ROOT));
        if (giveaway == null) {
            return plugin.message("admin.not-found-id", "%id%", id);
        }

        GiveawayState state = getOrCreateState(giveaway.getId());
        return formatStatus(giveaway.getId(), state.getParticipants().size(), state.getBlacklisted().size(), state.getWinners().size(), state.isDrawn());
    }

    private String formatStatus(String id, int participants, int blacklisted, int winners, boolean drawn) {
        return plugin.message("admin.status-line", "%id%", id, "%participants%", String.valueOf(participants),
            "%blacklisted%", String.valueOf(blacklisted), "%winners%", String.valueOf(winners),
            "%drawn%", plugin.message(drawn ? "admin.drawn-yes" : "admin.drawn-no"));
    }

    public List<String> getActiveGiveawaysView() {
        return buildActiveView(giveaway -> getOrCreateState(giveaway.getId()).getParticipants().size());
    }

    private List<String> buildActiveView(java.util.function.ToIntFunction<GiveawayDefinition> participants) {
        List<String> lines = new ArrayList<>();
        lines.add(plugin.message("admin.separator"));
        lines.add(plugin.message("admin.active-header"));

        List<GiveawayDefinition> active = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now(zoneId);
        for (GiveawayDefinition giveaway : giveaways.values()) {
            GiveawayState state = getOrCreateState(giveaway.getId());
            if (giveaway.isEnabled() && !state.isDrawn() && !now.isAfter(giveaway.getDrawAt())) {
                active.add(giveaway);
            }
        }
        active.sort(Comparator.comparing(GiveawayDefinition::getDrawAt));

        if (active.isEmpty()) {
            lines.add(plugin.message("admin.active-empty"));
            lines.add(plugin.message("admin.separator"));
            return lines;
        }

        for (GiveawayDefinition giveaway : active) {
            lines.add(plugin.message("admin.active-line", "%id%", giveaway.getId(), "%prize%", giveaway.getPrizeDisplay(),
                "%draw_date%", giveaway.getDrawAt().format(dateFormat), "%draw_time%", giveaway.getDrawAt().format(timeFormat),
                "%participants%", String.valueOf(participants.applyAsInt(giveaway))));
        }
        lines.add(plugin.message("admin.separator"));
        return lines;
    }

    public List<String> getHistoryView(int requestedPage) {
        int pageSize = 7;
        int total = historyEntries.size();
        int maxPage = Math.max(1, (int) Math.ceil(total / (double) pageSize));
        int page = Math.min(Math.max(1, requestedPage), maxPage);

        int fromIndex = (page - 1) * pageSize;
        int toIndex = Math.min(total, fromIndex + pageSize);

        List<String> lines = new ArrayList<>();
        lines.add(plugin.message("admin.separator"));
        lines.add(plugin.message("admin.history-header"));
        lines.add(plugin.message("admin.history-page", "%page%", String.valueOf(page), "%pages%", String.valueOf(maxPage),
            "%total%", String.valueOf(total)));

        if (historyEntries.isEmpty()) {
            lines.add(plugin.message("admin.history-empty"));
            lines.add(plugin.message("admin.separator"));
            return lines;
        }

        for (int i = fromIndex; i < toIndex; i++) {
            lines.add(plugin.message("admin.history-line", "%entry%", historyEntries.get(i)));
        }
        lines.add(plugin.message("admin.separator"));
        return lines;
    }

    public List<String> getParticipantsView(String id, int page) {
        GiveawayDefinition giveaway = giveaways.get(id.toLowerCase(Locale.ROOT));
        if (giveaway == null) {
            return List.of(plugin.message("admin.not-found-id", "%id%", id));
        }
        GiveawayState state = getOrCreateState(giveaway.getId());
        return buildUuidListView(plugin.message("admin.list-title-participants"), giveaway.getId(), state.getParticipants(), page);
    }

    public List<String> getBlacklistView(String id, int page) {
        GiveawayDefinition giveaway = giveaways.get(id.toLowerCase(Locale.ROOT));
        if (giveaway == null) {
            return List.of(plugin.message("admin.not-found-id", "%id%", id));
        }
        GiveawayState state = getOrCreateState(giveaway.getId());
        return buildUuidListView(plugin.message("admin.list-title-blacklist"), giveaway.getId(), state.getBlacklisted(), page);
    }

    public AdminEditResult addParticipantManually(String id, String target) {
        GiveawayDefinition giveaway = giveaways.get(id.toLowerCase(Locale.ROOT));
        if (giveaway == null) {
            return AdminEditResult.GIVEAWAY_NOT_FOUND;
        }

        OfflinePlayer targetPlayer = resolveTarget(target);
        if (targetPlayer == null) {
            return AdminEditResult.PLAYER_NOT_FOUND;
        }

        GiveawayState state = getOrCreateState(giveaway.getId());
        UUID uuid = targetPlayer.getUniqueId();
        if (state.getBlacklisted().contains(uuid)) {
            return AdminEditResult.BLACKLISTED;
        }
        if (!state.getParticipants().add(uuid)) {
            return AdminEditResult.ALREADY_PRESENT;
        }

        saveData();
        return AdminEditResult.SUCCESS;
    }

    public AdminEditResult removeParticipantManually(String id, String target) {
        GiveawayDefinition giveaway = giveaways.get(id.toLowerCase(Locale.ROOT));
        if (giveaway == null) {
            return AdminEditResult.GIVEAWAY_NOT_FOUND;
        }

        OfflinePlayer targetPlayer = resolveTarget(target);
        if (targetPlayer == null) {
            return AdminEditResult.PLAYER_NOT_FOUND;
        }

        GiveawayState state = getOrCreateState(giveaway.getId());
        UUID uuid = targetPlayer.getUniqueId();
        if (!state.getParticipants().remove(uuid)) {
            return AdminEditResult.NOT_PRESENT;
        }

        state.getNotified().remove(uuid);
        saveData();
        return AdminEditResult.SUCCESS;
    }

    public AdminEditResult blacklistPlayer(String id, String target) {
        GiveawayDefinition giveaway = giveaways.get(id.toLowerCase(Locale.ROOT));
        if (giveaway == null) {
            return AdminEditResult.GIVEAWAY_NOT_FOUND;
        }

        OfflinePlayer targetPlayer = resolveTarget(target);
        if (targetPlayer == null) {
            return AdminEditResult.PLAYER_NOT_FOUND;
        }

        GiveawayState state = getOrCreateState(giveaway.getId());
        UUID uuid = targetPlayer.getUniqueId();
        if (!state.getBlacklisted().add(uuid)) {
            return AdminEditResult.ALREADY_BLACKLISTED;
        }

        state.getParticipants().remove(uuid);
        state.getNotified().remove(uuid);
        saveData();
        return AdminEditResult.SUCCESS;
    }

    public AdminEditResult unblacklistPlayer(String id, String target) {
        GiveawayDefinition giveaway = giveaways.get(id.toLowerCase(Locale.ROOT));
        if (giveaway == null) {
            return AdminEditResult.GIVEAWAY_NOT_FOUND;
        }

        OfflinePlayer targetPlayer = resolveTarget(target);
        if (targetPlayer == null) {
            return AdminEditResult.PLAYER_NOT_FOUND;
        }

        GiveawayState state = getOrCreateState(giveaway.getId());
        if (!state.getBlacklisted().remove(targetPlayer.getUniqueId())) {
            return AdminEditResult.NOT_BLACKLISTED;
        }

        saveData();
        return AdminEditResult.SUCCESS;
    }

    public String color(String input) {
        return org.bukkit.ChatColor.translateAlternateColorCodes('&', input);
    }

    private void loadFormatting() {
        String timezone = plugin.getConfig().getString("settings.timezone", "Europe/Paris");
        zoneId = ZoneId.of(timezone);

        String datePattern = plugin.getConfig().getString("settings.date-format", "dd/MM/yyyy");
        String timePattern = plugin.getConfig().getString("settings.time-format", "HH:mm");

        dateFormat = DateTimeFormatter.ofPattern(datePattern);
        timeFormat = DateTimeFormatter.ofPattern(timePattern);
    }

    private void loadGiveaways() {
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("giveaways");
        if (section == null) {
            return;
        }

        for (String id : section.getKeys(false)) {
            ConfigurationSection g = section.getConfigurationSection(id);
            if (g == null) {
                continue;
            }

            try {
                GiveawayDefinition definition = new GiveawayDefinition(
                    id.toLowerCase(Locale.ROOT),
                    g.getBoolean("enabled", false),
                    g.getString("prize-display", id),
                    Math.max(1, g.getInt("winners", 1)),
                    LocalDateTime.parse(g.getString("draw-at"), DRAW_INPUT_FORMAT),
                    g.getString("round-key", g.getString("draw-at", "")),
                    g.getBoolean("announce-on-join", true),
                    Math.max(0, g.getInt("join-message-delay-seconds", 3)),
                    g.getStringList("excluded-groups"),
                    g.getStringList("excluded-permissions"),
                    g.getStringList("required-permissions"),
                    Math.max(0, g.getInt("min-playtime-minutes", 0)),
                    Math.max(0, g.getInt("min-account-age-hours", 0)),
                    g.getStringList("reward-commands")
                );
                giveaways.put(definition.getId(), definition);
                GiveawayState state = getOrCreateState(definition.getId());
                ensureRoundState(definition, state);
            } catch (Exception ex) {
                plugin.getLogger().warning("Impossible de charger le giveaway '" + id + "': " + ex.getMessage());
            }
        }
    }

    private GiveawayState getOrCreateState(String id) {
        GiveawayState existing = states.get(id);
        if (existing != null) {
            return existing;
        }

        GiveawayState state = new GiveawayState();
        List<String> participants = dataConfig.getStringList("giveaways." + id + ".participants");
        for (String raw : participants) {
            try {
                state.getParticipants().add(UUID.fromString(raw));
            } catch (IllegalArgumentException ignored) {
            }
        }

        List<String> winners = dataConfig.getStringList("giveaways." + id + ".winners");
        for (String raw : winners) {
            try {
                state.getWinners().add(UUID.fromString(raw));
            } catch (IllegalArgumentException ignored) {
            }
        }

        List<String> notified = dataConfig.getStringList("giveaways." + id + ".notified");
        for (String raw : notified) {
            try {
                state.getNotified().add(UUID.fromString(raw));
            } catch (IllegalArgumentException ignored) {
            }
        }

        List<String> blacklisted = dataConfig.getStringList("giveaways." + id + ".blacklisted");
        for (String raw : blacklisted) {
            try {
                state.getBlacklisted().add(UUID.fromString(raw));
            } catch (IllegalArgumentException ignored) {
            }
        }

        state.setDrawn(dataConfig.getBoolean("giveaways." + id + ".drawn", false));
        state.setRoundKey(dataConfig.getString("giveaways." + id + ".round-key", null));
        states.put(id, state);
        return state;
    }

    private void ensureRoundState(GiveawayDefinition definition, GiveawayState state) {
        String currentRoundKey = definition.getRoundKey();
        if (currentRoundKey == null) {
            currentRoundKey = "";
        }

        String previousRoundKey = state.getRoundKey();
        if (previousRoundKey == null) {
            state.setRoundKey(currentRoundKey);
            saveData();
            return;
        }

        if (!previousRoundKey.equals(currentRoundKey)) {
            state.getParticipants().clear();
            state.getWinners().clear();
            state.getNotified().clear();
            state.setDrawn(false);
            state.setRoundKey(currentRoundKey);
            saveData();
        }
    }

    private boolean isEligibleOnJoin(Player player, GiveawayDefinition giveaway) {
        for (String required : giveaway.getRequiredPermissions()) {
            if (!player.hasPermission(required)) {
                return false;
            }
        }

        for (String excluded : giveaway.getExcludedPermissions()) {
            if (player.hasPermission(excluded)) {
                return false;
            }
        }

        for (String group : giveaway.getExcludedGroups()) {
            if (permission.playerInGroup(player, group)) {
                return false;
            }
        }

        if (giveaway.getMinPlaytimeMinutes() > 0) {
            long playedTicks = player.getStatistic(Statistic.PLAY_ONE_MINUTE);
            long playedMinutes = (playedTicks / 20L) / 60L;
            if (playedMinutes < giveaway.getMinPlaytimeMinutes()) {
                return false;
            }
        }

        if (giveaway.getMinAccountAgeHours() > 0) {
            long firstPlayed = player.getFirstPlayed();
            if (firstPlayed <= 0L) {
                return false;
            }

            long ageHours = Duration.between(Instant.ofEpochMilli(firstPlayed), Instant.now()).toHours();
            if (ageHours < giveaway.getMinAccountAgeHours()) {
                return false;
            }
        }

        return true;
    }

    private List<UUID> collectCandidates(GiveawayDefinition giveaway, GiveawayState state) {
        List<UUID> candidates = new ArrayList<>();

        for (UUID uuid : state.getParticipants()) {
            if (state.getWinners().contains(uuid) || state.getBlacklisted().contains(uuid)) {
                continue;
            }

            OfflinePlayer player = Bukkit.getOfflinePlayer(uuid);
            if (!isEligibleAtDraw(player, giveaway)) {
                continue;
            }

            candidates.add(uuid);
        }

        return candidates;
    }

    private boolean isEligibleAtDraw(OfflinePlayer player, GiveawayDefinition giveaway) {
        Player onlinePlayer = player.getPlayer();
        if (onlinePlayer == null || !onlinePlayer.isOnline()) {
            // The player was already validated on join; avoid false negatives from
            // offline permission/group lookups depending on the Vault provider.
            return true;
        }

        for (String required : giveaway.getRequiredPermissions()) {
            if (!onlinePlayer.hasPermission(required)) {
                return false;
            }
        }

        for (String excluded : giveaway.getExcludedPermissions()) {
            if (onlinePlayer.hasPermission(excluded)) {
                return false;
            }
        }

        for (String group : giveaway.getExcludedGroups()) {
            if (permission.playerInGroup(onlinePlayer, group)) {
                return false;
            }
        }

        return true;
    }

    private void dispatchReward(String command, String giveawayId) {
        try {
            if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command)) {
                // La commande n'a rien fait (inconnue, mauvais arguments) : sans cette ligne la récompense serait perdue sans trace
                plugin.getLogger().warning("Commande de récompense sans effet (giveaway " + giveawayId + ") '" + command + "'.");
            }
        } catch (RuntimeException ex) {
            // Une commande en échec ne doit pas interrompre le tirage ni faire perdre les récompenses suivantes
            plugin.getLogger().warning("Commande de récompense en échec (giveaway " + giveawayId + ") '" + command + "' : " + ex.getMessage());
        }
    }

    private void processPendingRewards(Player player) {
        deliverQueued(player, true);
    }

    /**
     * Donne au joueur ce qui l'attend. La file est retirée puis écrite dans data.yml avant la remise :
     * un arrêt entre les deux ne redonne pas la même récompense.
     */
    private void deliverQueued(Player player, boolean logDelivery) {
        List<PendingReward> queue = pendingRewards.reclamer(player.getUniqueId());
        if (queue.isEmpty()) {
            return;
        }
        saveData();
        deliverRewards(player, queue, logDelivery);
    }

    /** Donne les récompenses au joueur : commandes console, message et son de félicitations. */
    private void deliverRewards(Player player, List<PendingReward> queue, boolean logDelivery) {
        Map<String, Integer> deliveredPerGiveaway = new HashMap<>();
        for (PendingReward reward : queue) {
            String parsed = reward.commandTemplate()
                .replace("%player%", player.getName())
                .replace("%uuid%", player.getUniqueId().toString());
            dispatchReward(parsed, reward.giveawayId());
            deliveredPerGiveaway.merge(reward.giveawayId(), 1, Integer::sum);

            if (logDelivery) {
                ActionLog.write(plugin, WINNERS_LOG_FILE, "DELIVER | giveaway=" + reward.giveawayId() + " | winner=" + printablePlayer(player) + " | delivery=on_login");
            }
        }

        for (Map.Entry<String, Integer> entry : deliveredPerGiveaway.entrySet()) {
            GiveawayDefinition giveaway = giveaways.get(entry.getKey());
            if (giveaway != null) {
                sendMessageList(player, "winner-personal-online", giveaway, player, player.getName(), 1);
            }
        }
        playConfiguredSound(player, "sounds.winner-direct");
    }

    private void scheduleJoinMessage(Player player, GiveawayDefinition giveaway, String path, String soundPath) {
        long delayTicks = Math.max(0L, giveaway.getJoinMessageDelaySeconds() * 20L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player online = Bukkit.getPlayer(player.getUniqueId());
            if (online == null || !online.isOnline()) {
                return;
            }
            sendMessageList(online, path, giveaway, null, null, 0);
            playConfiguredSound(online, soundPath);
        }, delayTicks);
    }

    private void playConfiguredSoundForAll(String path) {
        playConfiguredSoundForAll(path, Set.of());
    }

    /** Son pour tous les joueurs de ce serveur, sauf ceux de {@code skip}. */
    private void playConfiguredSoundForAll(String path, Set<UUID> skip) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!skip.contains(player.getUniqueId())) {
                playConfiguredSound(player, path);
            }
        }
    }

    private void playConfiguredSound(Player player, String path) {
        FileConfiguration config = plugin.getConfig();
        if (!config.getBoolean(path + ".enabled", false)) {
            return;
        }

        String soundName = config.getString(path + ".sound", "");
        if (soundName == null || soundName.isBlank() || soundName.trim().equalsIgnoreCase("none")) {
            return;
        }

        Sound sound = sound(soundName);
        if (sound == null) {
            plugin.getLogger().warning("Son invalide pour '" + path + "': " + soundName);
            return;
        }
        float volume = (float) config.getDouble(path + ".volume", 1.0D);
        float pitch = (float) config.getDouble(path + ".pitch", 1.0D);
        player.playSound(player.getLocation(), sound, volume, pitch);
    }

    /** Son lu en config : ancien nom (ENTITY_PLAYER_LEVELUP) ou clé (minecraft:entity.player.levelup). */
    static Sound sound(String raw) {
        return NomsJeu.son(raw, null, null);
    }

    private void appendHistoryEntry(GiveawayDefinition giveaway, String winnersText, int winnersCount) {
        String entry = "&7[" + LocalDateTime.now(zoneId).format(LOG_DATE_FORMAT) + "] "
            + "&e" + giveaway.getId()
            + " &8| &f" + giveaway.getPrizeDisplay()
            + " &8| &fGagnant(s): &e" + winnersCount
            + " &8| &f" + winnersText;
        historyEntries.add(0, entry);

        int max = Math.max(10, plugin.getConfig().getInt("settings.history-limit", 100));
        while (historyEntries.size() > max) {
            historyEntries.remove(historyEntries.size() - 1);
        }
    }

    private String printablePlayer(OfflinePlayer player) {
        return (player.getName() == null ? "unknown" : player.getName()) + "(" + player.getUniqueId() + ")";
    }

    private long calculateDelayTicks(LocalDateTime target) {
        // Calculé avec le fuseau : entre deux dates locales, un changement d'heure décalerait le tirage d'une heure
        Duration duration = Duration.between(ZonedDateTime.now(zoneId), target.atZone(zoneId));
        if (duration.isNegative() || duration.isZero()) {
            return 1L;
        }
        long ticks = duration.toMillis() / 50L;
        return Math.max(1L, ticks);
    }

    private void sendMessageList(Player player, String path, GiveawayDefinition giveaway, OfflinePlayer winner, String winnersText, int winnerCount) {
        List<String> messages = plugin.getMessages().getStringList(path);
        for (String line : messages) {
            player.sendMessage(color(applyPlaceholders(line, giveaway, winner, winnersText, winnerCount)));
        }
    }

    private void broadcastList(String path, GiveawayDefinition giveaway, OfflinePlayer winner, String winnersText, int winnerCount) {
        List<String> messages = plugin.getMessages().getStringList(path);
        for (String line : messages) {
            Bukkit.broadcastMessage(color(applyPlaceholders(line, giveaway, winner, winnersText, winnerCount)));
        }
    }

    private String applyPlaceholders(String input, GiveawayDefinition giveaway, OfflinePlayer winner, String winnersText, int winnerCount) {
        String winnerName = winner == null ? "" : (winner.getName() == null ? winner.getUniqueId().toString() : winner.getName());
        return applyPlaceholdersNamed(input, giveaway, winnerName, winnersText, winnerCount);
    }

    private String applyPlaceholdersNamed(String input, GiveawayDefinition giveaway, String winnerName, String winnersText, int winnerCount) {
        String safeWinners = winnersText == null ? winnerName : winnersText;

        return input
            .replace("%giveaway_id%", giveaway.getId())
            .replace("%prize%", giveaway.getPrizeDisplay())
            .replace("%amount%", String.valueOf(giveaway.getWinnersCount()))
            .replace("%draw_date%", giveaway.getDrawAt().format(dateFormat))
            .replace("%draw_time%", giveaway.getDrawAt().format(timeFormat))
            .replace("%winner%", winnerName)
            .replace("%winners%", safeWinners)
            .replace("%winner_count%", String.valueOf(Math.max(0, winnerCount)));
    }

    private String stringifyWinners(List<OfflinePlayer> winners) {
        List<String> names = new ArrayList<>();
        for (OfflinePlayer winner : winners) {
            names.add(winner.getName() == null ? winner.getUniqueId().toString() : winner.getName());
        }
        return String.join(", ", names);
    }

    private void loadDataFile() {
        dataFile = new File(plugin.getDataFolder(), "data.yml");

        if (!plugin.getDataFolder().exists() && !plugin.getDataFolder().mkdirs()) {
            plugin.getLogger().warning("Impossible de créer le dossier du plugin.");
        }

        if (!dataFile.exists()) {
            try {
                if (!dataFile.createNewFile()) {
                    plugin.getLogger().warning("Impossible de créer data.yml.");
                }
            } catch (IOException ex) {
                plugin.getLogger().severe("Erreur création data.yml: " + ex.getMessage());
            }
        }

        dataConfig = YamlConfiguration.loadConfiguration(dataFile);
        loadPendingRewards();
        loadHistory();
    }

    private void loadPendingRewards() {
        ConfigurationSection section = dataConfig.getConfigurationSection("pending-rewards");
        if (section == null) {
            return;
        }

        for (String rawUuid : section.getKeys(false)) {
            try {
                pendingRewards.charger(UUID.fromString(rawUuid), dataConfig.getStringList("pending-rewards." + rawUuid));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private void loadHistory() {
        historyEntries.clear();
        historyEntries.addAll(dataConfig.getStringList("history"));
    }

    /** Regroupe les écritures déclenchées par les connexions (data.yml est réécrit en entier sur le thread principal). */
    private void scheduleSave() {
        if (saveTask != null) {
            return;
        }
        saveTask = Bukkit.getScheduler().runTaskLater(plugin, this::saveData, 100L);
    }

    private void saveData() {
        if (saveTask != null) {
            saveTask.cancel();
            saveTask = null;
        }
        for (Map.Entry<String, GiveawayState> entry : states.entrySet()) {
            String id = entry.getKey();
            GiveawayState state = entry.getValue();

            dataConfig.set("giveaways." + id + ".participants", stringifySet(state.getParticipants()));
            dataConfig.set("giveaways." + id + ".winners", stringifySet(state.getWinners()));
            dataConfig.set("giveaways." + id + ".notified", stringifySet(state.getNotified()));
            dataConfig.set("giveaways." + id + ".blacklisted", stringifySet(state.getBlacklisted()));
            dataConfig.set("giveaways." + id + ".round-key", state.getRoundKey());
            dataConfig.set("giveaways." + id + ".drawn", state.isDrawn());
        }

        dataConfig.set("pending-rewards", null);
        pendingRewards.serialiser().forEach((uuid, lines) -> dataConfig.set("pending-rewards." + uuid, lines));

        dataConfig.set("history", historyEntries);

        try {
            // Remplacement du fichier d'un bloc : data.yml garde les tirages faits, les gagnants et les récompenses en file
            FichierAtomique.ecrire(dataFile.toPath(), dataConfig.saveToString());
        } catch (IOException ex) {
            plugin.getLogger().severe("Impossible de sauvegarder data.yml: " + ex.getMessage());
        }
    }

    private List<String> stringifySet(Set<UUID> source) {
        List<String> values = new ArrayList<>();
        for (UUID uuid : source) {
            values.add(uuid.toString());
        }
        return values;
    }

    private OfflinePlayer resolveTarget(String target) {
        if (target == null || target.isBlank()) {
            return null;
        }

        try {
            UUID uuid = UUID.fromString(target);
            return Bukkit.getOfflinePlayer(uuid);
        } catch (IllegalArgumentException ignored) {
        }

        OfflinePlayer player = joueur(target);
        if (player == null) {
            return null;
        }
        if (!player.hasPlayedBefore() && !player.isOnline()) {
            return null;
        }
        return player;
    }

    /**
     * Joueur désigné par un pseudo tapé. Les UUID hors ligne dépendent des majuscules : joueur connecté à ce nom, sinon
     * joueur déjà venu (majuscules ignorées dans les deux cas), sinon le nom tel qu'il est tapé.
     */
    @SuppressWarnings("deprecation")
    static OfflinePlayer joueur(String nom) {
        return premier(nom, Bukkit::getPlayerExact, Bukkit::getOfflinePlayerIfCached, Bukkit::getOfflinePlayer);
    }

    /** Première source qui connaît le nom ; la dernière répond toujours. */
    static <T> T premier(String nom, Function<String, ? extends T> connecte, Function<String, ? extends T> dejaVenu,
                         Function<String, ? extends T> tape) {
        T joueur = connecte.apply(nom);
        if (joueur == null) joueur = dejaVenu.apply(nom);
        return joueur != null ? joueur : tape.apply(nom);
    }

    private List<String> buildUuidListView(String title, String giveawayId, Set<UUID> source, int requestedPage) {
        int pageSize = 10;
        List<UUID> entries = new ArrayList<>(new LinkedHashSet<>(source));
        entries.sort(Comparator.comparing(UUID::toString));

        int total = entries.size();
        int maxPage = Math.max(1, (int) Math.ceil(total / (double) pageSize));
        int page = Math.min(Math.max(1, requestedPage), maxPage);

        int fromIndex = (page - 1) * pageSize;
        int toIndex = Math.min(total, fromIndex + pageSize);

        return formatUuidListView(title, giveawayId, total, page, maxPage, entries.subList(fromIndex, toIndex));
    }

    private List<String> formatUuidListView(String title, String giveawayId, int total, int page, int maxPage, List<UUID> shown) {
        List<String> lines = new ArrayList<>();
        lines.add(plugin.message("admin.separator"));
        lines.add(plugin.message("admin.list-header", "%title%", title, "%id%", giveawayId, "%total%", String.valueOf(total)));
        lines.add(plugin.message("admin.list-page", "%page%", String.valueOf(page), "%pages%", String.valueOf(maxPage)));

        if (total == 0) {
            lines.add(plugin.message("admin.list-empty"));
            lines.add(plugin.message("admin.separator"));
            return lines;
        }

        for (UUID uuid : shown) {
            OfflinePlayer player = Bukkit.getOfflinePlayer(uuid);
            String name = player.getName() == null ? plugin.message("admin.unknown-name") : player.getName();
            lines.add(plugin.message("admin.list-line", "%player%", name, "%uuid%", uuid.toString()));
        }
        lines.add(plugin.message("admin.separator"));
        return lines;
    }

    /** Récompenses de gagnants pas encore données : un joueur et un giveaway par ligne, 10 lignes par page. */
    public List<String> getPendingView(int requestedPage) {
        List<PendingSummary> rows = new ArrayList<>();
        for (Map.Entry<UUID, List<PendingReward>> entry : pendingRewards.vue().entrySet()) {
            Map<String, Integer> perGiveaway = new java.util.TreeMap<>();
            for (PendingReward reward : entry.getValue()) {
                perGiveaway.merge(reward.giveawayId(), 1, Integer::sum);
            }
            perGiveaway.forEach((id, count) -> rows.add(new PendingSummary(entry.getKey(), id, count)));
        }
        rows.sort(Comparator.comparing(PendingSummary::giveawayId).thenComparing(row -> row.uuid().toString()));
        return formatPendingView(rows, requestedPage);
    }

    private record PendingSummary(UUID uuid, String giveawayId, int count) {
    }

    private List<String> formatPendingView(List<PendingSummary> rows, int requestedPage) {
        int pageSize = 10;
        int total = rows.size();
        int maxPage = Math.max(1, (int) Math.ceil(total / (double) pageSize));
        int page = Math.min(Math.max(1, requestedPage), maxPage);
        List<String> lines = new ArrayList<>();
        lines.add(plugin.message("admin.pending-header", "%total%", String.valueOf(total),
            "%page%", String.valueOf(page), "%pages%", String.valueOf(maxPage)));
        if (total == 0) {
            lines.add(plugin.message("admin.pending-empty"));
            return lines;
        }
        for (PendingSummary row : rows.subList((page - 1) * pageSize, Math.min(total, page * pageSize))) {
            OfflinePlayer player = Bukkit.getOfflinePlayer(row.uuid());
            lines.add(plugin.message("admin.pending-line", "%player%", player.getName() == null ? plugin.message("admin.unknown-name") : player.getName(),
                "%uuid%", row.uuid().toString(), "%giveaway%", row.giveawayId(), "%count%", String.valueOf(row.count())));
        }
        return lines;
    }

    private void cancelTask(String id) {
        BukkitTask task = tasks.remove(id);
        if (task != null) {
            task.cancel();
        }
    }

    private void cancelAllTasks() {
        for (BukkitTask task : tasks.values()) {
            task.cancel();
        }
        tasks.clear();
    }
}
