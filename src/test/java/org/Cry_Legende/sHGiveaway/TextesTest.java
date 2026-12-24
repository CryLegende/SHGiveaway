package org.Cry_Legende.sHGiveaway;

import org.Cry_Legende.socle.FusionYaml;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Un texte ou un réglage cité par le code et absent des fichiers du jar se verrait en jeu : « Message manquant ». */
class TextesTest {

    private static final Pattern CLE = Pattern.compile("\"((?:admin|creation|words|sounds|settings|dialogs|draw-animation)\\.[a-z][a-z.-]*[a-z])\"");
    private static final Pattern REFUS = Pattern.compile("new (?:Quand\\.)?Refus\\(\"([a-z-]+)\"");
    private static final Pattern COMMANDE = Pattern.compile("send\\(sender, \"([a-z-]+)\"|-> \"([a-z-]+)\"");

    @Test
    void chaqueTexteCiteExiste() throws IOException {
        Map<String, Object> messages = lire("messages.yml");
        Map<String, Object> config = lire("config.yml");
        Set<String> absents = new TreeSet<>();
        int trouves = 0;
        try (Stream<Path> fichiers = Files.walk(Path.of("src/main/java"))) {
            for (Path fichier : fichiers.filter(f -> f.toString().endsWith(".java")).toList()) {
                String code = Files.readString(fichier);
                Matcher cle = CLE.matcher(code);
                while (cle.find()) {
                    trouves++;
                    if (valeur(messages, cle.group(1)) == null && !presente(config, cle.group(1))) absents.add(cle.group(1));
                }
                Matcher refus = REFUS.matcher(code);
                while (refus.find()) {
                    trouves++;
                    if (valeur(messages, "creation.errors." + refus.group(1)) == null) absents.add("creation.errors." + refus.group(1));
                }
                if (fichier.endsWith("GiveawayCommand.java")) {
                    Matcher commande = COMMANDE.matcher(code);
                    while (commande.find()) {
                        String nom = commande.group(1) == null ? commande.group(2) : commande.group(1);
                        if (valeur(messages, "admin." + nom) == null) absents.add("admin." + nom);
                    }
                }
            }
        }
        assertFalse(trouves < 60, "le test ne lit plus le code : " + trouves);
        assertEquals(Set.of(), absents);
    }

    @Test
    void leTexteDuCompteTropRecentNeDonneAucunCritere() throws IOException {
        String texte = lire("messages.yml").get("join-too-recent").toString();
        assertFalse(Pattern.compile("(?i)heure|minute|jour|temps de jeu|ancien|\\d%|%(?!prize)[a-z_]+%").matcher(texte.replaceAll("&[0-9a-fk-or]", "")).find(), texte);
    }

    private static Map<String, Object> lire(String nom) throws IOException {
        try (Reader lecteur = Files.newBufferedReader(Path.of("src/main/resources", nom), StandardCharsets.UTF_8)) {
            return new Yaml().load(FusionYaml.lecteur(lecteur.readAllAsString()));
        }
    }

    private static Object valeur(Map<String, Object> racine, String chemin) {
        Object noeud = racine;
        for (String morceau : chemin.split("\\.")) {
            noeud = noeud instanceof Map<?, ?> section ? section.get(morceau) : null;
        }
        return noeud;
    }

    /** Une option peut être vide dans le jar : elle y est quand même. */
    private static boolean presente(Map<String, Object> racine, String chemin) {
        int point = chemin.lastIndexOf('.');
        return valeur(racine, chemin.substring(0, point)) instanceof Map<?, ?> section && section.containsKey(chemin.substring(point + 1));
    }
}
