package org.Cry_Legende.sHGiveaway;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DureesTest {

    @ParameterizedTest
    @CsvSource({
        "PT0S, ''",
        "PT59S, ''",
        "PT1M, 1 minute",
        "PT59M59S, 59 minute",
        "PT1H, 1 hour",
        "PT3H20M, 3 hour 20 minute",
        "PT24H, 1 day",
        "PT24H5M, 1 day",
        "PT51H10M, 2 day 3 hour",
        "PT720H, 30 day"})
    void auPlusDeuxUnitesQuiSeSuivent(String duree, String attendu) {
        assertEquals(attendu, Durees.parties(Duration.parse(duree)).stream()
            .map(partie -> partie.nombre() + " " + partie.unite()).collect(Collectors.joining(" ")));
    }

    @ParameterizedTest
    @CsvSource({"0, 0", "999, 999", "1000, 1 000", "12345678, 12 345 678"})
    void nombresParGroupesDeTrois(long nombre, String attendu) {
        assertEquals(attendu, SHGiveaway.number(nombre));
    }
}
