package org.Cry_Legende.sHGiveaway.creation;

import io.papermc.paper.registry.data.dialog.body.DialogBody;
import org.Cry_Legende.sHGiveaway.SHGiveaway;
import org.Cry_Legende.sHGiveaway.giveaway.GiveawayDefinition;
import org.Cry_Legende.sHGiveaway.giveaway.GiveawayManager;
import org.Cry_Legende.sHGiveaway.giveaway.Semaines;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Création d'un giveaway en jeu : un formulaire, puis un aperçu de ce que liront les joueurs et de ce que recevra le
 * gagnant. Rien n'est lancé avant le dernier bouton. Les textes sont dans messages.yml, section creation.
 */
public final class Creation {

    /** Créer un giveaway dont le lot est l'objet tenu en main, ou que le staff remet lui-même. */
    public static final String PERMISSION = "shgiveaway.admin.create";
    /** Donner aussi des commandes de la console comme lot. */
    public static final String PERMISSION_COMMANDES = "shgiveaway.admin.create.commands";

    private static final int LONGUEUR_NOM = 40;
    private static final int LONGUEUR_COMMANDES = 1000;
    private static final int LONGUEUR_DATE = 40;
    /** Un peu plus que la largeur du chat : les messages montrés dans l'aperçu passent à la ligne comme dans le chat. */
    private static final int LARGEUR_CHAT = 330;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy 'à' HH:mm", Locale.FRANCE);
    private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRANCE);
    private static final DateTimeFormatter JOUR_DE_SEMAINE = DateTimeFormatter.ofPattern("EEEE", Locale.FRANCE);

    /** Ce que reçoit chaque gagnant. */
    private enum Lot {
        COMMANDES("commands"), OBJET("item"), STAFF("staff");

        private final String texte;

        Lot(String texte) {
            this.texte = texte;
        }
    }

    /** Ce que le staff a tapé, gardé tel quel d'une fenêtre à l'autre. */
    private record Saisie(String nom, Lot lot, String commandes, String tirage, int gagnants, boolean semaine, String fin) {
    }

    private final SHGiveaway plugin;
    private final GiveawayManager giveaways;
    private final Fenetres fenetres;

    public Creation(SHGiveaway plugin, GiveawayManager giveaways, Fenetres fenetres) {
        this.plugin = plugin;
        this.giveaways = giveaways;
        this.fenetres = fenetres;
    }

    public void ouvrir(Player joueur) {
        if (plugin.getCreated() == null) {
            joueur.sendMessage(plugin.message("creation.file-unreadable", "%file%", SHGiveaway.CREATED_FILE));
        } else if (!fenetres.possible(joueur)) {
            joueur.sendMessage(plugin.message("creation.no-window"));
        } else {
            formulaire(joueur, new Saisie("", lots(joueur).getFirst(), "", "", 1, false, ""), null);
        }
    }

    private static List<Lot> lots(Player joueur) {
        return joueur.hasPermission(PERMISSION_COMMANDES) ? List.of(Lot.values()) : List.of(Lot.OBJET, Lot.STAFF);
    }

    // ------------------------------------------------------------------ formulaire

    /** @param refus ce qui empêche de continuer, ou null à la première ouverture ; rien de ce qui est tapé n'est perdu */
    private void formulaire(Player joueur, Saisie saisie, Quand.Refus refus) {
        List<Lot> lots = lots(joueur);
        List<Fenetres.Champ> champs = new ArrayList<>();
        champs.add(new Fenetres.Texte("nom", plugin.component("creation.form.prize"), saisie.nom(), LONGUEUR_NOM, false));
        champs.add(new Fenetres.Choix("lot", plugin.component("creation.form.kind"),
            lots.stream().map(lot -> plugin.component("creation.form.kind-" + lot.texte)).toList(), Math.max(0, lots.indexOf(saisie.lot()))));
        if (lots.contains(Lot.COMMANDES)) {
            champs.add(new Fenetres.Texte("commandes", plugin.component("creation.form.commands"), saisie.commandes(), LONGUEUR_COMMANDES, true));
        }
        champs.add(new Fenetres.Texte("tirage", plugin.component("creation.form.draw"), saisie.tirage(), LONGUEUR_DATE, false));
        champs.add(new Fenetres.Nombre("gagnants", plugin.component("creation.form.winners"), 1,
            Math.max(2, plugin.getConfig().getInt("creation.max-winners")), saisie.gagnants()));
        champs.add(new Fenetres.Case("semaine", plugin.component("creation.form.weekly"), saisie.semaine()));
        champs.add(new Fenetres.Texte("fin", plugin.component("creation.form.until"), saisie.fin(), LONGUEUR_DATE, false));

        List<DialogBody> corps = titre("creation.form.heading");
        if (refus != null) {
            corps.add(texte(plugin.message("creation.errors." + refus.cle(), "%value%", refus.valeur())));
            giveaways.playSound(joueur, "sounds.creation-error");
        }
        fenetres.montrer(joueur, new Fenetres.Fenetre(corps, champs, bouton("verifier", "creation.form.check"),
            bouton("annuler", "creation.form.cancel"), (action, valeurs) -> {
                if (!action.equals("verifier")) {
                    fenetres.fermer(joueur);
                    return;
                }
                Saisie lue = lire(valeurs, lots);
                ItemStack objet = joueur.getInventory().getItemInMainHand().clone();
                try {
                    apercu(joueur, lue, verifier(lue, objet), objet);
                } catch (Quand.Refus e) {
                    formulaire(joueur, lue, e);
                }
            }));
    }

    private static Saisie lire(Map<String, String> valeurs, List<Lot> lots) {
        return new Saisie(valeurs.get("nom").strip(), lots.get(nombre(valeurs.get("lot"), 0, lots.size() - 1)), valeurs.getOrDefault("commandes", ""),
            valeurs.get("tirage").strip(), nombre(valeurs.get("gagnants"), 1, Integer.MAX_VALUE), Boolean.parseBoolean(valeurs.get("semaine")),
            valeurs.get("fin").strip());
    }

    private static int nombre(String texte, int min, int max) {
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(texte)));
        } catch (NumberFormatException e) {
            return min;
        }
    }

    /** Le giveaway décrit par la saisie, ou la première chose à corriger. */
    private GiveawayDefinition verifier(Saisie saisie, ItemStack objet) throws Quand.Refus {
        if (sansCouleur(saisie.nom()).isBlank()) {
            throw new Quand.Refus("prize-empty", "");
        }
        List<String> lots = switch (saisie.lot()) {
            case COMMANDES -> commandes(saisie.commandes());
            case OBJET -> {
                if (objet.isEmpty()) throw new Quand.Refus("item-empty", "");
                yield List.of(GiveawayDefinition.itemReward(objet));
            }
            case STAFF -> List.of();
        };
        LocalDateTime tirage = Quand.tirage(saisie.tirage(), giveaways.now());
        LocalDate fin = null;
        if (!saisie.fin().isEmpty()) {
            if (!saisie.semaine()) {
                throw new Quand.Refus("until-without-weekly", "");
            }
            fin = Quand.jour(saisie.fin(), tirage.toLocalDate());
            if (Semaines.nombre(tirage, fin) < 2) {
                throw new Quand.Refus("until-too-soon", tirage.plusWeeks(1).format(JOUR));
            }
        }
        FileConfiguration config = plugin.getConfig();
        return new GiveawayDefinition(giveaways.freeId(sansCouleur(saisie.nom())), true, true, saisie.nom(), saisie.gagnants(), tirage,
            tirage.format(GiveawayDefinition.DRAW_FORMAT), saisie.semaine(), fin, true,
            Math.max(0, config.getInt("creation.join-message-delay-seconds")), List.copyOf(config.getStringList("creation.excluded-groups")),
            List.copyOf(config.getStringList("creation.excluded-permissions")), List.copyOf(config.getStringList("creation.required-permissions")),
            Math.max(0, config.getInt("creation.min-playtime-minutes")), Math.max(0, config.getInt("creation.min-account-age-hours")), lots);
    }

    /** Commandes tapées, une par ligne : toutes doivent exister, et l'une d'elles au moins doit viser le gagnant. */
    private static List<String> commandes(String texte) throws Quand.Refus {
        List<String> commandes = texte.lines().map(ligne -> ligne.strip().replaceFirst("^/+", "")).filter(ligne -> !ligne.isEmpty()).toList();
        if (commandes.isEmpty()) {
            throw new Quand.Refus("commands-empty", "");
        }
        for (String commande : commandes) {
            String racine = commande.split("\\s", 2)[0].toLowerCase(Locale.ROOT);
            if (Bukkit.getCommandMap().getCommand(racine) == null) {
                throw new Quand.Refus("command-unknown", racine);
            }
        }
        if (commandes.stream().noneMatch(commande -> commande.contains("%player%") || commande.contains("%uuid%"))) {
            throw new Quand.Refus("command-without-player", "");
        }
        return commandes;
    }

    private static String sansCouleur(String texte) {
        return texte.replaceAll("(?i)&[0-9a-fk-or]", "");
    }

    // ------------------------------------------------------------------ aperçu

    private void apercu(Player joueur, Saisie saisie, GiveawayDefinition giveaway, ItemStack objet) {
        List<DialogBody> corps = titre("creation.preview.heading");
        corps.add(texte(plugin.message("creation.preview.players-read") + "\n" + String.join("\n", giveaways.preview(giveaway)).strip()));
        corps.add(texte(String.join("\n", quand(giveaway))));
        switch (saisie.lot()) {
            case COMMANDES -> {
                List<String> lignes = new ArrayList<>(List.of(plugin.message("creation.preview.reward-commands")));
                giveaway.rewards().forEach(commande -> lignes.add(plugin.message("creation.preview.reward-command") + commande));
                corps.add(texte(String.join("\n", lignes)));
            }
            case OBJET -> {
                corps.add(texte(plugin.message("creation.preview.reward-item")));
                corps.add(DialogBody.item(objet).showDecorations(true).showTooltip(true).build());
            }
            case STAFF -> corps.add(texte(plugin.message("creation.preview.reward-staff")));
        }
        corps.add(texte(String.join("\n", conditions(giveaway))));

        // Deux boutons seulement : ils restent en bas de l'écran, alors qu'un troisième les ferait défiler avec le texte
        fenetres.montrer(joueur, new Fenetres.Fenetre(corps, List.of(), bouton("lancer", "creation.preview.create"),
            bouton("modifier", "creation.preview.edit"), (action, valeurs) -> {
                if (action.equals("lancer")) lancer(joueur, saisie, giveaway);
                else formulaire(joueur, saisie, null);
            }));
    }

    private List<String> quand(GiveawayDefinition giveaway) {
        LocalDateTime tirage = giveaway.drawAt();
        List<String> lignes = new ArrayList<>();
        lignes.add(plugin.message("creation.preview.draw", "%date%", tirage.format(DATE)));
        if (giveaway.weekly()) {
            lignes.add(giveaway.repeatUntil() == null
                ? plugin.message("creation.preview.weekly", "%day%", tirage.format(JOUR_DE_SEMAINE))
                : plugin.message("creation.preview.weekly-until", "%day%", tirage.format(JOUR_DE_SEMAINE), "%until%", giveaway.repeatUntil().format(JOUR),
                    "%draws%", String.valueOf(Semaines.nombre(tirage, giveaway.repeatUntil()))));
        }
        return lignes;
    }

    /** Conditions pour participer : seul le staff les lit, ici et avec /shgiveaway check. */
    private List<String> conditions(GiveawayDefinition giveaway) {
        List<String> lignes = new ArrayList<>();
        if (giveaway.minPlaytimeMinutes() > 0) {
            lignes.add(plugin.message("creation.preview.condition-playtime", "%value%", plugin.duration(Duration.ofMinutes(giveaway.minPlaytimeMinutes()))));
        }
        if (giveaway.minAccountAgeHours() > 0) {
            lignes.add(plugin.message("creation.preview.condition-age", "%value%", plugin.duration(Duration.ofHours(giveaway.minAccountAgeHours()))));
        }
        giveaway.requiredPermissions().forEach(droit -> lignes.add(plugin.message("creation.preview.condition-permission", "%value%", droit)));
        giveaway.excludedGroups().forEach(groupe -> lignes.add(plugin.message("creation.preview.condition-not-group", "%value%", groupe)));
        giveaway.excludedPermissions().forEach(droit -> lignes.add(plugin.message("creation.preview.condition-not-permission", "%value%", droit)));
        lignes.addFirst(plugin.message(lignes.isEmpty() ? "creation.preview.no-condition" : "creation.preview.conditions"));
        lignes.add(plugin.message("creation.preview.online", "%players%", String.valueOf(giveaways.onlineParticipants(giveaway))));
        return lignes;
    }

    private void lancer(Player joueur, Saisie saisie, GiveawayDefinition giveaway) {
        // La fenêtre a pu rester ouverte plusieurs minutes : tout ce qui a pu changer est revu ici
        if (!joueur.hasPermission(PERMISSION) || !lots(joueur).contains(saisie.lot())) {
            fenetres.fermer(joueur);
            joueur.sendMessage(plugin.message("admin.no-permission"));
            return;
        }
        if (plugin.getCreated() == null) {
            fenetres.fermer(joueur);
            joueur.sendMessage(plugin.message("creation.file-unreadable", "%file%", SHGiveaway.CREATED_FILE));
            return;
        }
        if (!giveaway.drawAt().atZone(giveaways.now().getZone()).isAfter(giveaways.now())) {
            formulaire(joueur, saisie, new Quand.Refus("date-past", saisie.tirage()));
            return;
        }
        GiveawayDefinition pret = giveaway.withId(giveaways.freeId(sansCouleur(giveaway.prizeDisplay())));
        giveaways.create(pret, joueur.getName());
        fenetres.fermer(joueur);
        plugin.messageList("creation.created", "%id%", pret.id(), "%date%", pret.drawAt().format(DATE)).forEach(joueur::sendMessage);
        giveaways.playSound(joueur, "sounds.creation-done");
    }

    // ------------------------------------------------------------------ morceaux de fenêtre

    /** Le titre est sur les deux premières lignes du texte. */
    private List<DialogBody> titre(String cle) {
        return new ArrayList<>(List.of(texte(plugin.message("creation.title") + "\n" + plugin.message(cle))));
    }

    private DialogBody texte(String texte) {
        return DialogBody.plainMessage(SHGiveaway.colored(texte), Math.max(LARGEUR_CHAT, fenetres.largeur()));
    }

    private Fenetres.Bouton bouton(String action, String cle) {
        return new Fenetres.Bouton(action, plugin.component(cle));
    }
}
