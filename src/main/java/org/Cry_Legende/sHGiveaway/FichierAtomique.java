package org.Cry_Legende.sHGiveaway;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Écriture d'un fichier par remplacement : un arrêt en plein milieu laisse l'ancien contenu entier, jamais un fichier tronqué. */
public final class FichierAtomique {

    private FichierAtomique() {
    }

    public static void ecrire(Path fichier, String contenu) throws IOException {
        Path temporaire = fichier.resolveSibling(fichier.getFileName() + ".tmp");
        Files.writeString(temporaire, contenu, StandardCharsets.UTF_8);
        try {
            Files.move(temporaire, fichier, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temporaire, fichier, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
