package org.Cry_Legende.sHGiveaway;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Découpe une durée pour l'écrire en français : au plus deux unités qui se suivent, la minute étant la plus petite. */
public final class Durees {

    /** @param unite mot de la section words de messages.yml : day, hour ou minute */
    public record Partie(long nombre, String unite) {
    }

    private Durees() {
    }

    /** « 2 jours, 3 heures » pour 51 h 10 min ; « 2 jours » pour 48 h 10 min ; rien sous la minute. */
    public static List<Partie> parties(Duration duree) {
        long minutes = duree.toMinutes();
        List<Partie> toutes = List.of(new Partie(minutes / 1440, "day"), new Partie(minutes / 60 % 24, "hour"), new Partie(minutes % 60, "minute"));
        List<Partie> gardees = new ArrayList<>(2);
        for (Partie partie : toutes) {
            if (gardees.size() == 2 || partie.nombre() == 0 && !gardees.isEmpty()) break;
            if (partie.nombre() > 0) gardees.add(partie);
        }
        return gardees;
    }
}
