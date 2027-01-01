package id.resonansi.player;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;

/** Uses the same video-space dimensions in previews and in every exported frame. */
final class LayerRenderer {
    private final Paint coverPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF coverBounds = new RectF();
    private StaticLayout titleLayout;
    private VideoLayers previous;
    private int previousWidth;
    private int previousHeight;

    LayerRenderer() {
        titlePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    }

    void draw(Canvas canvas, int width, int height, VideoLayers layers) {
        if (layers != previous || width != previousWidth || height != previousHeight) {
            configure(width, height, layers);
            previous = layers;
            previousWidth = width;
            previousHeight = height;
        }
        if (layers.cover != null && coverPaint.getAlpha() > 0) {
            canvas.drawBitmap(layers.cover, null, coverBounds, coverPaint);
        }
        if (titleLayout != null) {
            float x = width * layers.titlePlacement.x / 100f - titleLayout.getWidth() / 2f;
            float y = height * layers.titlePlacement.y / 100f - titleLayout.getHeight() / 2f;
            int save = canvas.save();
            canvas.translate(x, y);
            titleLayout.draw(canvas);
            canvas.restoreToCount(save);
        }
    }

    private void configure(int width, int height, VideoLayers layers) {
        int shortestSide = Math.min(width, height);
        if (layers.cover != null) {
            VideoLayers.Placement placement = layers.coverPlacement;
            float bound = shortestSide * placement.size / 100f;
            float scale = bound / Math.max(layers.cover.getWidth(), layers.cover.getHeight());
            float halfWidth = layers.cover.getWidth() * scale / 2;
            float halfHeight = layers.cover.getHeight() * scale / 2;
            float x = width * placement.x / 100f;
            float y = height * placement.y / 100f;
            coverBounds.set(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight);
            coverPaint.setAlpha(placement.alpha());
        }

        VideoLayers.Placement placement = layers.titlePlacement;
        titleLayout = null;
        if (layers.title.isEmpty() || placement.alpha() == 0) return;
        float fontSize = shortestSide * placement.size / 100f;
        titlePaint.setTextSize(fontSize);
        titlePaint.setColor(Color.WHITE);
        titlePaint.setAlpha(placement.alpha());
        titlePaint.setShadowLayer(fontSize * .08f, 0, fontSize * .035f,
                Color.argb(placement.alpha() * 2 / 3, 0, 0, 0));
        titleLayout = StaticLayout.Builder.obtain(layers.title, 0, layers.title.length(), titlePaint,
                        Math.max(1, Math.round(width * .88f)))
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .setMaxLines(2)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build();
    }
}
