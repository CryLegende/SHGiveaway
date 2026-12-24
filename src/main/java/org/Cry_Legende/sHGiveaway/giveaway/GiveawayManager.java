package org.Cry_Legende.sHGiveaway.giveaway;

import net.milkbowl.vault.permission.Permission;
import org.Cry_Legende.socle.Dons;
import org.Cry_Legende.sHGiveaway.FichierSuivi;
import org.Cry_Legende.socle.NomsJeu;
import org.Cry_Legende.sHGiveaway.SHGiveaway;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.Statistic;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.logging.Level;

/** Giveaways : inscriptions, tirages et remise des lots. Tout l'état est lu et modifié sur le fil principal seulement. */
public class GiveawayManager {

    private static final DateTimeFormatter LOG_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String WINNERS_LOG_FILE = "gagnants";
    private static final String STAFF_LOG_FILE = "giveaways";
    private static final String DATA_FILE = "data.yml";
    /** Sépare, dans la clé d'un tour, le début de la série de la date du tour. */
    private static final String ROUND_SEPARATOR = "#";
    /** Un giveaway créé en jeu, terminé depuis ce nombre de jours et dont tous les lots sont remis, quitte giveaways.yml. */
    private static final int DAYS_KEPT = 30;
    /** Temps entre deux passages pour les lots en attente, en ticks. */
    private static final long DELIVERY_TICKS = 40L;
    /** Juste après sa connexion, l'inventaire d'un joueur est encore en train d'être rendu par d'autres plugins. */
    private static final long LOGIN_MILLIS = 2000L;

    private final SHGiveaway plugin;
    private final Permission permission;

    private final Map<String, GiveawayDefinition> giveaways = new LinkedHashMap<>();
    /** Copie des giveaways pour la complétion des commandes, lisible depuis n'importe quel fil. */
    private volatile Map<String, GiveawayDefinition> published = Map.of();
    private final Map<String, GiveawayState> states = new LinkedHashMap<>();
    private final Map<String, BukkitTask> tasks = new HashMap<>();
    private final FileRecompenses pendingRewards = new FileRecompenses();
    private final List<String> historyEntries = new ArrayList<>();
    private final Defilement animation;
    /** Tirages faits et pas encore annoncés : leurs gagnants ne reçoivent rien avant la fin du défilement. */
    private final List<Result> showing = new ArrayList<>();
    /** Ce qui ne va pas dans les giveaways du dernier chargement. */
    private final List<String> problems = new ArrayList<>();
    private BukkitTask saveTask;

    private final FichierSuivi dataFile;
    private final FichierSuivi createdFile;

    private ZoneId zoneId;
    private DateTimeFormatter dateFormat;
    private DateTimeFormatter timeFormat;
    /** Heure à partir de laquelle un tirage manqué pendant un arrêt est rattrapé. */
    private ZonedDateTime catchUpAt;

