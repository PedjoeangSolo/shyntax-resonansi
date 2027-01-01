package id.resonansi.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

final class ExportDraft {
    final QueueStore.Track track;
    final VisualizerPreset preset;
    final VideoAspect aspect;
    final ExportQuality quality;
    final long from, to;
    final VideoLayers layers;

    ExportDraft(QueueStore.Track track, VisualizerPreset preset, VideoAspect aspect, ExportQuality quality,
            long from, long to, VideoLayers layers) {
        this.track = track;
        this.preset = preset;
        this.aspect = aspect;
        this.quality = quality;
        this.from = from;
        this.to = to;
        this.layers = layers;
    }

    static final class Store {
        private final SharedPreferences prefs;
        private final AtomicFile image;
        private Bitmap lastCover;

        Store(Context context) {
            prefs = context.getSharedPreferences("export_draft", Context.MODE_PRIVATE);
            image = new AtomicFile(new File(context.getFilesDir(), "draft-cover.png"));
        }

        ExportDraft load() {
            try {
                JSONObject data = new JSONObject(prefs.getString("draft", ""));
                lastCover = null;
                if (data.getBoolean("cover")) {
                    try (java.io.FileInputStream input = image.openRead()) {
                        lastCover = BitmapFactory.decodeStream(input);
                    } catch (IOException ignored) {
                        // The remaining draft can still be restored.
                    }
                }
                return new ExportDraft(new QueueStore.Track(Uri.parse(data.getString("uri")),
                        data.getString("track"), true), VisualizerPreset.fromJson(data.getJSONObject("preset")),
                        VideoAspect.valueOf(data.getString("aspect")), ExportQuality.valueOf(data.getString("quality")),
                        data.getLong("from"), data.getLong("to"), new VideoLayers(lastCover,
                        data.getString("title"), placement(data.getJSONArray("image")), placement(data.getJSONArray("text"))));
            } catch (JSONException | IllegalArgumentException error) {
                return null;
            }
        }

        void save(ExportDraft draft) throws IOException {
            Bitmap cover = draft.layers.cover;
            if (cover != null && cover != lastCover) {
                FileOutputStream output = image.startWrite();
                try {
                    if (!cover.compress(Bitmap.CompressFormat.PNG, 100, output)) throw new IOException("Cover encoding failed");
                    image.finishWrite(output);
                } catch (IOException | RuntimeException error) {
                    image.failWrite(output);
                    throw error;
                }
            }
            try {
                JSONObject data = new JSONObject().put("uri", draft.track.uri.toString())
                        .put("track", draft.track.title).put("preset", draft.preset.toJson())
                        .put("aspect", draft.aspect.name()).put("quality", draft.quality.name())
                        .put("from", draft.from).put("to", draft.to).put("cover", cover != null)
                        .put("title", draft.layers.title).put("image", values(draft.layers.coverPlacement))
                        .put("text", values(draft.layers.titlePlacement));
                prefs.edit().putString("draft", data.toString()).apply();
                lastCover = cover;
                if (cover == null) image.delete();
            } catch (JSONException error) {
                throw new IOException(error);
            }
        }

        private static JSONArray values(VideoLayers.Placement placement) {
            return new JSONArray().put(placement.x).put(placement.y).put(placement.size).put(placement.transparency);
        }

        private static VideoLayers.Placement placement(JSONArray values) throws JSONException {
            return new VideoLayers.Placement(values.getInt(0), values.getInt(1), values.getInt(2), values.getInt(3));
        }
    }
}
