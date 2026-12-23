package org.Cry_Legende.sHGiveaway.creation;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lit une date tapée comme on la dit : « 26/12 20:30 », « samedi 20h30 », « demain 21h », « 26 décembre 2026 à 20h »,
 * « 2026-12-26 20:30 », « dans 3 jours », « 90 min ». Une saisie qui peut vouloir dire deux choses, ou qui tombe dans le
 * passé, est refusée avec la raison : elle n'est jamais devinée.
 */
public final class Quand {

    /** Saisie refusée : la clé de la raison (creation.errors de messages.yml) et ce qu'elle doit citer. */
    public static final class Refus extends Exception {
        private final String cle;
        private final String valeur;

        Refus(String cle, String valeur) {
            super(cle + " : " + valeur, null, false, false);
            this.cle = cle;
            this.valeur = valeur;
        }

        public String cle() {
            return cle;
        }

        public String valeur() {
            return valeur;
        }
    }

    /** Une date sans année déjà passée ne saute à l'année suivante que si elle est proche (les 2 janvier tapés en décembre). */
    private static final int JOURS_MAX_SANS_ANNEE = 200;
    private static final Duration LE_PLUS_LOIN = Duration.ofDays(366);

    private static final List<String> JOURS = List.of("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche");
    private static final List<String> MOIS = List.of("janv", "fevr", "mars", "avr", "mai", "juin", "juil", "aout", "sept", "oct", "nov", "dec");

    private static final Pattern MORCEAU = Pattern.compile("\\G(?:et )?(\\d{1,5}) ?([a-z]+)(?: ?(\\d{2})(?! ?[\\da-z]))? ?");
    private static final Pattern HEURE = Pattern.compile("^(.*?)(?:^| )(?:a |vers )?(\\d{1,2}) ?(?:(?:h|heures?|:) ?(\\d{2})|h|heures?)$");
    private static final Pattern CHIFFRES = Pattern.compile("(\\d{1,2})[/.-](\\d{1,2})(?:[/.-](\\d{4}|\\d{2}))?");
    private static final Pattern ISO = Pattern.compile("(\\d{4})-(\\d{1,2})-(\\d{1,2})");
    private static final Pattern LETTRES = Pattern.compile("(\\d{1,2})(?:er)? ([a-z]+)\\.?(?: (\\d{4}))?");

    private Quand() {
    }

    /** Date et heure d'un tirage, dans le fuseau de {@code maintenant} et toujours après lui. */
    public static LocalDateTime tirage(String saisie, ZonedDateTime maintenant) throws Refus {
        String texte = simplifier(saisie);
        if (texte.isEmpty()) {
            throw new Refus("date-empty", "");
        }
        LocalDateTime ici = maintenant.toLocalDateTime();
        Duration duree = duree(texte, saisie);
        if (duree != null) {
            if (duree.isZero()) throw new Refus("date-past", saisie.strip());
            if (duree.compareTo(LE_PLUS_LOIN) > 0) throw new Refus("date-too-far", saisie.strip());
            return maintenant.plus(duree).toLocalDateTime().truncatedTo(ChronoUnit.MINUTES);
        }

        Matcher heure = HEURE.matcher(texte);
        if (!heure.matches()) {
            // Une date sans heure se reconnaît : dire seulement ce qui manque
            jour(texte, saisie, ici.toLocalDate());
            throw new Refus("hour-missing", saisie.strip());
        }
        LocalTime moment;
        try {
            moment = LocalTime.of(Integer.parseInt(heure.group(2)), heure.group(3) == null ? 0 : Integer.parseInt(heure.group(3)));
        } catch (DateTimeException e) {
            throw new Refus("date-unreadable", saisie.strip());
        }
        String debut = heure.group(1).strip().replaceFirst("[ ,]+(?:a|vers)?$", "");
        LocalDateTime date;
        if (debut.isEmpty()) {
            // Heure seule : aujourd'hui, ou demain si elle est passée
            date = ici.toLocalDate().atTime(moment);
            if (!date.isAfter(ici)) date = date.plusDays(1);
        } else {
            Jour jour = jour(debut, saisie, ici.toLocalDate());
            date = jour.date().atTime(moment);
            if (!date.isAfter(ici) && jour.pasFige() > 0) {
                LocalDateTime suivante = jour.pasFige() == 7 ? date.plusDays(7) : date.plusYears(1);
                if (ChronoUnit.DAYS.between(ici, suivante) <= JOURS_MAX_SANS_ANNEE) date = suivante;
            }
        }
        if (!date.atZone(maintenant.getZone()).isAfter(maintenant)) {
            throw new Refus("date-past", saisie.strip());
        }
        return date;
    }

    /** Un jour seul (fin d'une série) : « 28/02/2027 », « 28 février », jamais avant {@code auPlusTot}. */
    public static LocalDate jour(String saisie, LocalDate auPlusTot) throws Refus {
        Jour jour;
        try {
            jour = jour(simplifier(saisie), saisie, auPlusTot);
        } catch (Refus e) {
            // L'exemple à donner n'est pas celui d'une date avec son heure
            throw e.cle().equals("date-unreadable") ? new Refus("until-unreadable", e.valeur()) : e;
        }
        LocalDate date = jour.date();
        if (date.isBefore(auPlusTot) && jour.pasFige() == 365) date = date.plusYears(1);
        if (date.isBefore(auPlusTot)) throw new Refus("until-past", saisie.strip());
        return date;
    }

    /** Un jour reconnu ; {@code pasFige} : de combien il peut avancer s'il est passé (7 : jour de semaine, 365 : sans année). */
    private record Jour(LocalDate date, int pasFige) {
    }

