package org.Cry_Legende.sHGiveaway.giveaway;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.DateTimeException;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Un format de date qui ne sait pas écrire une date de tirage est refusé au chargement, pas au moment de donner un lot. */
class FormatTest {

    @Test
    void lesFormatsHabituelsPassent() {
        LocalDateTime tirage = LocalDateTime.of(2027, 1, 1, 20, 0);
        assertEquals("01/01/2027", tirage.format(GiveawayManager.format("dd/MM/yyyy")));
        assertEquals("20:00", tirage.format(GiveawayManager.format("HH:mm")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"HH:mm z", "dd/MM/yyyy XXX", "HH:mm VV"})
    void unFormatQuiDemandeUnFuseauEstRefuse(String modele) {
        assertThrows(DateTimeException.class, () -> GiveawayManager.format(modele));
    }
}
