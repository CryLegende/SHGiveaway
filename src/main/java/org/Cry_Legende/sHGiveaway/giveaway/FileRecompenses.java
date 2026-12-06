package org.Cry_Legende.sHGiveaway.giveaway;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Récompenses de gagnants pas encore données (mode local), par joueur. Tout ce que le tirage accorde passe par ici,
 * gagnant connecté ou non : {@link #reclamer} retire et rend la file d'un joueur d'un seul coup, donc une commande de
 * récompense n'est remise qu'une fois, et le contenu de la file est ce qui est écrit dans data.yml avant toute remise.
 */
final class FileRecompenses {

    private static final String SEPARATEUR = "||";

    private final Map<UUID, List<PendingReward>> parJoueur = new LinkedHashMap<>();

    /** Met en file les commandes d'un giveaway pour un gagnant. */
    void ajouter(UUID joueur, String giveawayId, Collection<String> commandes) {
        if (commandes.isEmpty()) {
            return;
        }
        List<PendingReward> file = parJoueur.computeIfAbsent(joueur, ignore -> new ArrayList<>());
        for (String commande : commandes) {
            file.add(new PendingReward(giveawayId, commande));
        }
    }

    /** Retire et rend la file du joueur ; vide s'il n'a rien à recevoir. */
    List<PendingReward> reclamer(UUID joueur) {
        List<PendingReward> file = parJoueur.remove(joueur);
        return file == null ? List.of() : file;
    }

    /** Vue en lecture seule, pour la commande {@code pending}. */
    Map<UUID, List<PendingReward>> vue() {
        return Collections.unmodifiableMap(parJoueur);
    }

    /** Lignes à écrire dans data.yml : une liste « giveaway||commande » par joueur. */
    Map<String, List<String>> serialiser() {
        Map<String, List<String>> lignes = new LinkedHashMap<>();
        for (Map.Entry<UUID, List<PendingReward>> entree : parJoueur.entrySet()) {
            List<String> liste = new ArrayList<>(entree.getValue().size());
            for (PendingReward recompense : entree.getValue()) {
                liste.add(recompense.giveawayId() + SEPARATEUR + recompense.commandTemplate());
            }
            lignes.put(entree.getKey().toString(), liste);
        }
        return lignes;
    }

    /** Relit la file d'un joueur écrite par {@link #serialiser} ; les lignes mal formées sont ignorées. */
    void charger(UUID joueur, List<String> lignes) {
        List<PendingReward> file = new ArrayList<>();
        for (String ligne : lignes) {
            int coupure = ligne.indexOf(SEPARATEUR);
            if (coupure >= 0) {
                file.add(new PendingReward(ligne.substring(0, coupure), ligne.substring(coupure + SEPARATEUR.length())));
            }
        }
        if (!file.isEmpty()) {
            parJoueur.put(joueur, file);
        }
    }
}
