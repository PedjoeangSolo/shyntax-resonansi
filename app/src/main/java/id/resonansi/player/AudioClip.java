package id.resonansi.player;

import androidx.media3.common.MediaItem;

final class AudioClip {
    static final AudioClip FULL = new AudioClip(0, 0);

    private final long startMs;
    private final long endMs;

    private AudioClip(long startMs, long endMs) {
        this.startMs = startMs;
        this.endMs = endMs;
    }

    static AudioClip within(long startMs, long endMs, long durationMs) {
        if (startMs < 0 || endMs <= startMs || endMs > durationMs) {
            throw new IllegalArgumentException("Clip must be a non-empty range within the audio duration");
        }
        if (startMs == 0 && endMs == durationMs) return FULL;
        return new AudioClip(startMs, endMs);
    }

    MediaItem applyTo(MediaItem source) {
        if (this == FULL) return source;
        return source.buildUpon().setClippingConfiguration(new MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(startMs)
                .setEndPositionMs(endMs)
                .build()).build();
    }
}
