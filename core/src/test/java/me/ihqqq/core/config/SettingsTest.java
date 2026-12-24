package me.ihqqq.core.config;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SettingsTest {

    @Test
    void invalidValuesFallBackWithWarning() {
        List<String> warnings = new ArrayList<>();
        Map<String, Object> source = Map.of(
                "performance.schematic.max-volume", -1,
                "performance.schematic.max-blocks", "nhiều",
                "performance.schematic.cache-size", 5,
                "performance.schematic.cache-expire-minutes", 10,
                "performance.schematic.max-file-kb", 100);
        Settings settings = Settings.read(source::get, warnings::add);
        assertEquals(500_000, settings.maxVolume());
        assertEquals(100_000, settings.maxBlocks());
        assertEquals(5, settings.cacheSize());
        assertEquals(2, warnings.size());
    }
}
