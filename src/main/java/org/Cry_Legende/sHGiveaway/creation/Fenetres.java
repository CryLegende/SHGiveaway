package org.Cry_Legende.sHGiveaway.creation;

import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.Cry_Legende.socle.DialogBlindness;
import org.Cry_Legende.sHGiveaway.SHGiveaway;
import org.Cry_Legende.socle.ViaSupport;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Fenêtres du plugin (dialogues natifs, clients 1.21.6 et plus) : du texte, des champs et des boutons.
 *
 * <p>Un joueur n'a qu'une fenêtre en cours. Chacune porte un jeton aléatoire inscrit dans la clé de ses boutons
 * ({@code shgiveaway:creation/<jeton>/<action>}). Un clic ne compte que si le jeton est celui de la fenêtre en cours du
 * joueur et si elle n'est pas périmée ; elle est alors retirée avant d'être traitée, donc un double clic ne crée rien deux
 * fois. Le traitement se fait sur le fil principal. C'est {@link Creation} qui contrôle ce qui a été saisi.</p>
 */
public final class Fenetres implements Listener {

    /** Un champ. Sa valeur revient en texte : le texte tapé, le numéro du choix, « true » ou « false », le nombre. */
    sealed interface Champ permits Texte, Choix, Case, Nombre {
        String cle();
    }

    record Texte(String cle, Component libelle, String initial, int max, boolean haut) implements Champ {
    }

    record Choix(String cle, Component libelle, List<Component> options, int initial) implements Champ {
    }

    record Case(String cle, Component libelle, boolean initial) implements Champ {
    }

    record Nombre(String cle, Component libelle, int min, int max, int initial) implements Champ {
    }

    record Bouton(String action, Component libelle) {
    }

    /** Ce que fait un bouton : il affiche une autre fenêtre ou appelle {@link #fermer}. */
    interface Reponse {
        void recue(String action, Map<String, String> valeurs);
    }

    /** @param sortie bouton de droite, choisi aussi par Échap */
    record Fenetre(List<DialogBody> corps, List<Champ> champs, Bouton principal, Bouton sortie, Reponse reponse) {
    }

    private record Attente(String jeton, long expire, Fenetre fenetre) {
    }

    private static final String ESPACE = "shgiveaway";
    private static final String GENRE = "creation";
    private static final int HAUTEUR_CHAMP = 40;
    private static final SecureRandom ALEA = new SecureRandom();

    private final SHGiveaway plugin;
    private final Map<UUID, Attente> attentes = new ConcurrentHashMap<>();
    /** Dernier jeton utilisé par joueur : un double clic qui arrive après le premier est ignoré sans bruit. */
    private final Map<UUID, String> utilises = new ConcurrentHashMap<>();

    public Fenetres(SHGiveaway plugin) {
        this.plugin = plugin;
    }

    /** Ce client peut-il recevoir une fenêtre ? Sans ViaVersion, tous les clients ont la version du serveur. */
    boolean possible(Player joueur) {
        if (!Bukkit.getPluginManager().isPluginEnabled("ViaVersion")) return true;
        try {
            return ViaSupport.protocol(joueur) >= plugin.getConfig().getInt("dialogs.min-protocol");
        } catch (LinkageError e) {
            return false;
        }
    }

    int largeur() {
        return Math.max(100, Math.min(1024, plugin.getConfig().getInt("dialogs.width")));
    }

    /** Affiche une fenêtre, à la place de celle qui est à l'écran s'il y en a une. */
    void montrer(Player joueur, Fenetre fenetre) {
        byte[] octets = new byte[16];
        ALEA.nextBytes(octets);
        long duree = Math.max(30L, plugin.getConfig().getLong("dialogs.expiration-seconds")) * 1000L;
        Attente attente = new Attente(HexFormat.of().formatHex(octets), System.currentTimeMillis() + duree, fenetre);
        Dialog dialogue = construire(attente);
        attentes.put(joueur.getUniqueId(), attente);
        plugin.getBlindness().show(joueur, dialogue);
    }

    private Dialog construire(Attente attente) {
        Fenetre fenetre = attente.fenetre();
        // titre vide : l'icône d'avertissement du client reste seule sur sa ligne, le titre est la première ligne du corps
        DialogBase base = DialogBlindness.stayOpen(DialogBase.builder(Component.empty()))
            // Échap = bouton de droite : le client lance son action
            .canCloseWithEscape(true)
            .body(fenetre.corps())
            .inputs(fenetre.champs().stream().map(this::entree).toList())
            .build();
        return Dialog.create(factory -> factory.empty().base(base)
            .type(DialogType.confirmation(bouton(attente, fenetre.principal()), bouton(attente, fenetre.sortie()))));
    }

