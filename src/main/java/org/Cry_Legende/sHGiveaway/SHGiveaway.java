package org.Cry_Legende.sHGiveaway;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.milkbowl.vault.permission.Permission;
import org.Cry_Legende.sHGiveaway.command.GiveawayCommand;
import org.Cry_Legende.sHGiveaway.creation.Creation;
import org.Cry_Legende.sHGiveaway.creation.Fenetres;
import org.Cry_Legende.sHGiveaway.giveaway.GiveawayManager;
import org.Cry_Legende.sHGiveaway.listener.PlayerJoinListener;
import org.Cry_Legende.socle.DialogBlindness;
import org.Cry_Legende.socle.FichierConfig;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

public final class SHGiveaway extends JavaPlugin {

    /** Giveaways créés en jeu : le plugin écrit ce fichier lui-même. */
    public static final String CREATED_FILE = "giveaways.yml";

    private Permission permission;
    private GiveawayManager giveawayManager;
    private Fenetres windows;
    /** Aveugle le joueur tant qu'une fenêtre du plugin est affichée. */
    private DialogBlindness blindness;
    /** Fil principal du serveur ; sur DivineMC, Bukkit.isPrimaryThread() répond aussi vrai sur les fils de monde. */
    private Thread mainThread;
    private volatile FileConfiguration settings;
    private volatile FileConfiguration messages;
    /** Contenu de giveaways.yml ; null s'il était illisible au démarrage, et le plugin n'y écrit alors rien. */
    private YamlConfiguration created;

    /** Erreur de lecture d'un fichier de configuration : nom du fichier et cause. */
    public static final class ConfigException extends Exception {
        private final String file;

        ConfigException(String file, String message) {
            super(message);
            this.file = file;
        }

        public String getFile() {
            return file;
        }
    }

    /** Les trois fichiers que le staff peut modifier, lus ensemble pour un rechargement. */
    public record ConfigFiles(FileConfiguration settings, FileConfiguration messages, YamlConfiguration created) {
    }

