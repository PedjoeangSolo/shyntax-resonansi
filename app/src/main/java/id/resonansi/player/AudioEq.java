package id.resonansi.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;

/** Manages optional Android Equalizer and BassBoost attached to the player's audio session. */
final class AudioEq {
    static final String[] PRESET_NAMES = {"Datar", "Bass Boost", "Pop", "Rock", "Vokal", "Elektronik"};
    /** Normalized 5-band curves (-1.0 to +1.0) mapped onto whatever band count the device exposes. */
    private static final float[][] CURVES = {
            {0.0f, 0.0f, 0.0f, 0.0f, 0.0f},      // Datar
            {0.75f, 0.45f, 0.0f, 0.1f, 0.2f},    // Bass Boost
            {-0.1f, 0.25f, 0.4f, 0.2f, -0.1f},   // Pop
            {0.45f, 0.2f, -0.15f, 0.3f, 0.5f},   // Rock
            {-0.2f, 0.1f, 0.55f, 0.45f, 0.1f},   // Vokal
            {0.6f, 0.3f, -0.1f, 0.35f, 0.65f}    // Elektronik
    };

    private final SharedPreferences prefs;
    private Equalizer equalizer;
    private BassBoost bassBoost;
    private int sessionId;
    private boolean enabled;
    private int presetIndex;
    private int bassStrength;

    AudioEq(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences("resonansi_eq", Context.MODE_PRIVATE);
        enabled = prefs.getBoolean("enabled", false);
        presetIndex = Math.max(0, Math.min(PRESET_NAMES.length - 1, prefs.getInt("preset", 0)));
        bassStrength = Math.max(0, Math.min(1000, prefs.getInt("bass", 0)));
    }

    boolean isEnabled() {
        return enabled;
    }

    int presetIndex() {
        return presetIndex;
    }

    int bassStrength() {
        return bassStrength;
    }

    String summary() {
        if (!enabled) return "Nonaktif";
        if (bassStrength > 0) {
            return PRESET_NAMES[presetIndex] + " · Bass " + (bassStrength / 10) + "%";
        }
        return PRESET_NAMES[presetIndex];
    }

    void attach(int audioSessionId) {
        if (audioSessionId <= 0 || audioSessionId == sessionId) return;
        release();
        sessionId = audioSessionId;
        try {
            equalizer = new Equalizer(0, audioSessionId);
            bassBoost = new BassBoost(0, audioSessionId);
            applyToEffects();
        } catch (RuntimeException ignored) {
            // Audio effects are optional and may be unavailable on some devices or emulators.
            release();
        }
    }

    void update(boolean enabled, int presetIndex, int bassStrength) {
        this.enabled = enabled;
        this.presetIndex = Math.max(0, Math.min(PRESET_NAMES.length - 1, presetIndex));
        this.bassStrength = Math.max(0, Math.min(1000, bassStrength));
        prefs.edit()
                .putBoolean("enabled", this.enabled)
                .putInt("preset", this.presetIndex)
                .putInt("bass", this.bassStrength)
                .apply();
        applyToEffects();
    }

    private void applyToEffects() {
        if (equalizer != null) {
            try {
                equalizer.setEnabled(enabled);
                if (enabled) {
                    short bands = equalizer.getNumberOfBands();
                    short[] range = equalizer.getBandLevelRange();
                    if (bands > 0 && range != null && range.length == 2) {
                        float[] curve = CURVES[presetIndex];
                        for (short b = 0; b < bands; b++) {
                            float pos = bands == 1 ? 0f : (float) b / (bands - 1) * (curve.length - 1);
                            float gain = interpolateCurve(curve, pos);
                            short level = (short) Math.round(gain >= 0 ? gain * range[1] : -gain * range[0]);
                            equalizer.setBandLevel(b, level);
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                // Ignore transient AudioEffect errors.
            }
        }
        if (bassBoost != null) {
            try {
                bassBoost.setEnabled(enabled && bassStrength > 0);
                if (enabled && bassStrength > 0 && bassBoost.getStrengthSupported()) {
                    bassBoost.setStrength((short) bassStrength);
                }
            } catch (RuntimeException ignored) {
                // Ignore unsupported BassBoost errors.
            }
        }
    }

    static float interpolateCurve(float[] curve, float pos) {
        if (curve == null || curve.length == 0) return 0f;
        if (pos <= 0f) return curve[0];
        if (pos >= curve.length - 1) return curve[curve.length - 1];
        int left = (int) Math.floor(pos);
        int right = Math.min(curve.length - 1, left + 1);
        float t = pos - left;
        return curve[left] + (curve[right] - curve[left]) * t;
    }

    void release() {
        if (equalizer != null) {
            try {
                equalizer.release();
            } catch (RuntimeException ignored) {}
            equalizer = null;
        }
        if (bassBoost != null) {
            try {
                bassBoost.release();
            } catch (RuntimeException ignored) {}
            bassBoost = null;
        }
        sessionId = 0;
    }
}
