package org.Cry_Legende.sHGiveaway.giveaway;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DonneesTest {

    private static final UUID ANA = UUID.fromString("4a5a1d51-3c6e-3f3e-9d5b-0a1b2c3d4e5f");
    private static final UUID BOB = UUID.fromString("5b6b2e62-4d7f-3a4f-8e6c-1b2c3d4e5f6a");

    /** Un data.yml écrit avant la répétition et les comptes trop récents. */
    private static final String ANCIEN = """
        giveaways:
          vipelite:
            participants:
            - 4a5a1d51-3c6e-3f3e-9d5b-0a1b2c3d4e5f
            - 5b6b2e62-4d7f-3a4f-8e6c-1b2c3d4e5f6a
            winners:
            - 5b6b2e62-4d7f-3a4f-8e6c-1b2c3d4e5f6a
            notified:
            - 4a5a1d51-3c6e-3f3e-9d5b-0a1b2c3d4e5f
            blacklisted: []
            round-key: 2026-04-26 20:00
            drawn: true
        pending-rewards:
          5b6b2e62-4d7f-3a4f-8e6c-1b2c3d4e5f6a:
          - vipelite||lp user %player% parent add vipelite
        history:
        - '&7[2026-04-26 20:00:00] &evipelite &8| &fgrade VipElite'
        """;

    private final Map<String, GiveawayState> etats = new LinkedHashMap<>();
    private final FileRecompenses lots = new FileRecompenses();
    private final List<String> historique = new ArrayList<>();

    private void lire(String texte) throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(texte);
        Donnees.lire(yaml, etats, lots, historique);
    }

    @Test
    void ancienFichierRepris() throws Exception {
        lire(ANCIEN);
        verifierAncien();
        // Puis réécrit et relu : rien n'a changé
        String ecrit = Donnees.copie(etats, lots, historique).texte();
        etats.clear();
        lots.reclamer(BOB);
        historique.clear();
        lire(ecrit);
        verifierAncien();
    }

    private void verifierAncien() {
        GiveawayState etat = etats.get("vipelite");
        assertEquals(2, etat.getParticipants().size());
        assertTrue(etat.getWinners().contains(BOB));
        assertTrue(etat.getNotified().contains(ANA));
        assertTrue(etat.getTooRecent().isEmpty());
        assertTrue(etat.isDrawn());
        assertEquals("2026-04-26 20:00", etat.getRoundKey());
        assertEquals(List.of(new PendingReward("vipelite", "lp user %player% parent add vipelite")), lots.vue().get(BOB));
        assertEquals(List.of("&7[2026-04-26 20:00:00] &evipelite &8| &fgrade VipElite"), historique);
    }

    @Test
    void objetEtLotDuStaffEnAttente() throws Exception {
        String octets = "H4sIAAAAAAAA/+NiYOBkYCrKz0xhYGBkAAAAAAD//w==".repeat(40);
        GiveawayState etat = new GiveawayState();
        etat.getTooRecent().add(ANA);
        etat.setRoundKey("2026-12-26 20:30#2027-01-02 20:30");
        etats.put("epee", etat);
        lots.ajouter(ANA, "epee", List.of(PendingReward.ITEM + octets));
        lots.ajouter(ANA, "nitro", List.of(PendingReward.BY_STAFF));

        String ecrit = Donnees.copie(etats, lots, historique).texte();
        etats.clear();
        lots.reclamer(ANA);
        lire(ecrit);

        assertTrue(etats.get("epee").getTooRecent().contains(ANA));
        assertEquals("2026-12-26 20:30#2027-01-02 20:30", etats.get("epee").getRoundKey());
        List<PendingReward> attente = lots.reclamer(ANA);
        assertEquals(2, attente.size());
        assertTrue(attente.getFirst().isItem());
        assertEquals(octets, attente.getFirst().itemData());
        assertTrue(attente.getLast().isByStaff());
    }
}
