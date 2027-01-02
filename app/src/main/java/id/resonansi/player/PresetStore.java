package id.resonansi.player;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

final class PresetStore {
    private final Context appContext;
    private final SharedPreferences prefs;
    private final List<VisualizerPreset> saved = new ArrayList<>();

    PresetStore(Context context) {
        appContext = context.getApplicationContext();
        prefs = appContext.getSharedPreferences("resonansi_presets", Context.MODE_PRIVATE);
        if (!prefs.contains("presets")) {
            for (VisualizerPreset preset : VisualizerPreset.BUILT_IN) saved.add(preset);
            persist();
            return;
        }
        try {
            JSONArray array = new JSONArray(prefs.getString("presets", "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject preset = array.optJSONObject(i);
                if (preset != null) saved.add(VisualizerPreset.fromJson(preset));
            }
        } catch (JSONException ignored) {
            // An unreadable list can be replaced by saving a new preset.
        }
    }

    List<VisualizerPreset> presets() {
        return new ArrayList<>(saved);
    }

    VisualizerPreset active(int previousStyle, int previousPalette) {
        try {
            return VisualizerPreset.fromJson(new JSONObject(prefs.getString("active", "")));
        } catch (JSONException ignored) {
            return new VisualizerPreset("Preset saya", previousStyle, previousPalette, 0, 100);
        }
    }

    void activate(VisualizerPreset preset) {
        prefs.edit().putString("active", preset.toJson().toString()).apply();
    }

    void save(int index, VisualizerPreset preset) {
        if (index < 0) saved.add(preset);
        else saved.set(index, preset);
        persist();
    }

    void delete(int index) {
        VisualizerPreset removed = saved.remove(index);
        persist();
        if (removed.hasVizTemplate()) {
            boolean stillUsed = false;
            for (VisualizerPreset item : saved) {
                if (removed.vizTemplate.equals(item.vizTemplate)) {
                    stillUsed = true;
                    break;
                }
            }
            if (!stillUsed) VizTemplate.delete(appContext, removed.vizTemplate);
        }
    }

    private void persist() {
        JSONArray array = new JSONArray();
        for (VisualizerPreset preset : saved) array.put(preset.toJson());
        prefs.edit().putString("presets", array.toString()).apply();
    }
}
