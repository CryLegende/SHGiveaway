package org.Cry_Legende.sHGiveaway.giveaway;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Un giveaway tel qu'il est écrit dans config.yml, ou dans giveaways.yml pour ceux qui sont créés en jeu.
 *
 * @param createdInGame vient de giveaways.yml, que le plugin écrit lui-même
 * @param drawAt        date du tirage, ou du premier tirage d'une série
 * @param weekly        repart seul chaque semaine, même jour et même heure
 * @param repeatUntil   dernier jour où la série peut tirer, null pour une série sans fin
 * @param rewards       lots de chaque gagnant : commandes et objets (voir {@link PendingReward})
 */
public record GiveawayDefinition(
    String id,
    boolean enabled,
    boolean createdInGame,
    String prizeDisplay,
    int winnersCount,
    LocalDateTime drawAt,
    String roundKey,
    boolean weekly,
    LocalDate repeatUntil,
    boolean announceOnJoin,
    int joinMessageDelaySeconds,
    List<String> excludedGroups,
    List<String> excludedPermissions,
    List<String> requiredPermissions,
    int minPlaytimeMinutes,
    int minAccountAgeHours,
    List<String> rewards
) {

    /** Format de draw-at et de round-key, tel que le plugin l'écrit. */
    public static final DateTimeFormatter DRAW_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    /** Formats lus dans les fichiers : celui du plugin, et la date écrite à la française. */
    private static final DateTimeFormatter DRAW_READ = DateTimeFormatter.ofPattern("[yyyy-MM-dd][dd/MM/yyyy] HH:mm");
    private static final DateTimeFormatter DAY_READ = DateTimeFormatter.ofPattern("[yyyy-MM-dd][dd/MM/yyyy]");
    private static final String WEEKLY = "weekly";

    /** @throws IllegalArgumentException si une valeur ne se lit pas ; le message dit laquelle et ce qui est attendu */
    static GiveawayDefinition read(String id, ConfigurationSection g, boolean createdInGame) {
        String repeat = g.getString("repeat", "none").strip().toLowerCase(Locale.ROOT);
        if (!repeat.equals(WEEKLY) && !repeat.equals("none")) {
            throw new IllegalArgumentException("repeat « " + repeat + " » inconnu (weekly ou none)");
        }
        LocalDateTime drawAt;
        try {
            drawAt = LocalDateTime.parse(text(g, "draw-at"), DRAW_READ);
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("draw-at « " + text(g, "draw-at") + " » n'est pas une date (aaaa-MM-jj HH:mm)");
        }
        LocalDate until = null;
        if (!text(g, "repeat-until").isEmpty()) {
            try {
                until = LocalDate.parse(text(g, "repeat-until"), DAY_READ);
            } catch (DateTimeException e) {
                throw new IllegalArgumentException("repeat-until « " + text(g, "repeat-until") + " » n'est pas une date (aaaa-MM-jj)");
            }
        }
        List<String> rewards = new ArrayList<>(g.getStringList("reward-commands"));
        for (String item : g.getStringList("reward-items")) {
            rewards.add(PendingReward.ITEM + item);
        }
        String key = text(g, "round-key");
        return new GiveawayDefinition(id.toLowerCase(Locale.ROOT), g.getBoolean("enabled", false), createdInGame,
            g.getString("prize-display", id), Math.max(1, g.getInt("winners", 1)), drawAt, key.isEmpty() ? text(g, "draw-at") : key,
            repeat.equals(WEEKLY), until, g.getBoolean("announce-on-join", true), Math.max(0, g.getInt("join-message-delay-seconds", 3)),
            List.copyOf(g.getStringList("excluded-groups")), List.copyOf(g.getStringList("excluded-permissions")),
            List.copyOf(g.getStringList("required-permissions")), Math.max(0, g.getInt("min-playtime-minutes", 0)),
            Math.max(0, g.getInt("min-account-age-hours", 0)), List.copyOf(rewards));
    }

    /** Écrit ce giveaway dans giveaways.yml, avec les mêmes options que dans config.yml. */
    void write(ConfigurationSection g) {
        g.set("enabled", enabled);
        g.set("prize-display", prizeDisplay);
        g.set("winners", winnersCount);
        g.set("draw-at", drawAt.format(DRAW_FORMAT));
        if (!roundKey.equals(drawAt.format(DRAW_FORMAT))) g.set("round-key", roundKey);
        g.set("repeat", weekly ? WEEKLY : "none");
        if (repeatUntil != null) g.set("repeat-until", repeatUntil.toString());
        g.set("announce-on-join", announceOnJoin);
        g.set("join-message-delay-seconds", joinMessageDelaySeconds);
        g.set("min-playtime-minutes", minPlaytimeMinutes);
        g.set("min-account-age-hours", minAccountAgeHours);
        g.set("required-permissions", requiredPermissions);
        g.set("excluded-groups", excludedGroups);
        g.set("excluded-permissions", excludedPermissions);
        List<String> commands = new ArrayList<>();
        List<String> items = new ArrayList<>();
        for (String reward : rewards) {
            if (reward.startsWith(PendingReward.ITEM)) items.add(reward.substring(PendingReward.ITEM.length()));
            else commands.add(reward);
        }
        g.set("reward-commands", commands);
        if (!items.isEmpty()) g.set("reward-items", items);
    }

    GiveawayDefinition stopped() {
        return with(id, false);
    }

    public GiveawayDefinition withId(String id) {
        return with(id, enabled);
    }

    private GiveawayDefinition with(String id, boolean enabled) {
        return new GiveawayDefinition(id, enabled, createdInGame, prizeDisplay, winnersCount, drawAt, roundKey, weekly, repeatUntil,
            announceOnJoin, joinMessageDelaySeconds, excludedGroups, excludedPermissions, requiredPermissions, minPlaytimeMinutes,
            minAccountAgeHours, rewards);
    }

    /** Cet objet comme lot de {@link #rewards}, avec sa quantité et tout ce qu'il porte. */
    public static String itemReward(ItemStack item) {
        return PendingReward.ITEM + Base64.getEncoder().encodeToString(item.serializeAsBytes());
    }

    /** Une date écrite sans guillemets est lue par YAML comme une date, pas comme un texte : même résultat ici. */
    private static String text(ConfigurationSection g, String key) {
        Object value = g.get(key);
        if (value instanceof Date date) {
            return date.toInstant().atZone(ZoneOffset.UTC).toLocalDate().toString();
        }
        return value == null ? "" : value.toString().strip();
    }
}
