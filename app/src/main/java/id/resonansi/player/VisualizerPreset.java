package id.resonansi.player;

import org.json.JSONException;
import org.json.JSONObject;

final class VisualizerPreset {
    static final int SPECTRUM = 0;
    static final int WAVEFORM = 1;
    static final int ORBIT = 2;
    static final int MIRROR = 3;
    static final int PULSE = 4;
    static final int RIBBON = 5;
    static final String[] STYLES = {"Spektrum", "Gelombang", "Orbit", "Cermin", "Denyut", "Pita"};
    static final String[] COLORS = {"Limau", "Sian", "Merah muda", "Ungu", "Putih", "Jingga"};
    static final int[] TINTS = {0xffcdfa79, 0xff75e7fc, 0xffffa8cb, 0xffc8b0ff, 0xfff2f6fa, 0xffffbd70};
    static final String[] BACKGROUNDS = {"Senja biru", "Hitam", "Ungu malam", "Hijau gelap"};
    static final int[] BACKGROUND_START = {0xff162735, 0xff191919, 0xff2d2345, 0xff19352b};
    static final int[] BACKGROUND_END = {0xff101822, 0xff070707, 0xff121026, 0xff101e1a};
    static final int MIN_RESPONSE = 25;
    static final int MAX_RESPONSE = 200;
    static final VisualizerPreset[] BUILT_IN = {
            new VisualizerPreset("Limau Studio", SPECTRUM, 0, 0, 100),
            new VisualizerPreset("Gelombang Sian", WAVEFORM, 1, 1, 120),
            new VisualizerPreset("Orbit Malam", ORBIT, 3, 2, 130),
            new VisualizerPreset("Cermin Neon", MIRROR, 2, 1, 125),
            new VisualizerPreset("Denyut Senja", PULSE, 5, 2, 135),
            new VisualizerPreset("Pita Zamrud", RIBBON, 4, 3, 115)
    };

    final String name;
    final int style;
    final int palette;
    final int background;
    final int response;
    final String vizTemplate;

    VisualizerPreset(String name, int style, int palette, int background, int response) {
        this(name, style, palette, background, response, "");
    }

    VisualizerPreset(String name, int style, int palette, int background, int response, String vizTemplate) {
        this.name = name;
        this.style = Math.max(0, Math.min(STYLES.length - 1, style));
        this.palette = Math.max(0, Math.min(TINTS.length - 1, palette));
        this.background = Math.max(0, Math.min(BACKGROUNDS.length - 1, background));
        this.response = Math.max(MIN_RESPONSE, Math.min(MAX_RESPONSE, response));
        this.vizTemplate = vizTemplate == null ? "" : vizTemplate;
    }

    boolean hasVizTemplate() {
        return !vizTemplate.isEmpty();
    }

    String styleLabel() {
        return hasVizTemplate() ? "Template .viz" : STYLES[style];
    }

    VisualizerPreset withStyle(int style) {
        return new VisualizerPreset(name, style, palette, background, response, vizTemplate);
    }

    VisualizerPreset withPalette(int palette) {
        return new VisualizerPreset(name, style, palette, background, response, vizTemplate);
    }

    static VisualizerPreset fromJson(JSONObject object) {
        return new VisualizerPreset(object.optString("name", "Preset"), object.optInt("style", SPECTRUM),
                object.optInt("palette", 0), object.optInt("background", 0), object.optInt("response", 100),
                object.optString("vizTemplate", ""));
    }

    JSONObject toJson() {
        try {
            JSONObject obj = new JSONObject().put("name", name).put("style", style).put("palette", palette)
                    .put("background", background).put("response", response);
            if (hasVizTemplate()) obj.put("vizTemplate", vizTemplate);
            return obj;
        } catch (JSONException error) {
            throw new IllegalStateException("Preset serialization failed", error);
        }
    }
}
