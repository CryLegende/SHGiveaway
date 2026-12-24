package org.Cry_Legende.sHGiveaway.giveaway;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.title.TitlePart;
import org.Cry_Legende.sHGiveaway.SHGiveaway;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Défilement de pseudos au milieu de l'écran avant l'annonce des gagnants, de plus en plus lent. Seuls les participants
 * connectés le voient, sauf ceux qui sont occupés (settings.free-when). Les gagnants sont déjà tirés et enregistrés
 * quand il commence : il ne fait que les montrer, et rien ne dépend de lui. Fil principal seulement.
 */
final class Defilement {

    /** Un tirage à montrer. */
    private final class Spectacle {
        private final Set<UUID> spectateurs;
        private final List<UUID> tires;
        private final String lot;
        private final List<String> gagnants;
        private final Runnable suite;
        private final Runnable interrompu;
        private final Set<UUID> occupes = new HashSet<>();
        private volatile List<String> pseudos = List.of();
        private int[] instants;
        private int derniereVerification;
        private BukkitTask tache;

        private Spectacle(Set<UUID> spectateurs, List<UUID> tires, String lot, List<String> gagnants, Runnable suite, Runnable interrompu) {
            this.spectateurs = spectateurs;
            this.tires = tires;
            this.lot = lot;
            this.gagnants = gagnants;
            this.suite = suite;
            this.interrompu = interrompu;
        }
    }

    /** Temps entre deux relectures de ce que fait chaque spectateur, en ticks. */
    private static final int VERIFICATION = 20;
    /** Temps laissé pour lire le nom d'un gagnant avant le défilement suivant, en millisecondes. */
    private static final long LECTURE = 3000L;
    /** Un sous-titre plus long, en caractères, sortirait des petits écrans. */
    private static final int LONGUEUR = 36;
    private static final int LONGUEUR_LOT = 30;

    private final SHGiveaway plugin;
    /** Le tirage à l'écran, puis ceux qui attendent leur tour : deux tirages à la même heure ne se mélangent pas. */
    private final Deque<Spectacle> file = new ArrayDeque<>();
    /** Heure à partir de laquelle le nom du dernier gagnant peut quitter l'écran. */
    private long luA;

    Defilement(SHGiveaway plugin) {
        this.plugin = plugin;
    }

    /**
     * Montre un tirage.
     *
     * @param participants tous ceux qui pouvaient gagner
     * @param suite        lancé quand le défilement est fini
     * @param interrompu   lancé à la place de {@code suite} si le plugin s'arrête avant
     * @return faux si personne ne peut le voir ou s'il y a trop peu de participants : rien n'est montré, l'appelant annonce
     */
    boolean montrer(Collection<UUID> participants, String lot, List<String> gagnants, Runnable suite, Runnable interrompu) {
        FileConfiguration config = plugin.getConfig();
        if (!config.getBoolean("draw-animation.enabled") || participants.size() < Math.max(2, config.getInt("draw-animation.min-participants"))) {
            return false;
        }
        Set<UUID> spectateurs = new HashSet<>();
        for (Player joueur : Bukkit.getOnlinePlayers()) {
            if (participants.contains(joueur.getUniqueId()) && Conditions.libre(plugin, joueur)) spectateurs.add(joueur.getUniqueId());
        }
        if (spectateurs.isEmpty()) return false;
        List<UUID> tires = new ArrayList<>(participants);
        Collections.shuffle(tires);
        int nombre = Math.max(4, config.getInt("draw-animation.names"));
        file.add(new Spectacle(spectateurs, List.copyOf(tires.subList(0, Math.min(nombre, tires.size()))), court(lot), gagnants, suite, interrompu));
        if (file.size() == 1) preparer(file.peek());
        return true;
    }