    private static Jour jour(String texte, String saisie, LocalDate aujourdhui) throws Refus {
        String reste = texte.replaceFirst("^le ", "").replaceFirst(" prochain$", "").strip();
        switch (reste) {
            case "aujourd'hui", "aujourdhui", "ce soir", "ce jour" -> {
                return new Jour(aujourdhui, 0);
            }
            case "demain", "demain soir" -> {
                return new Jour(aujourdhui.plusDays(1), 0);
            }
            case "apres-demain", "apres demain" -> {
                return new Jour(aujourdhui.plusDays(2), 0);
            }
            default -> {
                // jour de semaine ou date, ci-dessous
            }
        }
        String premier = reste.split(" ", 2)[0];
        DayOfWeek semaine = JOURS.contains(premier) ? DayOfWeek.of(JOURS.indexOf(premier) + 1) : null;
        if (semaine != null) {
            reste = reste.substring(premier.length()).strip().replaceFirst("^(?:soir|le)(?: |$)", "").strip();
            if (reste.isEmpty()) {
                return new Jour(aujourdhui.plusDays((semaine.getValue() - aujourdhui.getDayOfWeek().getValue() + 7) % 7), 7);
            }
        }
        Jour jour = date(reste, saisie, aujourdhui);
        if (semaine != null && jour.date().getDayOfWeek() != semaine) {
            // « dimanche 26/12 » alors que le 26 est un samedi : l'un des deux est faux, on ne choisit pas
            throw new Refus("day-mismatch", saisie.strip());
        }
        return jour;
    }

    private static Jour date(String texte, String saisie, LocalDate aujourdhui) throws Refus {
        int annee;
        int mois;
        int jour;
        boolean sansAnnee = false;
        Matcher iso = ISO.matcher(texte);
        Matcher chiffres = CHIFFRES.matcher(texte);
        Matcher lettres = LETTRES.matcher(texte);
        if (iso.matches()) {
            annee = Integer.parseInt(iso.group(1));
            mois = Integer.parseInt(iso.group(2));
            jour = Integer.parseInt(iso.group(3));
        } else if (chiffres.matches()) {
            jour = Integer.parseInt(chiffres.group(1));
            mois = Integer.parseInt(chiffres.group(2));
            sansAnnee = chiffres.group(3) == null;
            annee = sansAnnee ? aujourdhui.getYear() : Integer.parseInt(chiffres.group(3));
            if (!sansAnnee && annee < 100) annee += 2000;
        } else if (lettres.matches() && mois(lettres.group(2)) > 0) {
            jour = Integer.parseInt(lettres.group(1));
            mois = mois(lettres.group(2));
            sansAnnee = lettres.group(3) == null;
            annee = sansAnnee ? aujourdhui.getYear() : Integer.parseInt(lettres.group(3));
        } else {
            throw new Refus("date-unreadable", saisie.strip());
        }
        try {
            return new Jour(LocalDate.of(annee, mois, jour), sansAnnee ? 365 : 0);
        } catch (DateTimeException e) {
            throw new Refus("day-unknown", saisie.strip());
        }
    }

    private static int mois(String nom) {
        for (int i = 0; i < MOIS.size(); i++) {
            String debut = MOIS.get(i);
            // « déc », « décembre », « fév », « février » ; mars et mai ne se confondent pas
            if (nom.startsWith(debut) || nom.length() == 3 && debut.startsWith(nom)) return i + 1;
        }
        return 0;
    }

    /** Une durée (« dans 2h30 », « 3 jours », « 1 semaine et 2 jours »), ou null si ce n'en est pas une. */
    private static Duration duree(String texte, String saisie) throws Refus {
        boolean dans = texte.startsWith("dans ");
        String reste = dans ? texte.substring("dans ".length()) : texte;
        Matcher morceau = MORCEAU.matcher(reste);
        Duration total = Duration.ZERO;
        int fin = 0;
        boolean heureSeule = true;
        while (fin < reste.length() && morceau.find()) {
            long nombre = Long.parseLong(morceau.group(1));
            String unite = morceau.group(2);
            String suite = morceau.group(3);
            boolean heures = unite.equals("h") || unite.equals("heure") || unite.equals("heures");
            if (suite != null && !heures) return null;
            switch (unite) {
                case "sem", "semaine", "semaines" -> total = total.plusDays(7 * nombre);
                case "j", "jour", "jours" -> total = total.plusDays(nombre);
                case "h", "heure", "heures" -> total = total.plusHours(nombre).plusMinutes(suite == null ? 0 : Long.parseLong(suite));
                case "min", "mn", "minute", "minutes" -> total = total.plusMinutes(nombre);
                default -> {
                    if (dans) throw new Refus("date-unreadable", saisie.strip());
                    return null;
                }
            }
            if (!unite.equals("h")) heureSeule = false;
            fin = morceau.end();
        }
        if (fin == 0 || fin < reste.length()) {
            if (dans) throw new Refus("date-unreadable", saisie.strip());
            return null;
        }
        if (!dans && heureSeule) {
            // « 20h30 » est une heure ; « 20h » peut être une heure ou une durée
            if (reste.matches("\\d{1,2} ?h ?\\d{2}")) return null;
            throw new Refus("hour-or-duration", saisie.strip());
        }
        return total;
    }

    /** Minuscules, sans accents, espaces simples. */
    private static String simplifier(String saisie) {
        String texte = saisie == null ? "" : saisie;
        return Normalizer.normalize(texte.replace('’', '\''), Normalizer.Form.NFD).replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT).replaceAll("[\\s,]+", " ").strip();
    }
}
