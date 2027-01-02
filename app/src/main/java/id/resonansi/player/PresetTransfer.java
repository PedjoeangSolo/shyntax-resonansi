package id.resonansi.player;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.core.content.FileProvider;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

final class PresetTransfer {
    private static final String FORMAT = "resonansi-preset";
    private static final int VERSION = 1;
    private static final int MAX_FILE_BYTES = 16 * 1024;
    private static final int MAX_VIZ_FILE_BYTES = 48 * 1024 * 1024;

    static Intent shareIntent(Context context, VisualizerPreset preset) throws IOException {
        File directory = new File(context.getCacheDir(), "shared-presets");
        if (!directory.isDirectory() && !directory.mkdir()) throw new IOException("Cannot create preset directory");
        File file;
        String mimeType;
        if (preset.hasVizTemplate()) {
            file = VizTemplate.exportZipArchive(context, preset, directory);
            mimeType = "application/octet-stream";
        } else {
            file = File.createTempFile("resonansi-preset-", ".json", directory);
            try (FileOutputStream output = new FileOutputStream(file)) {
                JSONObject payload = new JSONObject().put("format", FORMAT).put("version", VERSION)
                        .put("preset", preset.toJson());
                output.write(payload.toString(2).getBytes(StandardCharsets.UTF_8));
            } catch (JSONException error) {
                throw new IOException("Cannot serialize preset", error);
            }
            mimeType = "application/json";
        }

        Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".presets", file);
        Intent share = new Intent(Intent.ACTION_SEND).setType(mimeType)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_TITLE, preset.name)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        share.setClipData(ClipData.newUri(context.getContentResolver(), preset.name, uri));
        return share;
    }

    static VisualizerPreset read(Context context, Uri uri) throws IOException {
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("Cannot open preset");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (bytes.size() + count > MAX_VIZ_FILE_BYTES) throw new IOException("Preset file is too large");
                bytes.write(buffer, 0, count);
            }
            byte[] raw = bytes.toByteArray();
            if (VizTemplate.isZipSignature(raw)) {
                return VizTemplate.importFromBytes(context, uri, raw);
            }
            String text = new String(raw, StandardCharsets.UTF_8);
            if (VizTemplate.looksLikeAveeSceneJson(text)) {
                return VizTemplate.importFromBytes(context, uri, raw);
            }
            if (raw.length > MAX_FILE_BYTES) throw new IOException("Preset file is too large");
            return parse(text);
        } catch (JSONException error) {
            throw new IOException("Invalid preset file", error);
        }
    }

    private static VisualizerPreset parse(String json) throws JSONException {
        JSONObject payload = new JSONObject(json);
        if (!FORMAT.equals(payload.getString("format")) || payload.getInt("version") != VERSION) {
            throw new JSONException("Unsupported preset format");
        }
        JSONObject preset = payload.getJSONObject("preset");
        String name = preset.getString("name").trim();
        if (name.isEmpty() || name.length() > 48) throw new JSONException("Invalid preset name");
        int style = inRange(preset.getInt("style"), 0, VisualizerPreset.STYLES.length - 1);
        int palette = inRange(preset.getInt("palette"), 0, VisualizerPreset.TINTS.length - 1);
        int background = inRange(preset.getInt("background"), 0, VisualizerPreset.BACKGROUND_START.length - 1);
        int response = inRange(preset.getInt("response"), VisualizerPreset.MIN_RESPONSE,
                VisualizerPreset.MAX_RESPONSE);
        return new VisualizerPreset(name, style, palette, background, response);
    }

    private static int inRange(int value, int minimum, int maximum) throws JSONException {
        if (value < minimum || value > maximum) throw new JSONException("Unsupported preset value");
        return value;
    }
}
