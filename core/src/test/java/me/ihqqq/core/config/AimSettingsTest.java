package me.ihqqq.core.config;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AimSettingsTest {

    private static AimSettings.Camera camera(Object value, List<String> warnings) {
        Map<String, Object> source = Map.of("aim.preview", "shape", "aim.max-boxes", 300, "aim.overview", value);
        return AimSettings.read(source::get, warnings::add).camera();
    }

    @Test
    void readsNewAndOldOverviewValues() {
        List<String> warnings = new ArrayList<>();
        assertEquals(AimSettings.Camera.PACKET, camera("packet", warnings));
        assertEquals(AimSettings.Camera.PACKET, camera(true, warnings));
        assertEquals(AimSettings.Camera.TELEPORT, camera("teleport", warnings));
        assertEquals(AimSettings.Camera.OFF, camera(false, warnings));
        assertEquals(AimSettings.Camera.OFF, camera("off", warnings));
        assertEquals(0, warnings.size());
        assertEquals(AimSettings.Camera.PACKET, camera("abc", warnings));
        assertEquals(1, warnings.size());
    }
}
