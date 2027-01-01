package id.resonansi.player;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;

import java.io.IOException;
import java.io.InputStream;

final class CoverImage {
    private static final int MAX_SIDE = 1280;

    static Bitmap load(ContentResolver resolver, Uri uri) throws IOException {
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri),
                    (decoder, image, source) -> {
                        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                        int width = image.getSize().getWidth();
                        int height = image.getSize().getHeight();
                        double scale = (double) MAX_SIDE / Math.max(width, height);
                        if (scale < 1) {
                            decoder.setTargetSize(Math.max(1, (int) (width * scale)),
                                    Math.max(1, (int) (height * scale)));
                        }
                    });
        }

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream input = resolver.openInputStream(uri)) {
            BitmapFactory.decodeStream(input, null, options);
        }
        int longestSide = Math.max(options.outWidth, options.outHeight);
        if (longestSide <= 0) throw new IOException("Invalid cover image");
        options.inSampleSize = 1;
        while (longestSide / options.inSampleSize > MAX_SIDE) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        try (InputStream input = resolver.openInputStream(uri)) {
            Bitmap cover = BitmapFactory.decodeStream(input, null, options);
            if (cover == null) throw new IOException("Invalid cover image");
            return cover;
        }
    }
}
