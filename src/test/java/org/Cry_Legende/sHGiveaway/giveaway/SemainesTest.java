package org.Cry_Legende.sHGiveaway.giveaway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import org.junit.jupiter.api.Test;

class SemainesTest {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final LocalDateTime PREMIER = LocalDateTime.of(2026, 12, 27, 20, 0); // un dimanche

    private static ZonedDateTime a(int annee, int mois, int jour, int heure, int minute) {
        return ZonedDateTime.of(annee, mois, jour, heure, minute, 0, 0, PARIS);
    }

    @Test
    void memeJourEtMemeHeureChaqueSemaine() {
        assertEquals(PREMIER, Semaines.apres(PREMIER, null, a(2026, 12, 23, 10, 0)), "avant la série : le premier");
        assertEquals(PREMIER, Semaines.apres(PREMIER, null, a(2026, 12, 27, 19, 59)));
        assertEquals(PREMIER.plusWeeks(1), Semaines.apres(PREMIER, null, a(2026, 12, 27, 20, 0)), "à l'heure pile : le suivant");
        assertEquals(PREMIER.plusWeeks(1), Semaines.apres(PREMIER, null, a(2027, 1, 3, 19, 0)));
    }

    @Test
    void troisSemainesDArretNeFontQuUnSautAuProchain() {
        assertEquals(LocalDateTime.of(2027, 1, 24, 20, 0), Semaines.apres(PREMIER, null, a(2027, 1, 18, 9, 0)));
    }

    /** L'heure affichée ne bouge pas ; l'écart réel entre deux tirages est d'une heure de moins au printemps, de plus en automne. */
    @Test
    void changementDHeureCompris() {
        LocalDateTime avant = LocalDateTime.of(2027, 3, 21, 20, 0);
        LocalDateTime apres = Semaines.apres(PREMIER, null, avant.atZone(PARIS));
        assertEquals(LocalDateTime.of(2027, 3, 28, 20, 0), apres);
        assertEquals(7 * 24 - 1, java.time.Duration.between(avant.atZone(PARIS), apres.atZone(PARIS)).toHours());

        LocalDateTime octobre = Semaines.apres(PREMIER, null, a(2027, 10, 25, 0, 0));
        assertEquals(LocalDateTime.of(2027, 10, 31, 20, 0), octobre);
        assertEquals(7 * 24 + 1, java.time.Duration.between(octobre.minusWeeks(1).atZone(PARIS), octobre.atZone(PARIS)).toHours());
    }

    @Test
    void laSerieSArreteASaDateDeFinComprise() {
        LocalDate fin = LocalDate.of(2027, 1, 10);
        assertEquals(LocalDateTime.of(2027, 1, 10, 20, 0), Semaines.apres(PREMIER, fin, a(2027, 1, 4, 0, 0)));
        assertNull(Semaines.apres(PREMIER, fin, a(2027, 1, 10, 20, 0)));
        assertEquals(3, Semaines.nombre(PREMIER, fin));
        assertEquals(1, Semaines.nombre(PREMIER, LocalDate.of(2026, 12, 27)));
    }
}