    private DialogInput entree(Champ champ) {
        int largeur = largeur();
        return switch (champ) {
            case Texte texte -> {
                TextDialogInput.Builder entree = DialogInput.text(texte.cle(), texte.libelle()).width(largeur).maxLength(texte.max())
                    .initial(texte.initial().length() > texte.max() ? texte.initial().substring(0, texte.max()) : texte.initial());
                if (texte.haut()) entree.multiline(TextDialogInput.MultilineOptions.create(null, HAUTEUR_CHAMP));
                yield entree.build();
            }
            case Choix choix -> {
                List<SingleOptionDialogInput.OptionEntry> options = new ArrayList<>();
                for (int i = 0; i < choix.options().size(); i++) {
                    options.add(SingleOptionDialogInput.OptionEntry.create(String.valueOf(i), choix.options().get(i), i == choix.initial()));
                }
                yield DialogInput.singleOption(choix.cle(), choix.libelle(), options).width(largeur).build();
            }
            case Case coche -> DialogInput.bool(coche.cle(), coche.libelle()).initial(coche.initial()).build();
            case Nombre nombre -> DialogInput.numberRange(nombre.cle(), nombre.libelle(), nombre.min(), nombre.max())
                .width(largeur).step(1f).initial((float) Math.max(nombre.min(), Math.min(nombre.max(), nombre.initial()))).build();
        };
    }

    private ActionButton bouton(Attente attente, Bouton bouton) {
        return ActionButton.builder(bouton.libelle())
            .width(Math.max(20, Math.min(1024, plugin.getConfig().getInt("dialogs.button-width"))))
            .action(DialogAction.customClick(Key.key(ESPACE, GENRE + "/" + attente.jeton() + "/" + bouton.action()), null))
            .build();
    }

    // ------------------------------------------------------------------ clics

    @EventHandler
    public void clic(PlayerCustomClickEvent event) {
        Key cle = event.getIdentifier();
        // Les clics des autres plugins ne nous concernent pas
        if (!ESPACE.equals(cle.namespace()) || !(event.getCommonConnection() instanceof PlayerGameConnection connexion)) return;
        String[] morceaux = cle.value().split("/", -1);
        if (morceaux.length != 3 || !GENRE.equals(morceaux[0])) return;
        Player joueur = connexion.getPlayer();
        DialogResponseView vue = event.getDialogResponseView();
        plugin.onMain(() -> traiter(joueur, morceaux[1], morceaux[2], vue));
    }

    private void traiter(Player joueur, String jeton, String action, DialogResponseView vue) {
        if (!joueur.isOnline()) return;
        UUID id = joueur.getUniqueId();
        Attente attente = attentes.get(id);
        if (attente == null) {
            // Double clic déjà traité : rien à dire. Sinon la fenêtre date d'avant un rechargement du plugin : on la ferme
            if (!jeton.equals(utilises.get(id))) expiree(joueur);
            return;
        }
        // Jeton d'une ancienne fenêtre : ce n'est pas celle en cours
        if (!MessageDigest.isEqual(jeton.getBytes(StandardCharsets.UTF_8), attente.jeton().getBytes(StandardCharsets.UTF_8))) return;
        attentes.remove(id, attente);
        utilises.put(id, attente.jeton());
        if (System.currentTimeMillis() > attente.expire()) {
            expiree(joueur);
            return;
        }
        try {
            attente.fenetre().reponse().recue(action, lire(vue, attente.fenetre().champs()));
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Erreur dans une fenêtre de " + joueur.getName() + " :", e);
            fermer(joueur);
            joueur.sendMessage(plugin.message("creation.failed"));
        }
    }

    private void expiree(Player joueur) {
        fermer(joueur);
        joueur.sendMessage(plugin.message("creation.expired"));
    }

    private static Map<String, String> lire(DialogResponseView vue, List<Champ> champs) {
        Map<String, String> valeurs = new HashMap<>();
        for (Champ champ : champs) {
            Object valeur = null;
            try {
                if (vue != null) {
                    valeur = switch (champ) {
                        case Case coche -> vue.getBoolean(coche.cle());
                        case Nombre nombre -> {
                            Float lu = vue.getFloat(nombre.cle());
                            yield lu == null ? null : Math.max(nombre.min(), Math.min(nombre.max(), Math.round(lu)));
                        }
                        default -> vue.getText(champ.cle());
                    };
                }
            } catch (RuntimeException ignored) {
                // champ absent de la réponse : traité comme vide
            }
            valeurs.put(champ.cle(), valeur == null ? "" : valeur.toString());
        }
        return valeurs;
    }

    // ------------------------------------------------------------------ cycle de vie

    /** Ferme la fenêtre affichée et rend la vue au joueur. */
    void fermer(Player joueur) {
        plugin.getBlindness().close(joueur);
    }

    /** Départ du joueur : plus rien n'est en attente pour lui. */
    @EventHandler
    public void depart(PlayerQuitEvent event) {
        attentes.remove(event.getPlayer().getUniqueId());
        utilises.remove(event.getPlayer().getUniqueId());
    }

    /** Arrêt du plugin : on ne laisse aucun joueur devant une fenêtre qui ne répondra plus. */
    public void arreter() {
        for (UUID id : List.copyOf(attentes.keySet())) {
            Player joueur = Bukkit.getPlayer(id);
            if (joueur != null) fermer(joueur);
        }
        attentes.clear();
        utilises.clear();
    }
}
