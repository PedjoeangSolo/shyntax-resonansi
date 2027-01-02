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
        VisualizerPreset source = new VisualizerPreset("Senja 🎵", VisualizerPreset.ORBIT, VisualizerPreset.CUSTOM, 2, 135, 70, 150, 40, 210);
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
        assertEquals(source.size, imported.size);
        assertEquals(source.thickness, imported.thickness);
        assertEquals(source.smoothness, imported.smoothness);
        assertEquals(source.hue, imported.hue);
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
}
