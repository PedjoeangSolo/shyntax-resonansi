package id.resonansi.player;

import android.graphics.Bitmap;

final class VideoLayers {
    static final VideoLayers EMPTY = new VideoLayers(null, "",
            new Placement(50, 35, 36, 0), new Placement(50, 81, 7, 0));

    final Bitmap cover;
    final String title;
    final Placement coverPlacement;
    final Placement titlePlacement;

    VideoLayers(Bitmap cover, String title, Placement coverPlacement, Placement titlePlacement) {
        this.cover = cover;
        this.title = title;
        this.coverPlacement = coverPlacement;
        this.titlePlacement = titlePlacement;
    }

    static final class Placement {
        final int x;
        final int y;
        final int size;
        final int transparency;

        Placement(int x, int y, int size, int transparency) {
            this.x = percent(x);
            this.y = percent(y);
            this.size = Math.max(1, percent(size));
            this.transparency = percent(transparency);
        }

        int alpha() {
            return Math.round(255 * (100 - transparency) / 100f);
        }

        private static int percent(int value) {
            return Math.max(0, Math.min(100, value));
        }
    }
}
