package id.resonansi.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class VizTemplateTest {
    @Test
    public void detectsZipAndAveeSceneSignatures() {
        assertTrue(VizTemplate.isZipSignature(new byte[]{0x50, 0x4b, 0x03, 0x04, 0x00}));
        assertFalse(VizTemplate.isZipSignature(new byte[]{'{', '"', 'a', '"'}));
        assertTrue(VizTemplate.looksLikeAveeSceneJson("{\"compositions\":[{\"elements\":[]}]}"));
        assertFalse(VizTemplate.looksLikeAveeSceneJson("{\"format\":\"resonansi-preset\",\"version\":1}"));
    }

    @Test
    public void parsesVectorsAndHslaColors() {
        float[] vec = VizTemplate.parseVec2("0.500000 0.750000", 0f, 0f);
        assertEquals(0.5f, vec[0], 0.0001f);
        assertEquals(0.75f, vec[1], 0.0001f);

        int white = VizTemplate.parseHslaColor("0.0 0.0 1.0 1.0", 0);
        assertEquals(0xffffffff, white);

        int redHalf = VizTemplate.parseHslaColor("0.0 1.0 0.5 0.5", 0);
        assertEquals(0x80ff0000, redHalf);
    }

    @Test
    public void sanitizesArchivePathsAndDisplayNames() {
        assertEquals("123456789", VizTemplate.sanitizeEntryName("../evil/123456789"));
        assertEquals("", VizTemplate.sanitizeEntryName(".."));
        String cleaned = VizTemplate.cleanDisplayName(
                "TEMPLATE_AVEE_PLAYER_DEMON_GIRL_INFERNO_(1920x1080p).viz");
        assertTrue(cleaned.length() <= 48);
        assertFalse(cleaned.endsWith(".viz"));
        assertTrue(cleaned.startsWith("TEMPLATE AVEE PLAYER DEMON GIRL INFERNO"));
    }

    @Test
    public void parsesSpawnAreasTimestampsAnd60FpsQualities() {
        assertEquals(VizTemplate.SpawnArea.CIRCLE, VizTemplate.parseSpawnArea("Circle"));
        assertEquals(VizTemplate.SpawnArea.POINT, VizTemplate.parseSpawnArea("Point"));
        assertEquals(VizTemplate.SpawnArea.RECTANGLE, VizTemplate.parseSpawnArea("Rectangle"));
        assertEquals(VizTemplate.SpawnArea.HORIZONTAL_LINE, VizTemplate.parseSpawnArea("HorizontalLine"));
        assertEquals("1:05", VizTemplate.formatTimestamp(65_000L));
        assertEquals("0:00", VizTemplate.formatTimestamp(-500L));
        assertEquals(30, ExportQuality.HD.fps);
        assertEquals(60, ExportQuality.HD_60.fps);
        assertEquals(60, ExportQuality.FULL_HD_60.fps);
    }

    @Test
    public void cleansFallbackTitlesAndInterpolatesEqCurves() {
        assertEquals("Demon Girl Inferno", AudioMetadata.cleanFallbackTitle("Demon Girl Inferno.mp3"));
        assertEquals("Track 01", AudioMetadata.cleanFallbackTitle("  Track 01.flac  "));
        assertEquals(0.5f, AudioEq.interpolateCurve(new float[]{0f, 1f}, 0.5f), 0.0001f);
        assertEquals(1f, AudioEq.interpolateCurve(new float[]{0f, 1f}, 5f), 0.0001f);
        assertEquals(6, AudioEq.PRESET_NAMES.length);
    }

    @Test
    public void detectsGifAndSamplesFrequencyBands() {
        assertTrue(VizTemplate.isGifSignature("GIF89a...".getBytes()));
        assertTrue(VizTemplate.isGifSignature("GIF87a...".getBytes()));
        assertFalse(VizTemplate.isGifSignature("PNG...".getBytes()));

        float[] bands = {1.0f, 0.5f, 0.0f, 0.0f, 0.25f};
        assertEquals(1.0f, VizRenderer.sampleBand(bands, 0f, 1f, 0, 5), 0.0001f);
        assertEquals(0.25f, VizRenderer.sampleBand(bands, 0f, 1f, 4, 5), 0.0001f);
        assertEquals(0.5f, VizRenderer.sampleBand(bands, 0f, 0.25f, 1, 2), 0.0001f);
        assertEquals(3, VizTemplate.StarterScene.values().length);
        assertEquals(4, VizTemplate.FONT_STYLES.length);
    }
}