    /** Le pseudo d'un joueur absent se lit dans son fichier : hors du fil principal, puis le défilement commence. */
    private void preparer(Spectacle tirage) {
        int nombre = Math.max(4, plugin.getConfig().getInt("draw-animation.names"));
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<String> pseudos = new ArrayList<>();
            for (UUID joueur : tirage.tires) {
                try {
                    String pseudo = Bukkit.getOfflinePlayer(joueur).getName();
                    if (pseudo != null) pseudos.add(pseudo);
                } catch (RuntimeException ignored) {
                    // fichier de joueur illisible : un pseudo de moins à montrer
                }
            }
            tirage.pseudos = suite(pseudos, tirage.gagnants.getFirst(), nombre);
            plugin.onMain(() -> {
                long attente = (luA - System.currentTimeMillis()) / 50;
                if (attente > 0) tirage.tache = Bukkit.getScheduler().runTaskLater(plugin, () -> commencer(tirage), attente);
                else commencer(tirage);
            });
        });
    }

    private void commencer(Spectacle tirage) {
        proteger(tirage, () -> {
            int duree = (int) Math.round(Math.max(1, plugin.getConfig().getDouble("draw-animation.seconds")) * 20);
            tirage.instants = instants(duree, tirage.pseudos.size());
            Title.Times temps = Title.Times.times(Duration.ZERO, Duration.ofSeconds(3), Duration.ZERO);
            Component sousTitre = texte("draw-subtitle", "%prize%", tirage.lot);
            for (Player joueur : presents(tirage)) {
                joueur.sendTitlePart(TitlePart.TIMES, temps);
                joueur.sendTitlePart(TitlePart.SUBTITLE, sousTitre);
            }
            etape(tirage, 0);
        });
    }

    private void etape(Spectacle tirage, int etape) {
        if (etape == tirage.pseudos.size()) {
            montrerGagnants(tirage);
            terminer(tirage);
            return;
        }
        int instant = tirage.instants[etape];
        if (instant - tirage.derniereVerification >= VERIFICATION) {
            tirage.derniereVerification = instant;
            verifier(tirage);
        }
        Component titre = texte("draw-title", "%name%", tirage.pseudos.get(etape));
        for (Player joueur : presents(tirage)) {
            joueur.sendTitlePart(TitlePart.TITLE, titre);
            plugin.getGiveawayManager().playSound(joueur, "sounds.draw-tick");
        }
        tirage.tache = Bukkit.getScheduler().runTaskLater(plugin,
            () -> proteger(tirage, () -> etape(tirage, etape + 1)), tirage.instants[etape + 1] - instant);
    }

    /** Un spectateur entré en combat ou en mini-jeu entre-temps ne voit plus rien. */
    private void verifier(Spectacle tirage) {
        for (Player joueur : presents(tirage)) {
            if (!Conditions.libre(plugin, joueur)) {
                tirage.occupes.add(joueur.getUniqueId());
                joueur.clearTitle();
            }
        }
    }

    private void montrerGagnants(Spectacle tirage) {
        verifier(tirage);
        boolean seul = tirage.gagnants.size() == 1;
        Title fin = Title.title(
            texte(seul ? "draw-winner-title" : "draw-winners-title", "%name%", tirage.gagnants.getFirst(),
                "%count%", String.valueOf(tirage.gagnants.size())),
            texte(seul ? "draw-winner-subtitle" : "draw-winners-subtitle", "%prize%", tirage.lot, "%names%", quelques(tirage.gagnants)),
            Title.Times.times(Duration.ZERO, Duration.ofSeconds(4), Duration.ofSeconds(1)));
        for (Player joueur : presents(tirage)) {
            joueur.showTitle(fin);
        }
        luA = System.currentTimeMillis() + LECTURE;
    }

    /** Une erreur d'affichage n'arrête que l'affichage : les gagnants sont annoncés et servis tout de suite. */
    private void proteger(Spectacle tirage, Runnable affichage) {
        try {
            affichage.run();
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Défilement interrompu :", e);
            terminer(tirage);
        }
    }

    private void terminer(Spectacle tirage) {
        if (!file.remove(tirage)) return;
        try {
            tirage.suite.run();
        } finally {
            if (!file.isEmpty()) preparer(file.peek());
        }
    }

    /** Arrêt du plugin : les tirages pas encore montrés jusqu'au bout sont annoncés tout de suite. */
    void arreter() {
        for (Spectacle tirage : List.copyOf(file)) {
            if (tirage.tache != null) tirage.tache.cancel();
            for (Player joueur : presents(tirage)) {
                joueur.clearTitle();
            }
            tirage.interrompu.run();
        }
        file.clear();
    }

    private List<Player> presents(Spectacle tirage) {
        List<Player> presents = new ArrayList<>();
        for (UUID id : tirage.spectateurs) {
            Player joueur = Bukkit.getPlayer(id);
            if (joueur != null && joueur.isOnline() && !tirage.occupes.contains(id)) presents.add(joueur);
        }
        return presents;
    }

    private Component texte(String cle, String... remplacements) {
        return plugin.component(cle, remplacements);
    }

    // ------------------------------------------------------------------ calculs

    /**
     * Pseudos à montrer avant celui du gagnant : ceux des participants, repris au début s'ils ne suffisent pas. Le dernier
     * n'est jamais le gagnant, pour qu'on voie le changement à l'arrivée.
     */
    static List<String> suite(List<String> pseudos, String gagnant, int nombre) {
        List<String> suite = new ArrayList<>(nombre);
        for (int i = 0; i < nombre && !pseudos.isEmpty(); i++) {
            suite.add(pseudos.get(i % pseudos.size()));
        }
        for (int i = suite.size() - 2; i >= 0 && suite.getLast().equals(gagnant); i--) {
            Collections.swap(suite, i, suite.size() - 1);
        }
        return suite;
    }

    /**
     * Ticks où chaque pseudo apparaît, puis celui où le gagnant s'affiche ({@code duree}) : une courbe qui part vite et
     * ralentit jusqu'à la fin.
     */
    static int[] instants(int duree, int nombre) {
        int[] instants = new int[nombre + 1];
        for (int i = 0; i <= nombre; i++) {
            int instant = (int) Math.round(duree * (1 - Math.sqrt(1 - (double) i / Math.max(1, nombre))));
            instants[i] = i == 0 ? 0 : Math.max(instants[i - 1] + 1, instant);
        }
        return instants;
    }

    /** Les pseudos qui tiennent dans le sous-titre, puis le nombre des autres. Le chat les donne tous. */
    private String quelques(List<String> pseudos) {
        String texte = String.join(", ", pseudos);
        for (int n = pseudos.size() - 1; n > 0 && texte.length() > LONGUEUR; n--) {
            texte = plugin.message("draw-winners-more", "%names%", String.join(", ", pseudos.subList(0, n)), "%more%", plugin.count(pseudos.size() - n, "other"));
        }
        return texte;
    }

    /** Nom d'un lot, sans ses couleurs et coupé s'il est trop long pour le sous-titre. */
    static String court(String lot) {
        String texte = lot.replaceAll("(?i)&[0-9a-fk-or]", "").strip();
        return texte.length() <= LONGUEUR_LOT ? texte : texte.substring(0, LONGUEUR_LOT - 1).stripTrailing() + "…";
    }
}
