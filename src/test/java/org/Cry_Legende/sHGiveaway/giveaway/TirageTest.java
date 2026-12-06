package org.Cry_Legende.sHGiveaway.giveaway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class TirageTest {

    private static List<UUID> candidats(int n) {
        List<UUID> liste = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            liste.add(UUID.randomUUID());
        }
        return liste;
    }

    @Test
    void gagnantsDistinctsEtParmiLesCandidats() {
        List<UUID> candidats = candidats(20);
        for (long graine = 0; graine < 50; graine++) {
            List<UUID> gagnants = Tirage.choisir(candidats, 5, new Random(graine));
            assertEquals(5, gagnants.size());
            assertEquals(5, new HashSet<>(gagnants).size(), "aucun gagnant en double");
            assertTrue(candidats.containsAll(gagnants));
        }
    }

    @Test
    void jamaisPlusDeGagnantsQueDeCandidats() {
        List<UUID> candidats = candidats(3);
        assertEquals(3, Tirage.choisir(candidats, 10, new Random(1)).size());
        assertTrue(Tirage.choisir(List.of(), 2, new Random(1)).isEmpty());
        assertTrue(Tirage.choisir(candidats, 0, new Random(1)).isEmpty());
        assertTrue(Tirage.choisir(candidats, -4, new Random(1)).isEmpty());
    }

    @Test
    void laListeDesCandidatsNEstPasModifiee() {
        List<UUID> candidats = candidats(8);
        List<UUID> copie = new ArrayList<>(candidats);
        Tirage.choisir(candidats, 3, new Random(7));
        assertEquals(copie, candidats);
    }

    @Test
    void chaqueCandidatPeutGagner() {
        List<UUID> candidats = candidats(4);
        Set<UUID> vus = new HashSet<>();
        Random hasard = new Random(42);
        for (int i = 0; i < 200; i++) {
            vus.addAll(Tirage.choisir(candidats, 1, hasard));
        }
        assertEquals(4, vus.size());
    }
}
