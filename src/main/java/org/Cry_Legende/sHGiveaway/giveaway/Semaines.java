package org.Cry_Legende.sHGiveaway.giveaway;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

/**
 * Dates d'un giveaway répété chaque semaine : toujours le même jour et la même heure à l'horloge du fuseau, l'heure d'été
 * et l'heure d'hiver n'y changent rien.
 */
public final class Semaines {

    private Semaines() {
    }

    /**
     * Premier tirage de la série après cet instant.
     *
     * @param premier premier tirage de la série
     * @param fin     dernier jour où un tirage est permis, null pour une série sans fin
     * @return null si la série est finie
     */
    public static LocalDateTime apres(LocalDateTime premier, LocalDate fin, ZonedDateTime instant) {
        LocalDateTime date = premier.plusWeeks(Math.max(0, ChronoUnit.WEEKS.between(premier, instant.toLocalDateTime())));
        while (!date.atZone(instant.getZone()).isAfter(instant)) {
            date = date.plusWeeks(1);
        }
        return fin != null && date.toLocalDate().isAfter(fin) ? null : date;
    }

    /** Nombre de tirages de la série, du premier à son dernier jour compris. */
    public static long nombre(LocalDateTime premier, LocalDate fin) {
        return ChronoUnit.WEEKS.between(premier.toLocalDate(), fin) + 1;
    }
}