    public GiveawayManager(SHGiveaway plugin, Permission permission) {
        this.plugin = plugin;
        this.permission = permission;
        this.animation = new Defilement(plugin);
        this.dataFile = new FichierSuivi(new File(plugin.getDataFolder(), DATA_FILE).toPath());
        this.createdFile = new FichierSuivi(new File(plugin.getDataFolder(), SHGiveaway.CREATED_FILE).toPath());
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

    public enum DrawResult { DRAWN, NO_PARTICIPANT, ALREADY_DRAWN, NOT_FOUND }

    public enum StopResult { STOPPED, NOT_FOUND, IN_CONFIG, ALREADY_OVER }

    // ------------------------------------------------------------------ chargement et tours

    /**
     * @throws IOException                   data.yml ne s'ouvre pas
     * @throws InvalidConfigurationException data.yml est abîmé ; repartir d'un fichier vide referait des tirages et perdrait
     *                                       les lots en attente
     */
    public void load() throws IOException, InvalidConfigurationException {
        loadFormatting();
        File file = new File(plugin.getDataFolder(), DATA_FILE);
        if (file.exists()) {
            YamlConfiguration data = new YamlConfiguration();
            data.load(file);
            Donnees.lire(data, states, pendingRewards, historyEntries);
        }
        catchUpAt = now().plusMinutes(Math.max(0, plugin.getConfig().getInt("settings.catch-up-delay-minutes")));
        start();
        forgetFinished();
        Bukkit.getScheduler().runTaskTimer(plugin, this::deliverPending, DELIVERY_TICKS, DELIVERY_TICKS);
    }

    /**
     * Applique les définitions de config.yml et de giveaways.yml déjà relues par le plugin. L'état (participants, gagnants,
     * lots en attente, historique) reste en mémoire : data.yml n'est pas relu. Les tirages sont replanifiés.
     *
     * @return ce qui ne va pas dans les giveaways relus, à montrer à celui qui recharge
     */
    public List<String> reload() {
        cancelAllTasks();
        giveaways.clear();
        loadFormatting();
        start();
        return List.copyOf(problems);
    }

    private void start() {
        problems.clear();
        loadGiveaways(plugin.getConfig().getConfigurationSection("giveaways"), false);
        if (plugin.getCreated() != null) {
            loadGiveaways(plugin.getCreated().getConfigurationSection("giveaways"), true);
        }
        publish();
        for (GiveawayDefinition giveaway : giveaways.values()) {
            schedule(giveaway);
            enrollOnline(giveaway, true);
        }
    }

    public void shutdown() {
        cancelAllTasks();
        animation.arreter();
        saveData();
        // Un giveaway créé ou arrêté juste avant l'arrêt : son écriture sur un autre fil n'a pas eu lieu
        if (isCreatedFileLate()) {
            writeCreated(createdFile.numero(), plugin.getCreated().saveToString());
        }
    }

    private void loadFormatting() {
        FileConfiguration config = plugin.getConfig();
        try {
            zoneId = ZoneId.of(config.getString("settings.timezone"));
            dateFormat = format(config.getString("settings.date-format"));
            timeFormat = format(config.getString("settings.time-format"));
        } catch (DateTimeException | IllegalArgumentException e) {
            plugin.getLogger().warning("settings : fuseau ou format de date invalide (" + e.getMessage() + "), heure de Paris et formats habituels utilisés.");
            zoneId = ZoneId.of("Europe/Paris");
            dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy");
            timeFormat = DateTimeFormatter.ofPattern("HH:mm");
        }
    }

    /**
     * Format de date essayé tout de suite : un modèle bien écrit mais qui demande un fuseau (« HH:mm z ») échouerait sinon au
     * moment d'écrire au gagnant, juste avant de lui donner son lot.
     */
    static DateTimeFormatter format(String pattern) {
        DateTimeFormatter format = DateTimeFormatter.ofPattern(pattern);
        LocalDateTime.now().format(format);
        return format;
    }

    private void loadGiveaways(ConfigurationSection section, boolean createdInGame) {
        if (section == null) {
            return;
        }
        for (String key : section.getKeys(false)) {
            ConfigurationSection g = section.getConfigurationSection(key);
            if (g == null) {
                continue;
            }
            if (giveaways.containsKey(key.toLowerCase(Locale.ROOT))) {
                problem(key, "présent dans config.yml et dans " + SHGiveaway.CREATED_FILE + ", celui de config.yml est gardé");
                continue;
            }
            try {
                GiveawayDefinition definition = GiveawayDefinition.read(key, g, createdInGame);
                giveaways.put(definition.id(), definition);
                prepareRound(definition);
            } catch (RuntimeException ex) {
                problem(key, ex.getMessage());
            }
        }
    }

    private void problem(String id, String reason) {
        problems.add(id + " : " + reason);
        plugin.getLogger().warning("Giveaway " + id + " : " + reason + ".");
    }

    private void publish() {
        published = Map.copyOf(giveaways);
    }

    private GiveawayDefinition find(String id) {
        return giveaways.get(id.toLowerCase(Locale.ROOT));
    }

    private GiveawayState state(String id) {
        return states.computeIfAbsent(id, ignore -> new GiveawayState());
    }

    /** Donne au giveaway son tour en cours : celui de data.yml si c'est toujours le sien, sinon un nouveau. */
    private void prepareRound(GiveawayDefinition giveaway) {
        GiveawayState state = state(giveaway.id());
        LocalDateTime week = roundDate(giveaway, state.getRoundKey());
        if (giveaway.weekly()) {
            prepareWeek(giveaway, state, week);
            return;
        }
        if (week != null) {
            // La répétition vient d'être coupée : le tour en cours est le dernier, avec ses participants
            state.setDrawAt(week);
            return;
        }
        state.setDrawAt(giveaway.drawAt());
        if (state.getRoundKey() == null && (state.isDrawn() || !state.getParticipants().isEmpty())) {
            state.setRoundKey(giveaway.roundKey());
        } else if (!giveaway.roundKey().equals(state.getRoundKey())) {
            state.startRound(giveaway.roundKey(), giveaway.drawAt());
            if (!isAhead(giveaway.drawAt())) {
                // Personne n'a pu s'inscrire à un tour qui commence après son tirage : il n'y a rien à tirer
                state.setDrawn(true);
                problem(giveaway.id(), "draw-at est déjà passé, il n'y aura pas de tirage");
            }
            saveData();
        }
    }

    /** @param week date du tour en cours, null si le giveaway n'était pas encore cette série */
    private void prepareWeek(GiveawayDefinition giveaway, GiveawayState state, LocalDateTime week) {
        if (week == null && giveaway.roundKey().equals(state.getRoundKey())) {
            // Un tirage unique devient une série : il en est le premier tour, avec ses participants
            week = giveaway.drawAt();
            state.setRoundKey(roundKey(giveaway, week));
        }
        if (week == null) {
            LocalDateTime first = Semaines.apres(giveaway.drawAt(), giveaway.repeatUntil(), now());
            LocalDateTime date = first == null ? giveaway.drawAt() : first;
            state.startRound(roundKey(giveaway, date), date);
            if (first == null) {
                state.setDrawn(true);
                problem(giveaway.id(), "repeat-until est passé, la série est finie");
            }
            saveData();
            return;
        }
        state.setDrawAt(week);
        if (state.isDrawn()) {
            nextRound(giveaway, state);
        } else if (!giveaway.enabled() && !isAhead(week)) {
            // En pause : la date avance sans tirage et les participants restent inscrits
            LocalDateTime next = Semaines.apres(giveaway.drawAt(), giveaway.repeatUntil(), now());
            if (next != null) {
                state.setRoundKey(roundKey(giveaway, next));
                state.setDrawAt(next);
            }
        }
    }

    /** Série : commence le tour suivant, sauf si elle est finie. Une semaine passée à l'arrêt ne se rejoue pas. */
    private void nextRound(GiveawayDefinition giveaway, GiveawayState state) {
        ZonedDateTime now = now();
        ZonedDateTime current = state.getDrawAt().atZone(zoneId);
        LocalDateTime next = Semaines.apres(giveaway.drawAt(), giveaway.repeatUntil(), now.isAfter(current) ? now : current);
        if (next == null) {
            return;
        }
        state.startRound(roundKey(giveaway, next), next);
        // Les joueurs déjà connectés sont inscrits sans message : ils liront le rappel à leur prochaine connexion
        enrollOnline(giveaway, false);
        saveData();
    }

    private static String roundKey(GiveawayDefinition giveaway, LocalDateTime date) {
        return giveaway.roundKey() + ROUND_SEPARATOR + date.format(GiveawayDefinition.DRAW_FORMAT);
    }

    /** Date du tour en cours d'une série ; null si cette clé vient d'une autre série (draw-at changé) ou d'un tirage unique. */
    private static LocalDateTime roundDate(GiveawayDefinition giveaway, String key) {
        String start = giveaway.roundKey() + ROUND_SEPARATOR;
        if (key == null || !key.startsWith(start)) {
            return null;
        }
        try {
            return LocalDateTime.parse(key.substring(start.length()), GiveawayDefinition.DRAW_FORMAT);
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** L'heure qu'il est dans le fuseau des tirages. */
    public ZonedDateTime now() {
        return ZonedDateTime.now(zoneId);
    }

    private boolean isAhead(LocalDateTime date) {
        return date.atZone(zoneId).isAfter(now());
    }

    // ------------------------------------------------------------------ planification

    private void schedule(GiveawayDefinition giveaway) {
        cancelTask(giveaway.id());
        GiveawayState state = state(giveaway.id());
        if (!giveaway.enabled() || state.isDrawn()) {
            return;
        }
        ZonedDateTime date = state.getDrawAt().atZone(zoneId);
        ZonedDateTime now = now();
        if (!date.isAfter(now) && catchUpAt.isAfter(now)) {
            // Manqué pendant un arrêt : les joueurs ont le temps de revenir avant le tirage
            date = catchUpAt;
            plugin.getLogger().info("Giveaway " + giveaway.id() + " : tirage manqué pendant l'arrêt, rattrapé à " + date.format(timeFormat) + ".");
        }
        scheduleDraw(giveaway.id(), date);
    }

    private void scheduleDraw(String id, ZonedDateTime date) {
        // Attente découpée : un délai en ticks dérive dès que le serveur rame, on revérifie l'heure réelle au plus toutes les 10 minutes
        long ticks = Math.max(1L, Duration.between(now(), date).toMillis() / 50L);
        tasks.put(id, Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (now().isBefore(date)) {
                scheduleDraw(id, date);
            } else {
                draw(id, false);
            }
        }, Math.min(ticks, 12000L)));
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

    // ------------------------------------------------------------------ inscriptions

    public void handleJoin(Player player) {
        for (GiveawayDefinition giveaway : giveaways.values()) {
            enroll(player, giveaway, true);
        }
    }

    private void enrollOnline(GiveawayDefinition giveaway, boolean tell) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            enroll(player, giveaway, tell);
        }
    }

