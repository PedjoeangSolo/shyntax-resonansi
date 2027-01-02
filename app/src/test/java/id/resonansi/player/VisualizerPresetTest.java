package id.resonansi.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

public class VisualizerPresetTest {
    @Test
    public void builtInPresetsCoverAllStylesWithValidSettings() {
        Set<Integer> styles = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (VisualizerPreset preset : VisualizerPreset.BUILT_IN) {
            assertFalse(preset.name.trim().isEmpty());
            assertTrue("Duplicate preset name: " + preset.name, names.add(preset.name));
            assertTrue(preset.style >= 0 && preset.style < VisualizerPreset.STYLES.length);
            assertTrue(preset.palette >= 0 && preset.palette < VisualizerPreset.TINTS.length);
            assertTrue(preset.background >= 0 && preset.background < VisualizerPreset.BACKGROUNDS.length);
            assertTrue(preset.response >= VisualizerPreset.MIN_RESPONSE
                    && preset.response <= VisualizerPreset.MAX_RESPONSE);
            styles.add(preset.style);
        }
        assertEquals(VisualizerPreset.STYLES.length, styles.size());
    }

    @Test
    public void clampsOutOfRangeValues() {
        VisualizerPreset low = new VisualizerPreset("Low", -5, -1, -2, 0);
        assertEquals(0, low.style);
        assertEquals(0, low.palette);
        assertEquals(0, low.background);
        assertEquals(VisualizerPreset.MIN_RESPONSE, low.response);

        VisualizerPreset high = new VisualizerPreset("High", 99, 99, 99, 999);
        assertEquals(VisualizerPreset.STYLES.length - 1, high.style);
        assertEquals(VisualizerPreset.TINTS.length - 1, high.palette);
        assertEquals(VisualizerPreset.BACKGROUNDS.length - 1, high.background);
        assertEquals(VisualizerPreset.MAX_RESPONSE, high.response);
    }
}
