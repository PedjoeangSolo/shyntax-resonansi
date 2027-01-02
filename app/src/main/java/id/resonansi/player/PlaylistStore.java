package id.resonansi.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Named track lists saved on the device. */
final class PlaylistStore {
    private final SharedPreferences prefs;
    private final Map<String, List<QueueStore.Track>> playlists = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    PlaylistStore(Context context) {
        prefs = context.getSharedPreferences("resonansi_playlists", Context.MODE_PRIVATE);
        try {
            JSONObject saved = new JSONObject(prefs.getString("playlists", "{}"));
            JSONArray names = saved.names();
            for (int i = 0; names != null && i < names.length(); i++) {
                String name = names.getString(i);
                JSONArray items = saved.getJSONArray(name);
                List<QueueStore.Track> tracks = new ArrayList<>();
                for (int j = 0; j < items.length(); j++) {
                    JSONObject item = items.getJSONObject(j);
                    tracks.add(new QueueStore.Track(Uri.parse(item.getString("uri")),
                            item.getString("title"), true));
                }
                playlists.put(name, tracks);
            }
        } catch (JSONException ignored) {
            // Keep the playlists read before the damaged data.
        }
    }

    List<String> names() {
        return new ArrayList<>(playlists.keySet());
    }

    boolean exists(String name) {
        return playlists.containsKey(name);
    }

    List<QueueStore.Track> tracks(String name) {
        List<QueueStore.Track> tracks = playlists.get(name);
        return tracks == null ? new ArrayList<>() : new ArrayList<>(tracks);
    }

    /** Saves the tracks that will still be readable later, replacing a playlist of the same name. */
    void save(String name, List<QueueStore.Track> tracks) {
        List<QueueStore.Track> kept = new ArrayList<>();
        for (QueueStore.Track track : tracks) if (track.persistent) kept.add(track);
        playlists.remove(name);
        playlists.put(name, kept);
        write();
    }

    void delete(String name) {
        playlists.remove(name);
        write();
    }

    boolean contains(Uri uri) {
        for (List<QueueStore.Track> tracks : playlists.values()) {
            for (QueueStore.Track track : tracks) if (track.uri.equals(uri)) return true;
        }
        return false;
    }

    private void write() {
        JSONObject saved = new JSONObject();
        try {
            for (Map.Entry<String, List<QueueStore.Track>> playlist : playlists.entrySet()) {
                JSONArray items = new JSONArray();
                for (QueueStore.Track track : playlist.getValue()) {
                    items.put(new JSONObject().put("uri", track.uri.toString()).put("title", track.title));
                }
                saved.put(playlist.getKey(), items);
            }
        } catch (JSONException error) {
            throw new IllegalStateException("Playlist serialization failed", error);
        }
        prefs.edit().putString("playlists", saved.toString()).apply();
    }
}
