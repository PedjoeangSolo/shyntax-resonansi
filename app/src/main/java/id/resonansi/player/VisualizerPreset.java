package id.resonansi.player;

import org.json.JSONException;
import org.json.JSONObject;

final class VisualizerPreset {
    static final int SPECTRUM = 0;
    static final int WAVEFORM = 1;
    static final int ORBIT = 2;
    static final int PULSAR = 3;
    static final int MIRROR = 4;
    static final int PARTICLES = 5;
    static final String[] STYLES = {"Spektrum", "Gelombang", "Orbit", "Pulsar", "Cermin", "Partikel"};
    static final String[] COLORS = {"Limau", "Sian", "Merah muda", "Ungu", "Putih", "Jingga"};
    static final int[] TINTS = {0xffcdfa79, 0xff75e7fc, 0xffffa8cb, 0xffc8b0ff, 0xfff2f6fa, 0xffffbd70};
    static final String[] BACKGROUNDS = {"Senja biru", "Hitam", "Ungu malam", "Hijau gelap"};
    static final int[] BACKGROUND_START = {0xff162735, 0xff191919, 0xff2d2345, 0xff19352b};
    static final int[] BACKGROUND_END = {0xff101822, 0xff070707, 0xff121026, 0xff101e1a};
    static final int MIN_RESPONSE = 25;
    static final int MAX_RESPONSE = 200;

    final String name;
    final int style;
    final int palette;
    final int background;
    final int response;

    VisualizerPreset(String name, int style, int palette, int background, int response) {
        this.name = name;
        this.style = Math.max(0, Math.min(STYLES.length - 1, style));
        this.palette = Math.max(0, Math.min(TINTS.length - 1, palette));
        this.background = Math.max(0, Math.min(BACKGROUNDS.length - 1, background));
        this.response = Math.max(MIN_RESPONSE, Math.min(MAX_RESPONSE, response));
    }

    VisualizerPreset withStyle(int style) {
        return new VisualizerPreset(name, style, palette, background, response);
    }

    VisualizerPreset withPalette(int palette) {
        return new VisualizerPreset(name, style, palette, background, response);
    }

    static VisualizerPreset fromJson(JSONObject object) {
        return new VisualizerPreset(object.optString("name", "Preset"), object.optInt("style", SPECTRUM),
                object.optInt("palette", 0), object.optInt("background", 0), object.optInt("response", 100));
    }

    JSONObject toJson() {
        try {
            return new JSONObject().put("name", name).put("style", style).put("palette", palette)
                    .put("background", background).put("response", response);
        } catch (JSONException error) {
            throw new IllegalStateException("Preset serialization failed", error);
        }
    }
}