    /** Le giveaway accepte-t-il encore des participants ? */
    private boolean isOpen(GiveawayDefinition giveaway, GiveawayState state) {
        return giveaway.enabled() && !state.isDrawn() && isAhead(state.getDrawAt());
    }

    /**
     * Inscrit un joueur connecté s'il remplit les conditions.
     *
     * @param tell lui écrire, une seule fois par tour, qu'il participe ou que son compte est trop récent
     */
    private void enroll(Player player, GiveawayDefinition giveaway, boolean tell) {
        GiveawayState state = state(giveaway.id());
        UUID uuid = player.getUniqueId();
        if (!isOpen(giveaway, state) || state.getBlacklisted().contains(uuid)) {
            return;
        }
        boolean announce = tell && giveaway.announceOnJoin();
        if (state.getParticipants().contains(uuid)) {
            if (announce && state.getNotified().add(uuid)) {
                scheduleJoinMessage(uuid, giveaway, "join-already");
                scheduleSave();
            }
            return;
        }
        Refusal refusal = refusal(player, giveaway);
        if (refusal == null) {
            state.getParticipants().add(uuid);
            if (announce && state.getNotified().add(uuid)) {
                scheduleJoinMessage(uuid, giveaway, "join-added");
            }
            scheduleSave();
        } else if (refusal.tooRecent && announce && state.getTooRecent().add(uuid)) {
            // Ce message ne dit ni ce qui manque ni ce qui est exigé : un double compte saurait quoi faire.
            // Le staff a la vraie raison avec /shgiveaway check.
            scheduleJoinMessage(uuid, giveaway, "join-too-recent");
            scheduleSave();
        }
    }

