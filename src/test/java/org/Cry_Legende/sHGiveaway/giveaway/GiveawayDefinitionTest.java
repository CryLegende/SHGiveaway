package org.Cry_Legende.sHGiveaway.giveaway;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GiveawayDefinitionTest {

    /** Le giveaway d'une configuration écrite avant la répétition se lit comme avant. */
    @Test
    void configurationSansLesOptionsNouvelles() throws Exception {
        GiveawayDefinition lu = lire("""
            enabled: true
            prize-display: "grade VipElite"
            winners: 1
            draw-at: "2026-04-26 20:00"
            join-message-delay-seconds: 4
            announce-on-join: true
            min-playtime-minutes: 180
            min-account-age-hours: 48
            required-permissions:
            excluded-groups:
              - "VipElite"
            excluded-permissions:
              - "group.vipelite"
            reward-commands:
              - "lp user %player% parent add vipelite"
            """);
        assertEquals("vipelite", lu.id());
        assertTrue(lu.enabled());
        assertFalse(lu.weekly());
        assertNull(lu.repeatUntil());
        assertEquals("2026-04-26 20:00", lu.roundKey());
        assertEquals(LocalDateTime.of(2026, 4, 26, 20, 0), lu.drawAt());
        assertEquals(List.of("lp user %player% parent add vipelite"), lu.rewards());
        assertEquals(List.of(), lu.requiredPermissions());
        assertEquals(List.of("VipElite"), lu.excludedGroups());
    }

    @Test
    void ceQuiEstEcritSeRelitPareil() throws Exception {
        GiveawayDefinition cree = new GiveawayDefinition("10-diamants", true, true, "&b10 diamants", 3, LocalDateTime.of(2026, 12, 26, 20, 30),
            "2026-12-26 20:30", true, LocalDate.of(2027, 2, 27), true, 4, List.of("Staff"), List.of("group.staff"), List.of("opale.joueur"), 60, 24,
            List.of("give %player% diamond 10", PendingReward.ITEM + "SDRzSUFBQUE="));
        YamlConfiguration yaml = new YamlConfiguration();
        cree.write(yaml.createSection("giveaways.10-diamants"));
        YamlConfiguration relu = new YamlConfiguration();
        relu.loadFromString(yaml.saveToString());
        assertEquals(cree, GiveawayDefinition.read("10-diamants", relu.getConfigurationSection("giveaways.10-diamants"), true));

        GiveawayDefinition arrete = cree.stopped();
        assertFalse(arrete.enabled());
        assertEquals(cree, new GiveawayDefinition(arrete.id(), true, true, arrete.prizeDisplay(), arrete.winnersCount(), arrete.drawAt(), arrete.roundKey(),
            arrete.weekly(), arrete.repeatUntil(), arrete.announceOnJoin(), arrete.joinMessageDelaySeconds(), arrete.excludedGroups(),
            arrete.excludedPermissions(), arrete.requiredPermissions(), arrete.minPlaytimeMinutes(), arrete.minAccountAgeHours(), arrete.rewards()));
        assertEquals("autre", cree.withId("autre").id());
        assertTrue(cree.withId("autre").enabled());
    }

    @ParameterizedTest
    @CsvSource({
        "\"2027-02-28\"",
        "2027-02-28",
        "28/02/2027",
        "\"28/02/2027\""})
    void dernierJourAvecOuSansGuillemets(String valeur) throws Exception {
        assertEquals(LocalDate.of(2027, 2, 28), lire("draw-at: 26/12/2026 20:30\nrepeat: weekly\nrepeat-until: " + valeur + "\n").repeatUntil());
    }

    @ParameterizedTest
    @CsvSource({
        "'draw-at: samedi', draw-at",
        "'enabled: true', draw-at",
        "'draw-at: \"2026-12-26 20:30\"\nrepeat: daily', repeat",
        "'draw-at: \"2026-12-26 20:30\"\nrepeat-until: bientôt', repeat-until"})
    void uneValeurFausseEstNommee(String texte, String option) {
        String message = assertThrows(IllegalArgumentException.class, () -> lire(texte)).getMessage();
        assertTrue(message.startsWith(option), message);
    }

    @ParameterizedTest
    @CsvSource({
        "10 diamants, 10-diamants",
        "Épée du Désert !, epee-du-desert",
        "'  Clés   Légendaires ', cles-legendaires",
        "🎁, giveaway"})
    void identifiantUtilisableDansUneCommande(String nom, String attendu) {
        assertEquals(attendu, GiveawayManager.simpleId(nom));
    }

    private static GiveawayDefinition lire(String texte) throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(texte);
        return GiveawayDefinition.read("VipElite", yaml, false);
    }
}
