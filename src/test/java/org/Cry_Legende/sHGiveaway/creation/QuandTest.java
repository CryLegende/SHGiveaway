package org.Cry_Legende.sHGiveaway.creation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Une date tapée par le staff est comprise comme il la dit, ou refusée avec la raison : jamais devinée. */
class QuandTest {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    /** Mercredi 23 décembre 2026, 15:10 à Paris. */
    private static final ZonedDateTime ICI = ZonedDateTime.of(2026, 12, 23, 15, 10, 30, 0, PARIS);

    @ParameterizedTest
    @CsvSource({
        "26/12/2026 20:30, 2026-12-26T20:30", "26/12/2026 à 20h30, 2026-12-26T20:30", "26/12/26 20h, 2026-12-26T20:00",
        "26/12 20:30, 2026-12-26T20:30", "le 26/12 à 20 h 30, 2026-12-26T20:30", "26.12 20:30, 2026-12-26T20:30",
        "2026-12-26 20:30, 2026-12-26T20:30", "26 décembre 20h30, 2026-12-26T20:30", "26 déc. 2026 à 20:30, 2026-12-26T20:30",
        "1er janvier 21h, 2027-01-01T21:00", "02/01 20:00, 2027-01-02T20:00", "14 février 2027 20:00, 2027-02-14T20:00",
        "samedi 20h30, 2026-12-26T20:30", "Samedi 26/12 20h, 2026-12-26T20:00", "samedi prochain à 20:00, 2026-12-26T20:00",
        "mercredi 20h, 2026-12-23T20:00", "mercredi 14h, 2026-12-30T14:00", "samedi soir 21h, 2026-12-26T21:00",
        "demain 21h, 2026-12-24T21:00", "après-demain à 18h15, 2026-12-25T18:15", "aujourd'hui 20:00, 2026-12-23T20:00",
        "ce soir 21h, 2026-12-23T21:00", "20:30, 2026-12-23T20:30", "20h30, 2026-12-23T20:30", "9h15, 2026-12-24T09:15",
        "dans 2h, 2026-12-23T17:10", "dans 2h30, 2026-12-23T17:40", "dans 3 jours, 2026-12-26T15:10", "3 jours, 2026-12-26T15:10",
        "90 min, 2026-12-23T16:40", "2 heures, 2026-12-23T17:10", "1 semaine, 2026-12-30T15:10", "1 semaine et 2 jours, 2027-01-01T15:10",
        "3j 12h, 2026-12-27T03:10", "3 j 12 h, 2026-12-27T03:10", "2 h 15 min, 2026-12-23T17:25", "DANS 45 MINUTES, 2026-12-23T15:55",
    })
    void compris(String saisie, LocalDateTime attendu) throws Quand.Refus {
        assertEquals(attendu, Quand.tirage(saisie, ICI), saisie);
    }

    @ParameterizedTest
    @CsvSource({
        "'', date-empty", "'   ', date-empty",
        "20h, hour-or-duration", "2 h, hour-or-duration",
        "26/12, hour-missing", "samedi, hour-missing", "26 décembre 2026, hour-missing",
        "20/12 20:00, date-past", "22/12/2026 20:00, date-past", "aujourd'hui 10h, date-past", "dans 0 min, date-past",
        "31/02/2027 20:00, day-unknown", "26/13 20:00, day-unknown", "29/02/2027 20h, day-unknown",
        "dimanche 26/12 20:00, day-mismatch",
        "bientôt, date-unreadable", "26/12 25:00, date-unreadable", "20:75, date-unreadable", "dans trois jours, date-unreadable",
        "12 patates 20:00, date-unreadable", "dans 2 lunes, date-unreadable",
        "dans 400 jours, date-too-far",
    })
    void refuseAvecLaRaison(String saisie, String cle) {
        assertEquals(cle, assertThrows(Quand.Refus.class, () -> Quand.tirage(saisie, ICI), saisie).cle(), saisie);
    }

    @Test
    void uneDureeSuitLHorlogeEnTraversantLeChangementDHeure() throws Quand.Refus {
        // Samedi 27 mars 2027 : on avance d'une heure dans la nuit. « Dans 24 h » est 24 heures plus tard, pas la même heure.
        ZonedDateTime veille = ZonedDateTime.of(2027, 3, 27, 20, 0, 0, 0, PARIS);
        assertEquals(LocalDateTime.of(2027, 3, 28, 21, 0), Quand.tirage("dans 24h", veille));
        assertEquals(LocalDateTime.of(2027, 3, 28, 20, 0), Quand.tirage("demain 20h", veille));
    }

    @Test
    void finDeSerie() throws Quand.Refus {
        LocalDate premier = LocalDate.of(2026, 12, 26);
        assertEquals(LocalDate.of(2027, 2, 28), Quand.jour("28/02/2027", premier));
        assertEquals(LocalDate.of(2027, 2, 28), Quand.jour("28 février", premier));
        assertEquals(LocalDate.of(2026, 12, 26), Quand.jour("26/12", premier));
        assertEquals("until-past", assertThrows(Quand.Refus.class, () -> Quand.jour("20/12/2026", premier)).cle());
        assertEquals("until-unreadable", assertThrows(Quand.Refus.class, () -> Quand.jour("jamais", premier)).cle());
    }
}
