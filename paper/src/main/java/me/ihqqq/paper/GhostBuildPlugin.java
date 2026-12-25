package me.ihqqq.paper;

import java.util.concurrent.Executor;
import me.ihqqq.core.port.OwnershipStore;
import me.ihqqq.core.port.BlueprintRepository;
import me.ihqqq.paper.easy.AutoBuildService;
import me.ihqqq.paper.easy.EasyPlaceService;
import me.ihqqq.core.config.AutoBuildSettings;
import me.ihqqq.paper.easy.FloatingBlocks;
import me.ihqqq.paper.easy.ChestLinks;
import me.ihqqq.core.config.AimSettings;
import me.ihqqq.core.config.EasyPlaceSettings;
import me.ihqqq.paper.protect.ProtectionGuard;
import me.ihqqq.paper.adapter.WorldGuardCheck;
import me.ihqqq.paper.adapter.AreaCheck;
import me.ihqqq.paper.adapter.GriefPreventionCheck;
import java.util.logging.Level;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.nio.file.StandardCopyOption;
import me.ihqqq.paper.storage.JdbcStorage;
import me.ihqqq.paper.command.GrantCommands;
import me.ihqqq.core.config.OwnershipSettings;
import me.ihqqq.core.config.ProgressSettings;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariConfig;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import me.ihqqq.core.config.RenderSettings;
import me.ihqqq.core.config.Settings;
import me.ihqqq.core.service.BlueprintCache;
import me.ihqqq.core.service.ImportService;
import me.ihqqq.paper.adapter.Scheduler;
import me.ihqqq.paper.adapter.WorldEditSchematicLoader;
import me.ihqqq.paper.command.BlueprintImporter;
import me.ihqqq.paper.command.GhostBuildCommand;
import me.ihqqq.paper.render.BlockDisplayRenderer;
import me.ihqqq.paper.render.CameraSwitch;
import me.ihqqq.paper.render.Overview;
import me.ihqqq.paper.render.PacketCamera;
import me.ihqqq.paper.render.PlacementController;
import me.ihqqq.paper.storage.YamlBlueprintRepository;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class GhostBuildPlugin extends JavaPlugin {

    private Messages messages;
    private ImportService importService;
    private BlueprintCache cache;
    private BlueprintImporter importer;
    private PlacementController placements;
    private JdbcStorage storage;
    private PacketCamera packetCamera;
    private AimSettings currentAim;
    private RenderSettings currentRender;
    private EasyPlaceSettings easyPlaceSettings;
    private EasyPlaceService easyPlace;
    private ChestLinks chestLinks;
    private AutoBuildSettings autoBuildSettings;
    private AutoBuildService autoBuild;
    private OwnershipSettings ownershipSettings;
    private GrantCommands grants;
    private HikariDataSource dataSource;
    private ExecutorService database;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        for (String lang : List.of("vi", "en")) {
            if (!new File(getDataFolder(), "lang/" + lang + ".yml").exists()) {
                saveResource("lang/" + lang + ".yml", false);
            }
        }
        try {
            Files.createDirectories(schematicDirectory());
            reload();
            start();
        } catch (IOException | RuntimeException e) {
            getLogger().log(Level.SEVERE, "Không khởi động được", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register(new GhostBuildCommand(this).node(), "Lệnh GhostBuild"));
    }

    private void start() throws IOException {
        Scheduler scheduler = new Scheduler(this);
        dataSource = openDatabase();
        storage = new JdbcStorage(dataSource);
        migrateYaml(storage);
        database = Executors.newSingleThreadExecutor(task -> new Thread(task, "GhostBuild-database"));
        importer = new BlueprintImporter(scheduler, storage,
                () -> importService, () -> cache, () -> messages, getLogger());
        placements = new PlacementController(scheduler, storage, () -> cache, () -> importService,
                () -> messages, getLogger(), new BlockDisplayRenderer(this), renderSettings(), storage, database,
                () -> ownershipSettings, progressSettings(), protectionGuard(), storage);
        placements.configureOffline(offlineKeepMinutes());
        grants = new GrantCommands(storage, storage, placements, database, scheduler,
                () -> messages, () -> ownershipSettings, getLogger());
        chestLinks = new ChestLinks(this, placements, () -> messages, () -> easyPlaceSettings, storage, database,
                scheduler);
        getServer().getPluginManager().registerEvents(chestLinks, this);
        FloatingBlocks floating = new FloatingBlocks(this);
        getServer().getPluginManager().registerEvents(floating, this);
        easyPlace = new EasyPlaceService(this, placements, chestLinks, floating, () -> messages,
                () -> easyPlaceSettings);
        autoBuild = new AutoBuildService(scheduler, placements, chestLinks, floating, () -> messages,
                () -> autoBuildSettings, () -> currentRender);
        getServer().getPluginManager().registerEvents(autoBuild, this);
        placements.progress().chestCounter(chestLinks::counter);
        getServer().getPluginManager().registerEvents(easyPlace, this);
        PlacementController controller = placements;
        Overview teleportCamera = new Overview(this, scheduler, () -> messages, controller::abortAim);
        getServer().getPluginManager().registerEvents(teleportCamera, this);
        // Chỉ nạp lớp dùng PacketEvents khi plugin đó có mặt
        if (getServer().getPluginManager().isPluginEnabled("packetevents")) {
            packetCamera = new PacketCamera(scheduler, () -> messages, controller::confirm, controller::abortAim,
                    controller::rotateAim);
            packetCamera.register();
            getServer().getPluginManager().registerEvents(packetCamera, this);
        }
        controller.overview(new CameraSwitch(packetCamera, teleportCamera, () -> currentAim));
        getServer().getPluginManager().registerEvents(placements, this);
        placements.configureAim(aimSettings());
        scheduler.repeating(placements::tick);
        scheduler.repeating(easyPlace::tick);
        scheduler.repeating(autoBuild::tick);
        // Plugin được nạp lại khi đang có người chơi
        getServer().getOnlinePlayers().forEach(placements::resume);
        getServer().getOnlinePlayers().forEach(chestLinks::load);
    }

    private HikariDataSource openDatabase() {
        HikariConfig config = new HikariConfig();
        if ("mysql".equalsIgnoreCase(getConfig().getString("database.type"))) {
            config.setJdbcUrl("jdbc:mysql://" + getConfig().getString("database.mysql.host") + ":"
                    + getConfig().getInt("database.mysql.port") + "/"
                    + getConfig().getString("database.mysql.database"));
            config.setUsername(getConfig().getString("database.mysql.username"));
            config.setPassword(getConfig().getString("database.mysql.password"));
            config.setDriverClassName("com.mysql.cj.jdbc.Driver");
            config.setMaximumPoolSize(4);
        } else {
            config.setJdbcUrl("jdbc:sqlite:" + getDataFolder().toPath().resolve("data.db"));
            config.setDriverClassName("org.sqlite.JDBC");
            config.setMaximumPoolSize(1);
        }
        config.setPoolName("GhostBuild");
        return new HikariDataSource(config);
    }

    /** Chuyển dữ liệu blueprints.yml của bản cũ sang database, chỉ một lần. */
    private void migrateYaml(JdbcStorage storage) throws IOException {
        Path old = getDataFolder().toPath().resolve("blueprints.yml");
        if (!Files.exists(old) || !storage.all().isEmpty()) {
            return;
        }
        for (var info : new YamlBlueprintRepository(old).all()) {
            storage.save(info);
        }
        Files.move(old, old.resolveSibling("blueprints.yml.migrated"), StandardCopyOption.REPLACE_EXISTING);
        getLogger().info("Đã chuyển blueprints.yml sang database");
    }

    public GrantCommands grants() {
        return grants;
    }

    @Override
    public void onDisable() {
        if (easyPlace != null) {
            easyPlace.shutdown();
        }
        if (placements != null) {
            placements.shutdown();
            if (packetCamera != null) {
                packetCamera.unregister();
            }
        }
        if (database != null) {
            database.shutdown();
            try {
                if (!database.awaitTermination(10, TimeUnit.SECONDS)) {
                    getLogger().severe("Database chưa xử lý xong khi tắt plugin");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (dataSource != null) {
            dataSource.close();
        }
    }

    public void reload() {
        reloadConfig();
        Settings settings = Settings.read(getConfig()::get, getLogger()::warning);
        String lang = "en".equals(getConfig().getString("language")) ? "en" : "vi";
        String langPath = "lang/" + lang + ".yml";
        YamlConfiguration text = YamlConfiguration.loadConfiguration(new File(getDataFolder(), langPath));
        // Câu nào file cũ chưa có thì lấy từ jar
        text.setDefaults(YamlConfiguration.loadConfiguration(
                new InputStreamReader(Objects.requireNonNull(getResource(langPath)), StandardCharsets.UTF_8)));
        messages = new Messages(text);
        currentRender = renderSettings();
        easyPlaceSettings = EasyPlaceSettings.read(getConfig()::get, getLogger()::warning);
        autoBuildSettings = AutoBuildSettings.read(getConfig()::get, getLogger()::warning);
        ownershipSettings = OwnershipSettings.read(getConfig()::get, getLogger()::warning);
        importService = new ImportService(settings, schematicDirectory(), new WorldEditSchematicLoader());
        cache = new BlueprintCache(settings.cacheSize(),
                Duration.ofMinutes(settings.cacheExpireMinutes()), System::nanoTime);
        if (placements != null) {
            placements.configure(renderSettings());
            placements.configureAim(aimSettings());
            placements.configureProgress(progressSettings());
            placements.configureOffline(offlineKeepMinutes());
        }
    }

    public AutoBuildService autoBuild() {
        return autoBuild;
    }

    public EasyPlaceService easyPlace() {
        return easyPlace;
    }

    public ChestLinks chestLinks() {
        return chestLinks;
    }

    private ProtectionGuard protectionGuard() {
        // Chỉ nạp lớp adapter khi plugin tương ứng có mặt
        List<AreaCheck> checks = new ArrayList<>();
        if (getServer().getPluginManager().getPlugin("WorldGuard") != null) {
            checks.add(new WorldGuardCheck());
        }
        if (getServer().getPluginManager().getPlugin("GriefPrevention") != null) {
            checks.add(new GriefPreventionCheck());
        }
        return new ProtectionGuard(checks, () -> getConfig().getBoolean("protection.enabled", true), getLogger());
    }

    private int offlineKeepMinutes() {
        return getConfig().getInt("performance.placements.offline-keep-minutes");
    }

    private ProgressSettings progressSettings() {
        return ProgressSettings.read(getConfig()::get, getLogger()::warning);
    }

    private AimSettings aimSettings() {
        currentAim = AimSettings.read(getConfig()::get, getLogger()::warning);
        return currentAim;
    }

    private RenderSettings renderSettings() {
        return RenderSettings.read(getConfig()::get, getLogger()::warning);
    }

    public BlueprintRepository blueprints() {
        return storage;
    }

    public OwnershipStore ownership() {
        return storage;
    }

    public Executor databaseExecutor() {
        return database;
    }

    public PlacementController placements() {
        return placements;
    }

    private Path schematicDirectory() {
        return getDataFolder().toPath().resolve("schematics");
    }

    public BlueprintImporter importer() {
        return importer;
    }

    public Messages messages() {
        return messages;
    }
}
