package org.Cry_Legende.sHGiveaway;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Un fichier du plugin écrit d'un bloc depuis n'importe quel fil. Chaque contenu reçoit un numéro au moment où il est
 * préparé : un contenu plus ancien, resté en attente sur un autre fil, n'écrase jamais un plus récent.
 */
public final class FichierSuivi {

    private final Path fichier;
    private final AtomicLong demandes = new AtomicLong();
    private volatile long dernierEcrit;

    public FichierSuivi(Path fichier) {
        this.fichier = fichier;
    }

    /** Numéro à prendre en même temps que la copie du contenu. */
    public long numero() {
        return demandes.incrementAndGet();
    }

    /** Vrai tant que le dernier contenu préparé n'est pas dans le fichier. */
    public boolean enRetard() {
        return dernierEcrit < demandes.get();
    }

    public synchronized void ecrire(long numero, String contenu) throws IOException {
        if (numero < dernierEcrit) return;
        FichierAtomique.ecrire(fichier, contenu);
        dernierEcrit = numero;
    }
}
