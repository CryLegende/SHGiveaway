package org.Cry_Legende.sHGiveaway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FichierAtomiqueTest {

    @TempDir
    Path dossier;

    @Test
    void creeLeFichierPuisLeRemplaceEntier() throws Exception {
        Path data = dossier.resolve("data.yml");
        FichierAtomique.ecrire(data, "giveaways:\n  a:\n    drawn: false\n");
        assertEquals("giveaways:\n  a:\n    drawn: false\n", Files.readString(data, StandardCharsets.UTF_8));

        FichierAtomique.ecrire(data, "x: 1\n");
        assertEquals("x: 1\n", Files.readString(data, StandardCharsets.UTF_8));
        assertFalse(Files.exists(dossier.resolve("data.yml.tmp")), "pas de fichier temporaire laissé");
    }

    @Test
    void accentsConserves() throws Exception {
        Path data = dossier.resolve("data.yml");
        FichierAtomique.ecrire(data, "history:\n- \"Gagnant : é à « »\"\n");
        assertEquals("history:\n- \"Gagnant : é à « »\"\n", Files.readString(data, StandardCharsets.UTF_8));
    }
}
