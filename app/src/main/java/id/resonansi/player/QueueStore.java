package id.resonansi.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

final class QueueStore {
    static final class Track {
        final Uri uri;
        final String title;
        final boolean persistent;

        Track(Uri uri, String title, boolean persistent) {
            this.uri = uri;
            this.title = title;
            this.persistent = persistent;
        }

        MediaItem mediaItem() {
            return new MediaItem.Builder()
                    .setUri(uri)
                    .setMediaId(uri.toString())
                    .setMediaMetadata(new MediaMetadata.Builder().setTitle(title).build())
                    .build();
        }
    }

    private final SharedPreferences prefs;

    QueueStore(Context context) {
        prefs = context.getSharedPreferences("resonansi", Context.MODE_PRIVATE);
    }

    List<Track> restoreTracks() {
        List<Track> tracks = new ArrayList<>();
        try {
            JSONArray saved = new JSONArray(prefs.getString("queue", "[]"));
            for (int i = 0; i < saved.length(); i++) {
                JSONObject item = saved.getJSONObject(i);
                tracks.add(new Track(Uri.parse(item.getString("uri")), item.getString("title"), true));
            }
        } catch (JSONException ignored) {
            // Play back any valid entries read before encountering damaged data.
        }
        return tracks;
    }

    void save(List<Track> tracks, String activeUri, long position) {
        JSONArray saved = new JSONArray();
        for (Track track : tracks) {
            if (!track.persistent) continue;
            JSONObject item = new JSONObject();
            try {
                item.put("uri", track.uri.toString());
                item.put("title", track.title);
                saved.put(item);
            } catch (JSONException error) {
                throw new IllegalStateException("Invalid queue entry", error);
            }
        }
        prefs.edit().putString("queue", saved.toString()).putString("activeUri", activeUri)
                .putLong("position", position).apply();
    }

    void savePosition(String activeUri, long position) {
        prefs.edit().putString("activeUri", activeUri).putLong("position", position).apply();
    }

    void saveModes(int repeat, boolean shuffle) {
        prefs.edit().putInt("repeat", repeat).putBoolean("shuffle", shuffle).apply();
    }

    String activeUri() {
        return prefs.getString("activeUri", "");
    }

    long position() {
        return prefs.getLong("position", 0);
    }

    int visualStyle() {
        return prefs.getInt("style", VisualizerPreset.SPECTRUM);
    }

    int palette() {
        return prefs.getInt("palette", 0);
    }

    int repeatMode() {
        return prefs.getInt("repeat", 0);
    }

    boolean shuffle() {
        return prefs.getBoolean("shuffle", false);
    }

    void saveSettings(int style, int palette, int repeat, boolean shuffle) {
        prefs.edit().putInt("style", style).putInt("palette", palette)
                .putInt("repeat", repeat).putBoolean("shuffle", shuffle).apply();
    }
}
