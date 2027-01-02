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
    static final String[] COLORS = {"Limau", "Sian", "Merah muda", "Ungu", "Putih", "Jingga", "Pelangi", "Kustom"};
    static final int[] TINTS = {0xffcdfa79, 0xff75e7fc, 0xffffa8cb, 0xffc8b0ff, 0xfff2f6fa, 0xffffbd70};
    static final String[] BACKGROUNDS = {"Senja biru", "Hitam", "Ungu malam", "Hijau gelap"};
    static final int[] BACKGROUND_START = {0xff162735, 0xff191919, 0xff2d2345, 0xff19352b};
    static final int[] BACKGROUND_END = {0xff101822, 0xff070707, 0xff121026, 0xff101e1a};
    static final int MIN_RESPONSE = 25;
    static final int MAX_RESPONSE = 200;
    /** Colour choices after the fixed TINTS. */
    static final int RAINBOW = 6;
    static final int CUSTOM = 7;
    static final int MIN_SIZE = 50;
    static final int MAX_SIZE = 130;
    static final int MIN_THICKNESS = 40;
    static final int MAX_THICKNESS = 200;
    static final int MAX_SMOOTHNESS = 95;
    static final int DEFAULT_SMOOTHNESS = 83;
    static final int MAX_HUE = 359;

    final String name;
    final int style;
    final int palette;
    final int background;
    final int response;
    /** Drawing scale in percent. */
    final int size;
    /** Line and bar width in percent. */
    final int thickness;
    /** How slowly bars fall, in percent of the previous height kept per frame. */
    final int smoothness;
    /** Hue in degrees, used by the custom colour. */
    final int hue;

    VisualizerPreset(String name, int style, int palette, int background, int response) {
        this(name, style, palette, background, response, 100, 100, DEFAULT_SMOOTHNESS, 0);
    }

    VisualizerPreset(String name, int style, int palette, int background, int response,
            int size, int thickness, int smoothness, int hue) {
        this.name = name;
        this.style = clamp(style, 0, STYLES.length - 1);
        this.palette = clamp(palette, 0, COLORS.length - 1);
        this.background = clamp(background, 0, BACKGROUNDS.length - 1);
        this.response = clamp(response, MIN_RESPONSE, MAX_RESPONSE);
        this.size = clamp(size, MIN_SIZE, MAX_SIZE);
        this.thickness = clamp(thickness, MIN_THICKNESS, MAX_THICKNESS);
        this.smoothness = clamp(smoothness, 0, MAX_SMOOTHNESS);
        this.hue = clamp(hue, 0, MAX_HUE);
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    static VisualizerPreset fromJson(JSONObject object) {
        return new VisualizerPreset(object.optString("name", "Preset"), object.optInt("style", SPECTRUM),
                object.optInt("palette", 0), object.optInt("background", 0), object.optInt("response", 100),
                object.optInt("size", 100), object.optInt("thickness", 100),
                object.optInt("smoothness", DEFAULT_SMOOTHNESS), object.optInt("hue", 0));
    }

    JSONObject toJson() {
        try {
            return new JSONObject().put("name", name).put("style", style).put("palette", palette)
                    .put("background", background).put("response", response)
                    .put("size", size).put("thickness", thickness)
                    .put("smoothness", smoothness).put("hue", hue);
        } catch (JSONException error) {
            throw new IllegalStateException("Preset serialization failed", error);
        }
    }
}
