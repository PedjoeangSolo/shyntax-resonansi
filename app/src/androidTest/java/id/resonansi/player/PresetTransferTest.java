package id.resonansi.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

@RunWith(AndroidJUnit4.class)
public class PresetTransferTest {
    @Test
    public void sharesAndImportsPresetWithAllSettings() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        VisualizerPreset source = new VisualizerPreset("Senja 🎵", VisualizerPreset.ORBIT, 3, 2, 135);
        Intent intent = PresetTransfer.shareIntent(context, source);

        assertEquals(Intent.ACTION_SEND, intent.getAction());
        assertEquals("application/json", intent.getType());
        assertTrue((intent.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        Uri uri = intent.getClipData().getItemAt(0).getUri();
        assertNotNull(uri);
        assertEquals("content", uri.getScheme());

        VisualizerPreset imported = PresetTransfer.read(context, uri);
        assertEquals(source.name, imported.name);
        assertEquals(source.style, imported.style);
        assertEquals(source.palette, imported.palette);
        assertEquals(source.background, imported.background);
        assertEquals(source.response, imported.response);
    }

    @Test
    public void rejectsAnUnsupportedPresetVersion() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File invalid = File.createTempFile("invalid-preset-", ".json", context.getCacheDir());
        try {
            try (FileOutputStream output = new FileOutputStream(invalid)) {
                output.write("{\"format\":\"resonansi-preset\",\"version\":2,\"preset\":{}}"
                        .getBytes(StandardCharsets.UTF_8));
            }
            try {
                PresetTransfer.read(context, Uri.fromFile(invalid));
                fail("An unsupported file must not be imported");
            } catch (IOException expected) {
                assertNotNull(expected.getCause());
            }
        } finally {
            invalid.delete();
        }
    }

    @Test
    public void importsAndRendersAveeVizArchive() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File vizFile = File.createTempFile("demon-girl-inferno-", ".viz", context.getCacheDir());
        VisualizerPreset imported = null;
        try {
            android.graphics.Bitmap art = android.graphics.Bitmap.createBitmap(16, 16,
                    android.graphics.Bitmap.Config.ARGB_8888);
            art.eraseColor(android.graphics.Color.RED);
            java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
            art.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, png);
            art.recycle();

            String scene = "{\"compositions\":[{\"elements\":["
                    + "{\"objType\":\"Image\",\"customImage\":{\"v\":\"local:1001\"},"
                    + "\"maskShape\":{\"v\":\"Circle\"},\"measurePos\":{\"measureWhat\":{\"v\":\"Beat\"},\"A\":{\"v\":0.5}},"
                    + "\"position\":{\"v\":\"0.5 0.5\"},\"scale\":{\"v\":\"1.0 1.0\"}},"
                    + "{\"objType\":\"Bars\",\"position\":{\"v\":\"0.5 0.5\"},"
                    + "\"ShapePath\":{\"v\":\"Circle\",\"radius\":{\"v\":1.0}},"
                    + "\"Segment1\":{\"v\":\"SharpBars\",\"colorFrom\":{\"v\":-1},\"colorTo\":{\"v\":-65536}},"
                    + "\"Segment2\":{\"v\":\"Line\",\"colorFrom\":{\"v\":-256}}},"
                    + "{\"objType\":\"Particles\",\"customImage\":{\"v\":\"local:1001\"},\"SpawnArea\":{\"v\":\"Circle\"},\"Speed\":{\"v\":60.0}},"
                    + "{\"objType\":\"Text\",\"text\":{\"v\":\"{Title} {TimeCurrent}/{TimeLength}\"},\"position\":{\"v\":\"0.5 0.85\"}},"
                    + "{\"objType\":\"BlurEffect\",\"blurRadius\":{\"v\":0.4}},"
                    + "{\"objType\":\"MotionBlurEffect\",\"amount\":{\"v\":0.5}},"
                    + "{\"objType\":\"RgbSplitEffect\",\"amount\":{\"v\":0.6}},"
                    + "{\"objType\":\"MirrorEffect\",\"mirrorMode\":{\"v\":\"Horizontal\"}}"
                    + "]}]}";

            try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(new FileOutputStream(vizFile))) {
                zip.putNextEntry(new java.util.zip.ZipEntry("scene.json"));
                zip.write(scene.getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                zip.putNextEntry(new java.util.zip.ZipEntry("1001"));
                zip.write(png.toByteArray());
                zip.closeEntry();
            }

            imported = PresetTransfer.read(context, Uri.fromFile(vizFile));
            assertTrue(imported.hasVizTemplate());
            assertEquals("Template .viz", imported.styleLabel());

            VizTemplate loaded = VizTemplate.load(context, imported.vizTemplate);
            assertNotNull(loaded);
            assertEquals(8, loaded.elements.size());

            android.graphics.Bitmap frame = android.graphics.Bitmap.createBitmap(128, 72,
                    android.graphics.Bitmap.Config.ARGB_8888);
            float[] bands = new float[VisualizerRenderer.BAND_COUNT];
            bands[0] = 0.8f;
            bands[1] = 0.6f;
            VisualizerRenderer renderer = new VisualizerRenderer();
            renderer.draw(context, new android.graphics.Canvas(frame),
                    128, 72, imported, bands, VideoLayers.EMPTY, 12_000L, 180_000L);
            renderer.release();
            assertTrue(frame.getPixel(64, 36) != android.graphics.Color.BLACK);
            frame.recycle();
        } finally {
            if (imported != null && imported.hasVizTemplate()) {
                VizTemplate.delete(context, imported.vizTemplate);
            }
            vizFile.delete();
        }
    }

    @Test
    public void createsSharesAndReimportsNewVizScene() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        VisualizerPreset created = null;
        VisualizerPreset reimported = null;
        try {
            created = VizTemplate.createNewScene(context, "Scene Inferno", VizTemplate.StarterScene.INFERNO_NEON);
            assertTrue(created.hasVizTemplate());
            Intent share = PresetTransfer.shareIntent(context, created);
            assertEquals("application/octet-stream", share.getType());
            Uri uri = share.getClipData().getItemAt(0).getUri();
            assertNotNull(uri);

            reimported = PresetTransfer.read(context, uri);
            assertTrue(reimported.hasVizTemplate());
            VizTemplate loaded = VizTemplate.load(context, reimported.vizTemplate);
            assertNotNull(loaded);
            assertEquals(5, loaded.elements.size());
        } finally {
            if (created != null && created.hasVizTemplate()) VizTemplate.delete(context, created.vizTemplate);
            if (reimported != null && reimported.hasVizTemplate()) VizTemplate.delete(context, reimported.vizTemplate);
        }
    }
}
