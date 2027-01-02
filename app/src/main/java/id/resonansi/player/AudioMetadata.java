package id.resonansi.player;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

/** Extracts embedded title, artist, and album artwork from a local audio URI. */
final class AudioMetadata {
    private static final int MAX_COVER_DIM = 720;

    final String title;
    final String artist;
    final Bitmap cover;

    AudioMetadata(String title, String artist, Bitmap cover) {
        this.title = title == null ? "" : title.trim();
        this.artist = artist == null ? "" : artist.trim();
        this.cover = cover;
    }

    static AudioMetadata read(Context context, Uri uri, String fallbackTitle) {
        if (context == null || uri == null) {
            return new AudioMetadata(cleanFallbackTitle(fallbackTitle), "", null);
        }
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(context, uri);
            String title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            String artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            if (title == null || title.trim().isEmpty()) title = cleanFallbackTitle(fallbackTitle);
            byte[] picture = retriever.getEmbeddedPicture();
            Bitmap cover = decodePicture(picture);
            return new AudioMetadata(title, artist == null ? "" : artist, cover);
        } catch (RuntimeException error) {
            return new AudioMetadata(cleanFallbackTitle(fallbackTitle), "", null);
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
                // Ignore release errors on older devices.
            }
        }
    }

    static String cleanFallbackTitle(String name) {
        if (name == null) return "";
        String trimmed = name.trim();
        int dot = trimmed.lastIndexOf('.');
        if (dot > 0 && trimmed.length() - dot <= 5) {
            trimmed = trimmed.substring(0, dot);
        }
        return trimmed.trim();
    }

    private static Bitmap decodePicture(byte[] data) {
        if (data == null || data.length == 0) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sample = 1;
        int max = Math.max(bounds.outWidth, bounds.outHeight);
        while (max / sample > MAX_COVER_DIM) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeByteArray(data, 0, data.length, opts);
    }
}
