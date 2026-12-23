package org.Cry_Legende.sHGiveaway.giveaway;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefilementTest {

    @Test
    void ralentitJusquAlaFin() {
        int[] instants = Defilement.instants(110, 22);
        assertEquals(23, instants.length);
        assertEquals(0, instants[0]);
        assertEquals(110, instants[22]);
        int avant = 0;
        for (int i = 1; i <= 22; i++) {
            int ecart = instants[i] - instants[i - 1];
            // À un tick près : les écarts sont arrondis
            assertTrue(ecart >= 1 && ecart >= avant - 1, "écart " + i + " : " + ecart + " après " + avant);
            avant = ecart;
        }
        assertTrue(instants[1] <= 3, "départ rapide");
        assertTrue(instants[22] - instants[21] >= 15, "arrivée lente");
    }

    @Test
    void dureeTropCourtePourTantDePseudos() {
        int[] instants = Defilement.instants(20, 40);
        for (int i = 1; i < instants.length; i++) {
            assertTrue(instants[i] > instants[i - 1]);
        }
    }

    @Test
    void leDernierPseudoNEstPasLeGagnant() {
        for (int nombre = 4; nombre < 30; nombre++) {
            List<String> suite = Defilement.suite(List.of("Ana", "Bob", "Cleo", "Dan"), "Bob", nombre);
            assertEquals(nombre, suite.size());
            assertNotEquals("Bob", suite.getLast());
            assertTrue(suite.contains("Bob"), "le gagnant passe parmi les autres");
        }
        assertEquals(List.of(), Defilement.suite(List.of(), "Bob", 10));
    }

    @ParameterizedTest
    @CsvSource({
        "10 diamants, 10 diamants",
        "&6Grade &lVipElite, Grade VipElite",
        "'10 clés de la Box Légendaire et 5 000 Flocons', '10 clés de la Box Légendaire…'"})
    void leLotTientDansLeSousTitre(String lot, String attendu) {
        assertEquals(attendu, Defilement.court(lot));
        assertTrue(Defilement.court(lot).length() <= 30);
    }
}
