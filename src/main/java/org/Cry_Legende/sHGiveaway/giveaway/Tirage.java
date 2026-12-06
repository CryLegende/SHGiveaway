package org.Cry_Legende.sHGiveaway.giveaway;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/** Choix des gagnants parmi les candidats : au hasard, sans doublon, jamais plus que de candidats. */
final class Tirage {

    private Tirage() {
    }

    static List<UUID> choisir(List<UUID> candidats, int nombre, Random hasard) {
        List<UUID> melanges = new ArrayList<>(candidats);
        Collections.shuffle(melanges, hasard);
        return new ArrayList<>(melanges.subList(0, Math.max(0, Math.min(nombre, melanges.size()))));
    }
}