    @Override
    public void onEnable() {
        mainThread = Thread.currentThread();
        declarePermissions();
        saveDefaultConfig();
        saveMessagesIfAbsent();
        settings = readOrBundled("config.yml");
        messages = readOrBundled("messages.yml");
        try {
            created = readCreated();
        } catch (ConfigException e) {
            getLogger().severe("Fichier " + CREATED_FILE + " illisible : ses giveaways sont à l'arrêt jusqu'à ce qu'il soit corrigé (/shgiveaway reload). " + e.getMessage());
        }

        if (!setupVault()) {
            getLogger().severe("Vault n'est pas disponible ou aucun provider de permissions n'a ete trouve.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        GiveawayManager manager = new GiveawayManager(this, permission);
        blindness = new DialogBlindness(this, settings.getBoolean("dialogs.blind"));
        windows = new Fenetres(this);
        // Le défilement et les fenêtres demandent leurs sons au gestionnaire : connu avant le premier tirage
        giveawayManager = manager;
        try {
            manager.load();
        } catch (IOException | InvalidConfigurationException e) {
            // Rien n'est gardé en mémoire : onDisable n'écrira pas par-dessus le fichier abîmé
            giveawayManager = null;
            getLogger().severe("data.yml est illisible : SHGiveaway s'arrête, pour ne refaire aucun tirage et ne perdre aucun lot. Corrigez-le, puis redémarrez le serveur. " + e.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        Bukkit.getPluginManager().registerEvents(new PlayerJoinListener(this), this);
        Bukkit.getPluginManager().registerEvents(windows, this);

        PluginCommand command = getCommand("shgiveaway");
        if (command != null) {
            GiveawayCommand giveawayCommand = new GiveawayCommand(this, manager, new Creation(this, manager, windows));
            command.setExecutor(giveawayCommand);
            command.setTabCompleter(giveawayCommand);
        }
    }

    @Override
    public void onDisable() {
        if (windows != null) {
            windows.arreter();
        }
        if (blindness != null) {
            blindness.shutdown();
        }
        if (giveawayManager != null) {
            giveawayManager.shutdown();
        }
    }

    public GiveawayManager getGiveawayManager() {
        return giveawayManager;
    }

    public DialogBlindness getBlindness() {
        return blindness;
    }

    /** Lance la tâche sur le fil principal : tout de suite si on y est déjà (pas sur un fil de monde), sinon au tick suivant. */
    public void onMain(Runnable task) {
        if (Thread.currentThread() == mainThread) {
            task.run();
        } else if (isEnabled()) {
            Bukkit.getScheduler().runTask(this, task);
        }
    }

    // ------------------------------------------------------------------ textes

    /** Texte de messages.yml, couleurs appliquées ; les paires de remplacements sont (placeholder, valeur). */
    public String message(String key, String... replacements) {
        String text = messages.getString(key);
        return text == null ? ChatColor.RED + "Message manquant : " + key : fill(text, replacements);
    }

    /** Message de plusieurs lignes de messages.yml. */
    public List<String> messageList(String key, String... replacements) {
        return messages.getStringList(key).stream().map(line -> fill(line, replacements)).toList();
    }

    /** Texte de messages.yml pour un titre ou une fenêtre. */
    public Component component(String key, String... replacements) {
        return colored(message(key, replacements));
    }

    /** Texte déjà mis en couleurs, pour un titre ou une fenêtre. */
    public static Component colored(String text) {
        return LegacyComponentSerializer.legacySection().deserialize(text);
    }

    private static String fill(String text, String... replacements) {
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            text = text.replace(replacements[i], replacements[i + 1]);
        }
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    /** « 1 participant », « 1 250 participants » : les mots viennent de la section words de messages.yml. */
    public String count(long number, String word) {
        return number(number) + " " + message("words." + word + (number < 2 ? "" : "s"));
    }

    /** Nombre écrit par groupes de trois chiffres. */
    public static String number(long number) {
        return String.valueOf(number).replaceAll("(?<=\\d)(?=(\\d{3})+$)", " ");
    }

    /** « 2 jours et 3 heures », « 45 minutes » : les deux plus grandes unités. */
    public String duration(Duration duration) {
        List<Durees.Partie> parts = Durees.parties(duration);
        return parts.isEmpty() ? message("words.less-than-a-minute")
            : String.join(" " + message("words.and") + " ", parts.stream().map(part -> count(part.nombre(), part.unite())).toList());
    }

    // ------------------------------------------------------------------ fichiers

    /** config.yml (giveaways, réglages, sons), tel que lu par le dernier chargement réussi. */
    @Override
    public FileConfiguration getConfig() {
        return settings != null ? settings : super.getConfig();
    }

    /** Giveaways créés en jeu, null si leur fichier était illisible au démarrage. */
    public YamlConfiguration getCreated() {
        return created;
    }

    public void setCreated(YamlConfiguration created) {
        this.created = created;
    }

    /**
     * Lit config.yml, messages.yml et giveaways.yml sans rien remplacer : si l'un d'eux est invalide, l'exception porte le
     * fichier en cause et l'ancienne configuration reste en place. Les fichiers lus sont appliqués par {@link #applyFiles}.
     */
    public ConfigFiles readFiles() throws ConfigException {
        // Un giveaway créé à l'instant n'est peut-être pas encore dans le fichier : la mémoire fait foi
        YamlConfiguration games = giveawayManager != null && giveawayManager.isCreatedFileLate() ? created : readCreated();
        return new ConfigFiles(readYaml("config.yml"), readYaml("messages.yml"), games);
    }

    public void applyFiles(ConfigFiles files) {
        settings = files.settings();
        messages = files.messages();
        created = files.created();
        blindness.setEnabled(settings.getBoolean("dialogs.blind"));
    }

    /**
     * Lit un fichier du dossier du plugin, complété des options nouvelles du jar (écrites dans le fichier), avec les
     * valeurs du jar par défaut. Les giveaways de config.yml sont ceux du serveur : l'exemple du jar n'y est jamais ajouté.
     */
    private YamlConfiguration readYaml(String name) throws ConfigException {
        try {
            return FichierConfig.charger(this, name, "config.yml".equals(name) ? new String[]{"giveaways"} : new String[0]);
        } catch (IOException | InvalidConfigurationException e) {
            throw new ConfigException(name, reason(e));
        }
    }

    private YamlConfiguration readCreated() throws ConfigException {
        YamlConfiguration yaml = new YamlConfiguration();
        File file = new File(getDataFolder(), CREATED_FILE);
        if (file.exists()) {
            try {
                yaml.load(file);
            } catch (IOException | InvalidConfigurationException e) {
                throw new ConfigException(CREATED_FILE, reason(e));
            }
        }
        return yaml;
    }

    private static String reason(Exception e) {
        Throwable cause = e instanceof InvalidConfigurationException && e.getCause() != null ? e.getCause() : e;
        return cause.getMessage() == null ? cause.toString() : cause.getMessage().lines().findFirst().orElse("");
    }

    /** Au démarrage, un fichier illisible est remplacé en mémoire par celui du jar. */
    private FileConfiguration readOrBundled(String name) {
        try {
            return readYaml(name);
        } catch (ConfigException e) {
            getLogger().severe("Fichier " + name + " illisible, valeurs du jar utilisées : " + e.getMessage());
            YamlConfiguration bundled = bundled(name);
            // Le giveaway d'exemple du jar n'est pas celui du serveur : il ne doit pas être tiré
            bundled.set("giveaways", null);
            return bundled;
        }
    }

    private YamlConfiguration bundled(String name) {
        try (InputStream in = getResource(name)) {
            return in == null ? new YamlConfiguration()
                : YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return new YamlConfiguration();
        }
    }

    /**
     * Premier démarrage avec ce fichier : messages.yml est créé à partir de la section messages de config.yml
     * (textes déjà en place), complétée par les textes du jar. La section de config.yml n'est plus lue ensuite.
     */
    private void saveMessagesIfAbsent() {
        File file = new File(getDataFolder(), "messages.yml");
        if (file.exists()) {
            return;
        }
        saveResource("messages.yml", false);
        var old = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "config.yml")).getConfigurationSection("messages");
        if (old == null) {
            return;
        }
        YamlConfiguration created = YamlConfiguration.loadConfiguration(file);
        for (String key : old.getKeys(false)) {
            if (old.isString(key) || old.isList(key)) {
                created.set(key, old.get(key));
            }
        }
        try {
            created.save(file);
            getLogger().info("Messages repris de config.yml dans messages.yml (la section messages de config.yml ne sert plus).");
        } catch (IOException e) {
            getLogger().warning("messages.yml non écrit : " + e.getMessage());
        }
    }

    /**
     * Permissions de plugin.yml : un chargement à chaud ne les enregistre pas. Sans effet au démarrage normal du serveur.
     */
    private void declarePermissions() {
        PluginManager manager = getServer().getPluginManager();
        for (org.bukkit.permissions.Permission declared : getPluginMeta().getPermissions()) {
            if (manager.getPermission(declared.getName()) == null) {
                manager.addPermission(declared);
            }
        }
    }

    private boolean setupVault() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) {
            return false;
        }

        RegisteredServiceProvider<Permission> rsp = getServer().getServicesManager().getRegistration(Permission.class);
        if (rsp == null) {
            return false;
        }

        permission = rsp.getProvider();
        return permission != null;
    }
}
