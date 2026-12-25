package me.ihqqq.core.config;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AutoBuildSettingsTest {

    @Test
    void invalidValuesFallBackWithWarning() {
        List<String> warnings = new ArrayList<>();
        Map<String, Object> source = Map.of("autobuild.interval-ticks", 0, "autobuild.max-blocks-per-tick", 2);
        AutoBuildSettings settings = AutoBuildSettings.read(source::get, warnings::add);
        assertEquals(4, settings.intervalTicks());
        assertEquals(2, settings.blocksPerTick());
        assertEquals(4, warnings.size());
    }
}
