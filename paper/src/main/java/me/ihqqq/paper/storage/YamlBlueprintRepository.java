package me.ihqqq.paper.storage;

import me.ihqqq.core.model.BlueprintInfo;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.port.BlueprintRepository;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Lưu tạm bằng YAML, giai đoạn 3 thay bằng SQLite sau cùng một interface. */
public final class YamlBlueprintRepository implements BlueprintRepository {

    private static final int VERSION = 1;

    private final Path file;
    private final Map<String, BlueprintInfo> entries = new LinkedHashMap<>();

    public YamlBlueprintRepository(Path file) throws IOException {
        this.file = file;
        if (!Files.exists(file)) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file.toFile());
        } catch (InvalidConfigurationException e) {
            throw new IOException(file.getFileName() + " bị hỏng", e);
        }
        if (yaml.getInt("version") != VERSION) {
            throw new IOException("Phiên bản blueprints.yml không được hỗ trợ");
        }
        ConfigurationSection section = yaml.getConfigurationSection("blueprints");
        if (section == null) {
            return;
        }
        for (String id : section.getKeys(false)) {
            ConfigurationSection s = section.getConfigurationSection(id);
            List<Integer> size = s.getIntegerList("size");
            entries.put(id, new BlueprintInfo(id, s.getString("file"),
                    new Vec3i(size.get(0), size.get(1), size.get(2)), s.getInt("blocks")));
        }
    }

    @Override
    public synchronized Optional<BlueprintInfo> find(String id) {
        return Optional.ofNullable(entries.get(id));
    }

    @Override
    public synchronized Collection<BlueprintInfo> all() {
        return List.copyOf(entries.values());
    }

    @Override
    public synchronized void save(BlueprintInfo info) throws IOException {
        Map<String, BlueprintInfo> next = new LinkedHashMap<>(entries);
        next.put(info.id(), info);
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("version", VERSION);
        for (BlueprintInfo i : next.values()) {
            String base = "blueprints." + i.id() + ".";
            yaml.set(base + "file", i.fileName());
            yaml.set(base + "size", List.of(i.size().x(), i.size().y(), i.size().z()));
            yaml.set(base + "blocks", i.blockCount());
        }
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, yaml.saveToString());
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        entries.put(info.id(), info);
    }
}