    private void scheduleJoinMessage(UUID uuid, GiveawayDefinition giveaway, String key) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player player = Bukkit.getPlayer(uuid);
            GiveawayState state = state(giveaway.id());
            if (player != null && isOpen(giveaway, state)) {
                lines(key, giveaway, state.getDrawAt(), state.getParticipants().size(), List.of()).forEach(player::sendMessage);
                playSound(player, "sounds." + key);
            }
        }, giveaway.joinMessageDelaySeconds() * 20L);
    }

    /** Ce qui empêche un joueur de participer. */
    private enum Refusal {
        REQUIRED_PERMISSION(false),
        EXCLUDED(false),
        PLAYTIME(true),
        ACCOUNT_AGE(true);

        private final boolean tooRecent;

        Refusal(boolean tooRecent) {
            this.tooRecent = tooRecent;
        }
    }

    /** Première condition que ce joueur ne remplit pas, null s'il peut participer. Les droits et les groupes passent d'abord. */
    private Refusal refusal(Player player, GiveawayDefinition giveaway) {
        Refusal rights = rightsRefusal(player, giveaway);
        if (rights != null) {
            return rights;
        }
        if (giveaway.minPlaytimeMinutes() > 0 && played(player).toMinutes() < giveaway.minPlaytimeMinutes()) {
            return Refusal.PLAYTIME;
        }
        if (giveaway.minAccountAgeHours() > 0 && age(player).toHours() < giveaway.minAccountAgeHours()) {
            return Refusal.ACCOUNT_AGE;
        }
        return null;
    }

    private Refusal rightsRefusal(Player player, GiveawayDefinition giveaway) {
        for (String required : giveaway.requiredPermissions()) {
            if (!player.hasPermission(required)) {
                return Refusal.REQUIRED_PERMISSION;
            }
        }
        for (String excluded : giveaway.excludedPermissions()) {
            if (player.hasPermission(excluded)) {
                return Refusal.EXCLUDED;
            }
        }
        for (String group : giveaway.excludedGroups()) {
            if (permission.playerInGroup(player, group)) {
                return Refusal.EXCLUDED;
            }
        }
        return null;
    }

    private static Duration played(OfflinePlayer player) {
        return Duration.ofSeconds(player.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20L);
    }

    /** Temps écoulé depuis la première connexion, zéro si elle est inconnue. */
    private static Duration age(OfflinePlayer player) {
        long firstPlayed = player.getFirstPlayed();
        return firstPlayed <= 0L ? Duration.ZERO : Duration.between(Instant.ofEpochMilli(firstPlayed), Instant.now());
    }

    /**
     * Pour le staff : où en est un joueur face à un giveaway, condition par condition. Le temps de jeu d'un joueur absent se
     * lit dans ses fichiers, hors du fil principal : la réponse arrive alors un peu plus tard.
     */
    public void check(String id, String target, Consumer<List<String>> answer) {
        GiveawayDefinition giveaway = find(id);
        if (giveaway == null) {
            answer.accept(List.of(plugin.message("admin.not-found-id", "%id%", id)));
            return;
        }
        OfflinePlayer player = resolveTarget(target);
        if (player == null) {
            answer.accept(List.of(plugin.message("admin.player-not-found")));
            return;
        }
        GiveawayState state = state(giveaway.id());
        UUID uuid = player.getUniqueId();
        String status = state.getBlacklisted().contains(uuid) ? "admin.check-blacklisted"
            : state.getParticipants().contains(uuid) ? "admin.check-participant" : "admin.check-absent";
        List<String> lines = new ArrayList<>();
        lines.add(plugin.message("admin.check-header", "%player%", player.getName() == null ? target : player.getName(),
            "%id%", giveaway.id(), "%status%", plugin.message(status)));
        Player online = player.getPlayer();
        if (online == null) {
            lines.add(plugin.message("admin.check-rights-offline"));
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                checkTimes(player, giveaway, lines);
                plugin.onMain(() -> answer.accept(lines));
            });
            return;
        }
        Refusal rights = rightsRefusal(online, giveaway);
        lines.add(plugin.message(rights == null ? "admin.check-rights-ok"
            : rights == Refusal.EXCLUDED ? "admin.check-rights-excluded" : "admin.check-rights-missing"));
        checkTimes(online, giveaway, lines);
        answer.accept(lines);
    }

    private void checkTimes(OfflinePlayer player, GiveawayDefinition giveaway, List<String> lines) {
        Duration neededPlaytime = Duration.ofMinutes(giveaway.minPlaytimeMinutes());
        if (!neededPlaytime.isZero()) {
            Duration played = played(player);
            lines.add(plugin.message(played.compareTo(neededPlaytime) >= 0 ? "admin.check-playtime-ok" : "admin.check-playtime-short",
                "%value%", plugin.duration(played), "%needed%", plugin.duration(neededPlaytime)));
        }
        Duration neededAge = Duration.ofHours(giveaway.minAccountAgeHours());
        if (!neededAge.isZero()) {
            Duration age = age(player);
            lines.add(plugin.message(age.compareTo(neededAge) >= 0 ? "admin.check-age-ok" : "admin.check-age-short",
                "%value%", plugin.duration(age), "%needed%", plugin.duration(neededAge)));
        }
    }

    // ------------------------------------------------------------------ giveaways créés en jeu

    /** Identifiant libre fait à partir du nom du lot (« 10 diamants » donne 10-diamants, puis 10-diamants-2). */
    public String freeId(String name) {
        String base = simpleId(name);
        String id = base;
        for (int i = 2; giveaways.containsKey(id) || states.containsKey(id); i++) {
            id = base + "-" + i;
        }
        return id;
    }

    /** Lettres sans accent, chiffres et tirets : utilisable comme clé de fichier et dans une commande. */
    static String simpleId(String name) {
        String id = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        return id.isEmpty() ? "giveaway" : id;
    }

    /** Lance un giveaway créé en jeu : écrit dans giveaways.yml et ouvert tout de suite aux joueurs connectés. */
    public void create(GiveawayDefinition giveaway, String author) {
        giveaways.put(giveaway.id(), giveaway);
        publish();
        saveCreated();
        prepareRound(giveaway);
        enrollOnline(giveaway, true);
        schedule(giveaway);
        ActionLog.write(plugin, STAFF_LOG_FILE, "CREATE | giveaway=" + giveaway.id() + " | by=" + author + " | prize=" + giveaway.prizeDisplay()
            + " | winners=" + giveaway.winnersCount() + " | draw=" + giveaway.drawAt().format(GiveawayDefinition.DRAW_FORMAT)
            + (giveaway.weekly() ? " | weekly until " + (giveaway.repeatUntil() == null ? "stopped" : giveaway.repeatUntil()) : "")
            + " | rewards=" + giveaway.rewards().stream().map(reward -> reward.startsWith(PendingReward.ITEM) ? "item" : reward).toList());
    }

    /** Arrête un giveaway créé en jeu, sans tirage. Les lots déjà gagnés restent dus. */
    public StopResult stop(String id, String author) {
        GiveawayDefinition giveaway = find(id);
        if (giveaway == null) {
            return StopResult.NOT_FOUND;
        }
        if (!giveaway.createdInGame()) {
            return StopResult.IN_CONFIG;
        }
        if (!giveaway.enabled() || state(giveaway.id()).isDrawn()) {
            return StopResult.ALREADY_OVER;
        }
        cancelTask(giveaway.id());
        giveaways.put(giveaway.id(), giveaway.stopped());
        publish();
        saveCreated();
        ActionLog.write(plugin, STAFF_LOG_FILE, "STOP | giveaway=" + giveaway.id() + " | by=" + author);
        return StopResult.STOPPED;
    }

    /** Au démarrage : les giveaways créés en jeu, finis depuis longtemps et entièrement remis, sont oubliés. */
    private void forgetFinished() {
        Set<String> owed = new HashSet<>();
        pendingRewards.vue().values().forEach(rewards -> rewards.forEach(reward -> owed.add(reward.giveawayId())));
        LocalDateTime limit = now().toLocalDateTime().minusDays(DAYS_KEPT);
        List<String> old = giveaways.values().stream()
            .filter(giveaway -> giveaway.createdInGame() && !owed.contains(giveaway.id()))
            .filter(giveaway -> !giveaway.enabled() || state(giveaway.id()).isDrawn())
            .filter(giveaway -> state(giveaway.id()).getDrawAt().isBefore(limit))
            .map(GiveawayDefinition::id).toList();
        if (!old.isEmpty()) {
            old.forEach(giveaways::remove);
            old.forEach(states::remove);
            publish();
            saveCreated();
            saveData();
        }
    }

    /** Vrai tant que giveaways.yml, écrit sur un autre fil, est en retard sur ce que le plugin a en mémoire. */
    public boolean isCreatedFileLate() {
        return createdFile.enRetard();
    }

    private void saveCreated() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().setHeader(List.of(
            "Giveaways créés en jeu avec /shgiveaway create, avec les mêmes options que dans config.yml.",
            "reward-items : objets donnés à chaque gagnant, écrits par le plugin.",
            "Le plugin réécrit ce fichier. Après une modification à la main : /shgiveaway reload."));
        for (GiveawayDefinition giveaway : giveaways.values()) {
            if (giveaway.createdInGame()) {
                giveaway.write(yaml.createSection("giveaways." + giveaway.id()));
            }
        }
        plugin.setCreated(yaml);
        String text = yaml.saveToString();
        long number = createdFile.numero();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> writeCreated(number, text));
    }

    private void writeCreated(long number, String text) {
        try {
            createdFile.ecrire(number, text);
        } catch (IOException ex) {
            plugin.getLogger().severe("Impossible de sauvegarder " + SHGiveaway.CREATED_FILE + ": " + ex.getMessage());
        }
    }

    /** Ce que liront les joueurs connectés si ce giveaway est lancé maintenant ; celui qui lit participe, donc au moins un. */
    public List<String> preview(GiveawayDefinition giveaway) {
        return lines("join-added", giveaway, giveaway.drawAt(), Math.max(1, onlineParticipants(giveaway)), List.of());
    }

    /** Nombre de joueurs connectés qui participeraient tout de suite. */
    public int onlineParticipants(GiveawayDefinition giveaway) {
        return (int) Bukkit.getOnlinePlayers().stream().filter(player -> refusal(player, giveaway) == null).count();
    }

    // ------------------------------------------------------------------ tirage

    /** Un tirage déjà fait et enregistré, à annoncer. */
    private record Result(GiveawayDefinition giveaway, String roundKey, LocalDateTime drawAt, int participants, List<UUID> winners, List<String> names) {
    }

    /**
     * Tire un giveaway. Les gagnants, l'historique et les lots en attente sont écrits dans data.yml avant tout affichage :
     * le défilement, l'annonce et la remise viennent après et n'y changent rien, même si le serveur s'arrête au milieu.
     */
    public DrawResult draw(String id, boolean manual) {
        GiveawayDefinition giveaway = find(id);
        if (giveaway == null) {
            return DrawResult.NOT_FOUND;
        }
        GiveawayState state = state(giveaway.id());
        if (state.isDrawn()) {
            return DrawResult.ALREADY_DRAWN;
        }
        cancelTask(giveaway.id());
        if (manual) {
            plugin.getLogger().info("Giveaway " + giveaway.id() + " tiré manuellement.");
        }

        List<UUID> candidates = collectCandidates(giveaway, state);
        if (candidates.isEmpty()) {
            state.setDrawn(true);
            saveData();
            lines("no-participants", giveaway, state.getDrawAt(), 0, List.of()).forEach(Bukkit::broadcastMessage);
            playSoundForAll("sounds.no-participants", Set.of());
            continueSeries(giveaway, state.getRoundKey());
            return DrawResult.NO_PARTICIPANT;
        }

        List<UUID> winners = Tirage.choisir(candidates, giveaway.winnersCount(), ThreadLocalRandom.current());
        List<String> names = new ArrayList<>();
        // Un lot que le staff remet lui-même passe aussi par la file : le gagnant absent l'apprend à sa connexion
        List<String> rewards = giveaway.rewards().isEmpty() ? List.of(PendingReward.BY_STAFF) : giveaway.rewards();
        for (UUID winner : winners) {
            OfflinePlayer player = Bukkit.getOfflinePlayer(winner);
            names.add(player.getName() == null ? winner.toString() : player.getName());
            state.getWinners().add(winner);
            pendingRewards.ajouter(winner, giveaway.id(), rewards);
            ActionLog.write(plugin, WINNERS_LOG_FILE, "DRAW | giveaway=" + giveaway.id() + " | winner=" + printablePlayer(player)
                + " | participants=" + candidates.size() + " | online=" + player.isOnline());
        }
        appendHistoryEntry(giveaway, String.join(", ", names), winners.size());
        state.setDrawn(true);
        saveData();

        Result result = new Result(giveaway, state.getRoundKey(), state.getDrawAt(), candidates.size(), winners, names);
        showing.add(result);
        if (!animation.montrer(new HashSet<>(candidates), giveaway.prizeDisplay(), names, () -> finish(result), () -> announce(result))) {
            finish(result);
        }
        return DrawResult.DRAWN;
    }

    private List<UUID> collectCandidates(GiveawayDefinition giveaway, GiveawayState state) {
        List<UUID> candidates = new ArrayList<>();
        for (UUID uuid : state.getParticipants()) {
            if (state.getWinners().contains(uuid) || state.getBlacklisted().contains(uuid)) {
                continue;
            }
            // Un absent a été vérifié à sa connexion ; un joueur connecté l'est encore, ses droits ont pu changer depuis
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || rightsRefusal(player, giveaway) == null) {
                candidates.add(uuid);
            }
        }
        return candidates;
    }

    private void finish(Result result) {
        showing.remove(result);
        try {
            announce(result);
            deliver(result.winners());
        } finally {
            continueSeries(result.giveaway(), result.roundKey());
        }
    }

    private void announce(Result result) {
        lines("winner-announcement", result.giveaway(), result.drawAt(), result.participants(), result.names()).forEach(Bukkit::broadcastMessage);
        // Les gagnants ont leur propre son (winner-direct) : l'annonce ne sonne que pour les autres
        playSoundForAll("sounds.winner-announcement", new HashSet<>(result.winners()));
    }

    /** Une série repart après son tirage, si son tour est toujours celui qui vient d'être tiré (un rechargement a pu passer avant). */
    private void continueSeries(GiveawayDefinition drawn, String roundKey) {
        GiveawayDefinition giveaway = giveaways.get(drawn.id());
        GiveawayState state = states.get(drawn.id());
        if (giveaway == null || state == null || !giveaway.weekly() || !state.isDrawn() || !roundKey.equals(state.getRoundKey())) {
            return;
        }
        nextRound(giveaway, state);
        schedule(giveaway);
    }

    private void appendHistoryEntry(GiveawayDefinition giveaway, String winnersText, int winnersCount) {
        String entry = "&7[" + LocalDateTime.now(zoneId).format(LOG_DATE_FORMAT) + "] "
            + "&e" + giveaway.id()
            + " &8| &f" + giveaway.prizeDisplay()
            + " &8| &fGagnant(s): &e" + winnersCount
            + " &8| &f" + winnersText;
        historyEntries.add(0, entry);

        int max = Math.max(10, plugin.getConfig().getInt("settings.history-limit"));
        while (historyEntries.size() > max) {
            historyEntries.remove(historyEntries.size() - 1);
        }
    }

    // ------------------------------------------------------------------ remise des lots

    private void deliverPending() {
        deliver(List.copyOf(pendingRewards.vue().keySet()));
    }

    /**
     * Remet leurs lots à ceux de ces gagnants qui sont connectés et libres ; les autres les gardent en attente. Les files sont
     * retirées puis écrites dans data.yml avant la remise : un arrêt entre les deux ne redonne pas le même lot.
     */
    private void deliver(Collection<UUID> winners) {
        Map<Player, List<PendingReward>> ready = new LinkedHashMap<>();
        for (UUID winner : winners) {
            Player player = Bukkit.getPlayer(winner);
            if (player != null && pendingRewards.vue().containsKey(winner) && canReceive(player)) {
                ready.put(player, pendingRewards.reclamer(winner));
            }
        }
        if (ready.isEmpty()) {
            return;
        }
        saveData();
        ready.forEach((player, rewards) -> {
            try {
                deliver(player, rewards);
            } catch (RuntimeException ex) {
                // Un gagnant en échec n'empêche pas les suivants d'être servis
                plugin.getLogger().log(Level.SEVERE, "Remise interrompue pour " + player.getName() + ", lots : "
                    + rewards.stream().map(PendingReward::giveawayId).toList(), ex);
            }
        });
    }

    /** Un lot donné à un mort, en combat ou en mini-jeu pourrait se perdre avec un inventaire rendu ensuite : il attend. */
    private boolean canReceive(Player player) {
        return player.isOnline() && !player.isDead() && System.currentTimeMillis() - player.getLastLogin() >= LOGIN_MILLIS
            && showing.stream().noneMatch(result -> result.winners().contains(player.getUniqueId()))
            && Conditions.libre(plugin, player);
    }

    /** Donne au joueur tout ce qui l'attendait. */
    private void deliver(Player player, List<PendingReward> queue) {
        Map<String, List<PendingReward>> perGiveaway = new LinkedHashMap<>();
        for (PendingReward reward : queue) {
            perGiveaway.computeIfAbsent(reward.giveawayId(), ignore -> new ArrayList<>()).add(reward);
        }
        perGiveaway.forEach((id, rewards) -> {
            GiveawayDefinition giveaway = giveaways.get(id);
            if (giveaway != null) {
                // Le message part avant les commandes : celles qui donnent de l'argent écrivent leur propre ligne en dessous
                boolean byStaff = rewards.stream().allMatch(PendingReward::isByStaff);
                GiveawayState state = state(id);
                lines(byStaff ? "winner-personal-manual" : "winner-personal-online", giveaway, state.getDrawAt(),
                    state.getParticipants().size(), List.of(player.getName())).forEach(player::sendMessage);
            }
            for (PendingReward reward : rewards) {
                give(player, reward);
            }
            ActionLog.write(plugin, WINNERS_LOG_FILE, "DELIVER | giveaway=" + id + " | winner=" + printablePlayer(player) + " | rewards=" + rewards.size());
        });
        playSound(player, "sounds.winner-direct");
    }

    private void give(Player player, PendingReward reward) {
        if (reward.isByStaff()) {
            return;
        }
        if (reward.isItem()) {
            try {
                Dons.donner(player, ItemStack.deserializeBytes(Base64.getDecoder().decode(reward.itemData())));
            } catch (RuntimeException ex) {
                plugin.getLogger().severe("Objet illisible (giveaway " + reward.giveawayId() + "), à remettre à la main à "
                    + player.getName() + " : " + ex.getMessage());
            }
            return;
        }
        String command = reward.commandTemplate()
            .replace("%player%", player.getName())
            .replace("%uuid%", player.getUniqueId().toString());
        try {
            if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command)) {
                // La commande n'a rien fait (inconnue, mauvais arguments) : sans cette ligne la récompense serait perdue sans trace
                plugin.getLogger().warning("Commande de récompense sans effet (giveaway " + reward.giveawayId() + ") '" + command + "'.");
            }
        } catch (RuntimeException ex) {
            // Une commande en échec ne doit pas faire perdre les récompenses suivantes
            plugin.getLogger().warning("Commande de récompense en échec (giveaway " + reward.giveawayId() + ") '" + command + "' : " + ex.getMessage());
        }
    }

    private static String printablePlayer(OfflinePlayer player) {
        return (player.getName() == null ? "unknown" : player.getName()) + "(" + player.getUniqueId() + ")";
    }

    // ------------------------------------------------------------------ messages et sons

    /** Lignes d'un message destiné aux joueurs, remplies. {@code winners} est vide tant que rien n'est tiré. */
    private List<String> lines(String key, GiveawayDefinition giveaway, LocalDateTime drawAt, int participants, List<String> winners) {
        return plugin.messageList(key,
            "%giveaway_id%", giveaway.id(),
            "%prize%", giveaway.prizeDisplay(),
            "%amount%", String.valueOf(giveaway.winnersCount()),
            "%amount_text%", plugin.count(giveaway.winnersCount(), "winner"),
            "%draw_date%", drawAt.format(dateFormat),
            "%draw_time%", drawAt.format(timeFormat),
            "%time_left%", timeLeft(drawAt),
            "%participants%", SHGiveaway.number(participants),
            "%participants_text%", plugin.count(participants, "participant"),
            "%winner%", winners.isEmpty() ? "" : winners.getFirst(),
            "%winners%", String.join(", ", winners),
            "%winner_count%", String.valueOf(winners.size()));
    }

    /** Temps avant ce tirage, à la minute du dessus : « 1 jour » se lit encore ainsi quelques secondes plus tard. */
    private String timeLeft(LocalDateTime drawAt) {
        long seconds = Math.max(0, Duration.between(now(), drawAt.atZone(zoneId)).toSeconds());
        return plugin.duration(Duration.ofMinutes((seconds + 59) / 60));
    }

    /** Son pour tous les joueurs de ce serveur, sauf ceux de {@code skip}. */
    private void playSoundForAll(String path, Set<UUID> skip) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!skip.contains(player.getUniqueId())) {
                playSound(player, path);
            }
        }
    }

    /** Joue au joueur seul un son de config.yml. */
    public void playSound(Player player, String path) {
        FileConfiguration config = plugin.getConfig();
        if (!config.getBoolean(path + ".enabled")) {
            return;
        }
        String soundName = config.getString(path + ".sound", "");
        if (soundName.isBlank() || soundName.strip().equalsIgnoreCase("none")) {
            return;
        }
        Sound sound = sound(soundName);
        if (sound == null) {
            plugin.getLogger().warning("Son invalide pour '" + path + "': " + soundName);
            return;
        }
        player.playSound(player.getLocation(), sound, (float) config.getDouble(path + ".volume", 1.0D), (float) config.getDouble(path + ".pitch", 1.0D));
    }

    /** Son lu en config : ancien nom (ENTITY_PLAYER_LEVELUP) ou clé (minecraft:entity.player.levelup). */
    static Sound sound(String raw) {
        return NomsJeu.son(raw, null, null);
    }

    // ------------------------------------------------------------------ enregistrement

    /** Regroupe les écritures déclenchées par les connexions ; le texte du fichier est fait et écrit hors du fil principal. */
    private void scheduleSave() {
        if (saveTask != null) {
            return;
        }
        saveTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            saveTask = null;
            Donnees data = Donnees.copie(states, pendingRewards, historyEntries);
            long number = dataFile.numero();
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> writeData(number, data));
        }, 100L);
    }

    /** Écrit data.yml tout de suite : ce qui suit (annonce, remise d'un lot) ne doit pas être refait après un arrêt. */
    private void saveData() {
        if (saveTask != null) {
            saveTask.cancel();
            saveTask = null;
        }
        writeData(dataFile.numero(), Donnees.copie(states, pendingRewards, historyEntries));
    }

    private void writeData(long number, Donnees data) {
        try {
            dataFile.ecrire(number, data.texte());
        } catch (IOException ex) {
            plugin.getLogger().severe("Impossible de sauvegarder " + DATA_FILE + ": " + ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ commandes du staff

    public Collection<String> getGiveawayIds() {
        return published.keySet();
    }

    /** Giveaways créés en jeu et pas encore arrêtés. */
    public Collection<String> getStoppableIds() {
        return published.values().stream().filter(giveaway -> giveaway.createdInGame() && giveaway.enabled()).map(GiveawayDefinition::id).toList();
    }

    public String getStatus(String id) {
        GiveawayDefinition giveaway = find(id);
        if (giveaway == null) {
            return plugin.message("admin.not-found-id", "%id%", id);
        }
        GiveawayState state = state(giveaway.id());
        return plugin.message("admin.status-line", "%id%", giveaway.id(), "%participants%", String.valueOf(state.getParticipants().size()),
            "%blacklisted%", String.valueOf(state.getBlacklisted().size()), "%winners%", String.valueOf(state.getWinners().size()),
            "%drawn%", plugin.message(state.isDrawn() ? "admin.drawn-yes" : "admin.drawn-no"));
    }

    public List<String> getActiveGiveawaysView() {
        List<String> lines = new ArrayList<>();
        lines.add(plugin.message("admin.separator"));
        lines.add(plugin.message("admin.active-header"));
        List<GiveawayDefinition> active = giveaways.values().stream()
            .filter(giveaway -> giveaway.enabled() && !state(giveaway.id()).isDrawn())
            .sorted(Comparator.comparing(giveaway -> state(giveaway.id()).getDrawAt())).toList();
        if (active.isEmpty()) {
            lines.add(plugin.message("admin.active-empty"));
        }
        for (GiveawayDefinition giveaway : active) {
            GiveawayState state = state(giveaway.id());
            String repeat = !giveaway.weekly() ? "" : giveaway.repeatUntil() == null ? plugin.message("admin.active-weekly")
                : plugin.message("admin.active-weekly-until", "%date%", giveaway.repeatUntil().atStartOfDay().format(dateFormat));
            lines.add(plugin.message("admin.active-line", "%id%", giveaway.id(), "%prize%", giveaway.prizeDisplay(),
                "%draw_date%", state.getDrawAt().format(dateFormat), "%draw_time%", state.getDrawAt().format(timeFormat),
                "%participants%", String.valueOf(state.getParticipants().size()), "%repeat%", repeat));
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
        GiveawayDefinition giveaway = find(id);
        if (giveaway == null) {
            return List.of(plugin.message("admin.not-found-id", "%id%", id));
        }
        return buildUuidListView(plugin.message("admin.list-title-participants"), giveaway.id(), state(giveaway.id()).getParticipants(), page);
    }

    public List<String> getBlacklistView(String id, int page) {
        GiveawayDefinition giveaway = find(id);
        if (giveaway == null) {
            return List.of(plugin.message("admin.not-found-id", "%id%", id));
        }
        return buildUuidListView(plugin.message("admin.list-title-blacklist"), giveaway.id(), state(giveaway.id()).getBlacklisted(), page);
    }

    public AdminEditResult addParticipantManually(String id, String target) {
        return edit(id, target, (state, uuid) -> state.getBlacklisted().contains(uuid) ? AdminEditResult.BLACKLISTED
            : state.getParticipants().add(uuid) ? AdminEditResult.SUCCESS : AdminEditResult.ALREADY_PRESENT);
    }

    public AdminEditResult removeParticipantManually(String id, String target) {
        return edit(id, target, (state, uuid) -> {
            state.getNotified().remove(uuid);
            return state.getParticipants().remove(uuid) ? AdminEditResult.SUCCESS : AdminEditResult.NOT_PRESENT;
        });
    }

    public AdminEditResult blacklistPlayer(String id, String target) {
        return edit(id, target, (state, uuid) -> {
            if (!state.getBlacklisted().add(uuid)) {
                return AdminEditResult.ALREADY_BLACKLISTED;
            }
            state.getParticipants().remove(uuid);
            state.getNotified().remove(uuid);
            return AdminEditResult.SUCCESS;
        });
    }

    public AdminEditResult unblacklistPlayer(String id, String target) {
        return edit(id, target, (state, uuid) -> state.getBlacklisted().remove(uuid) ? AdminEditResult.SUCCESS : AdminEditResult.NOT_BLACKLISTED);
    }

    private AdminEditResult edit(String id, String target, BiFunction<GiveawayState, UUID, AdminEditResult> change) {
        GiveawayDefinition giveaway = find(id);
        if (giveaway == null) {
            return AdminEditResult.GIVEAWAY_NOT_FOUND;
        }
        OfflinePlayer player = resolveTarget(target);
        if (player == null) {
            return AdminEditResult.PLAYER_NOT_FOUND;
        }
        AdminEditResult result = change.apply(state(giveaway.id()), player.getUniqueId());
        if (result == AdminEditResult.SUCCESS) {
            saveData();
        }
        return result;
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
     * joueur déjà venu (majuscules ignorées dans les deux cas), sinon le nom tel qu'il est tapé. Jamais
     * Bukkit.getOfflinePlayer(nom), qui peut interroger Mojang et figer le serveur le temps de la réponse.
     */
    static OfflinePlayer joueur(String nom) {
        return premier(nom, Bukkit::getPlayerExact, Bukkit::getOfflinePlayerIfCached, tape -> Bukkit.getOfflinePlayer(horsLigne(tape)));
    }

    /** L'identifiant que le serveur donne à ce pseudo. */
    static UUID horsLigne(String nom) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + nom).getBytes(StandardCharsets.UTF_8));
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
            Map<String, Integer> perGiveaway = new TreeMap<>();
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
}
