package id.resonansi.player;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * The user's own picture behind the visualizer, shared by previews and exports. A private copy is
 * kept so that it survives the original being moved. Bitmaps are left to the garbage collector
 * because a view or an export may still be drawing an older one.
 */
final class BackgroundImage {
    static final int DEFAULT_DIM = 35;
    private static volatile Bitmap current;
    private static volatile int dim = DEFAULT_DIM;

    static Bitmap current() {
        return current;
    }

    /** How much the picture is darkened, in percent. */
    static int dim() {
        return dim;
    }

    static void restore(Context context) {
        dim = context.getSharedPreferences("resonansi_background", Context.MODE_PRIVATE)
                .getInt("dim", DEFAULT_DIM);
        File file = file(context);
        current = file.exists() ? BitmapFactory.decodeFile(file.getPath()) : null;
    }

    static void setDim(Context context, int percent) {
        dim = Math.max(0, Math.min(90, percent));
        context.getSharedPreferences("resonansi_background", Context.MODE_PRIVATE)
                .edit().putInt("dim", dim).apply();
    }

    /** Decodes and stores the picture. Call off the main thread. */
    static void choose(Context context, Uri source) throws IOException {
        Bitmap image = CoverImage.load(context.getContentResolver(), source);
        AtomicFile target = new AtomicFile(file(context));
        FileOutputStream output = target.startWrite();
        try {
            if (!image.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                throw new IOException("Unable to store the background");
            }
            target.finishWrite(output);
        } catch (IOException | RuntimeException error) {
            target.failWrite(output);
            throw error;
        }
        current = image;
    }

    static void remove(Context context) {
        new AtomicFile(file(context)).delete();
        current = null;
    }

    private static File file(Context context) {
        return new File(context.getFilesDir(), "background.png");
    }
}
