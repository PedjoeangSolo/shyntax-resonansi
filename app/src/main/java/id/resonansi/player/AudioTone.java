package id.resonansi.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.audiofx.Equalizer;
import android.util.Log;

/** The device equalizer on the player's audio session, with its settings remembered. */
final class AudioTone {
    private final SharedPreferences prefs;
    private Equalizer equalizer;

    AudioTone(Context context, int audioSessionId) {
        prefs = context.getSharedPreferences("resonansi_equalizer", Context.MODE_PRIVATE);
        try {
            equalizer = new Equalizer(0, audioSessionId);
            String[] saved = prefs.getString("levels", "").split(",");
            if (saved.length == bandCount()) {
                for (int band = 0; band < saved.length; band++) apply(band, Integer.parseInt(saved[band]));
            }
            equalizer.setEnabled(prefs.getBoolean("enabled", false));
        } catch (RuntimeException error) {
            // Some devices do not offer an equalizer, or refuse another instance.
            Log.w("ResonansiEqualizer", "Equalizer unavailable", error);
            release();
        }
    }

    boolean available() {
        return equalizer != null;
    }

    boolean enabled() {
        return available() && equalizer.getEnabled();
    }

    void setEnabled(boolean enabled) {
        if (!available()) return;
        equalizer.setEnabled(enabled);
        prefs.edit().putBoolean("enabled", enabled).apply();
    }

    int bandCount() {
        return available() ? equalizer.getNumberOfBands() : 0;
    }

    int centerHertz(int band) {
        return equalizer.getCenterFreq((short) band) / 1000;
    }

    /** Lowest level in millibels. */
    int minimum() {
        return equalizer.getBandLevelRange()[0];
    }

    /** Highest level in millibels. */
    int maximum() {
        return equalizer.getBandLevelRange()[1];
    }

    int level(int band) {
        return equalizer.getBandLevel((short) band);
    }

    void setLevel(int band, int millibels) {
        if (!available()) return;
        apply(band, millibels);
        StringBuilder levels = new StringBuilder();
        for (int i = 0; i < bandCount(); i++) levels.append(i == 0 ? "" : ",").append(level(i));
        prefs.edit().putString("levels", levels.toString()).apply();
    }

    private void apply(int band, int millibels) {
        equalizer.setBandLevel((short) band, (short) Math.max(minimum(), Math.min(maximum(), millibels)));
    }

    void release() {
        if (equalizer == null) return;
        equalizer.release();
        equalizer = null;
    }
}
