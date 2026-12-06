package org.Cry_Legende.sHGiveaway.giveaway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class FileRecompensesTest {

    private final UUID joueur = UUID.randomUUID();

    @Test
    void uneRecompenseNEstReclameQuUneFois() {
        FileRecompenses file = new FileRecompenses();
        file.ajouter(joueur, "vip", List.of("lp user %player% parent add vip", "give %player% diamond 3"));

        List<PendingReward> premiere = file.reclamer(joueur);
        assertEquals(2, premiere.size());
        assertEquals("vip", premiere.get(0).giveawayId());
        assertEquals("lp user %player% parent add vip", premiere.get(0).commandTemplate());

        assertTrue(file.reclamer(joueur).isEmpty(), "la file est vide une fois réclamée");
        assertTrue(file.vue().isEmpty());
    }

    @Test
    void lesRecompensesDeGiveawaysDifferentsSAdditionnent() {
        FileRecompenses file = new FileRecompenses();
        file.ajouter(joueur, "a", List.of("cmd a"));
        file.ajouter(joueur, "b", List.of("cmd b1", "cmd b2"));
        assertEquals(3, file.reclamer(joueur).size());
    }

    @Test
    void sansCommandeRienNEstMisEnFile() {
        FileRecompenses file = new FileRecompenses();
        file.ajouter(joueur, "a", List.of());
        assertTrue(file.vue().isEmpty());
        assertTrue(file.reclamer(joueur).isEmpty());
    }

    @Test
    void ecritureEtRelecturePourLeFichierDeDonnees() {
        FileRecompenses source = new FileRecompenses();
        // Une commande qui contient elle-même le séparateur : seule la première occurrence coupe
        source.ajouter(joueur, "vip", List.of("say a||b", "give %player% stone 1"));
        UUID autre = UUID.randomUUID();
        source.ajouter(autre, "noel", List.of("crate give %player% noel 1"));

        FileRecompenses relu = new FileRecompenses();
        source.serialiser().forEach((uuid, lignes) -> relu.charger(UUID.fromString(uuid), lignes));

        assertEquals(source.reclamer(joueur), relu.reclamer(joueur));
        assertEquals(source.reclamer(autre), relu.reclamer(autre));
    }

    @Test
    void ligneMalFormeeIgnoree() {
        FileRecompenses file = new FileRecompenses();
        file.charger(joueur, List.of("sans separateur", "vip||give %player% stone 1"));
        List<PendingReward> file1 = file.reclamer(joueur);
        assertEquals(1, file1.size());
        assertEquals("vip", file1.get(0).giveawayId());
    }
}
