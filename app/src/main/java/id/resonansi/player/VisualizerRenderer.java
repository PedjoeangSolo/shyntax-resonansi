package id.resonansi.player;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

/** Paints the same preset into the live view and video frames. */
final class VisualizerRenderer {
    static final int BAND_COUNT = 40;
    static final int WAVE_POINTS = 128;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path trace = new Path();
    private final float[] hsv = new float[3];
    private final Rect imageSource = new Rect();
    private final RectF imageBounds = new RectF();
    private Bitmap image;
    private int imageDim;
    private final Path coverClip = new Path();
    private final RectF coverBounds = new RectF();
    private final Rect coverSource = new Rect();
    private final Paint coverPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final LayerRenderer layerRenderer = new LayerRenderer();
    private Shader background;
    private int lastWidth;
    private int lastHeight;
    private int lastBackground = -1;

    /** A picture that replaces the preset's gradient, or null. */
    void setBackgroundImage(Bitmap image, int dimPercent) {
        this.image = image;
        imageDim = dimPercent;
    }

    void draw(Canvas canvas, int width, int height, VisualizerPreset preset, float[] values, VideoLayers layers) {
        if (width == 0 || height == 0) return;
        if (width != lastWidth || height != lastHeight || preset.background != lastBackground) {
            background = new LinearGradient(0, 0, width, height,
                    VisualizerPreset.BACKGROUND_START[preset.background],
                    VisualizerPreset.BACKGROUND_END[preset.background], Shader.TileMode.CLAMP);
            lastWidth = width;
            lastHeight = height;
            lastBackground = preset.background;
        }

        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(255);
        paint.setShader(background);
        canvas.drawRect(0, 0, width, height, paint);
        paint.setShader(null);

        if (image != null) drawImage(canvas, width, height);

        paint.setStrokeWidth(1);
        // The guide grid belongs to the plain gradient only.
        paint.setColor(image == null ? 0x1c9fb8c7 : Color.TRANSPARENT);
        for (int column = 1; column < 9; column++) {
            float x = width * column / 9;
            canvas.drawLine(x, height * .13f, x, height * .87f, paint);
        }
        for (int row = 1; row < 5; row++) {
            float y = height * row / 5;
            canvas.drawLine(width * .06f, y, width * .94f, y, paint);
        }

        int unscaled = canvas.save();
        boolean onCover = preset.style == VisualizerPreset.PULSAR && layers.cover != null;
        canvas.scale(preset.size / 100f, preset.size / 100f,
                onCover ? width * layers.coverPlacement.x / 100f : width / 2f,
                onCover ? height * layers.coverPlacement.y / 100f : height / 2f);
        switch (preset.style) {
            case VisualizerPreset.WAVEFORM:
                drawWaveform(canvas, width, height, values, preset);
                break;
            case VisualizerPreset.ORBIT:
                drawOrbit(canvas, width, height, values, preset);
                break;
            case VisualizerPreset.PULSAR:
                drawPulsar(canvas, width, height, values, preset, layers);
                // The cover is already drawn inside the ring; only the title remains.
                layers = new VideoLayers(null, layers.title, layers.coverPlacement, layers.titlePlacement);
                break;
            case VisualizerPreset.MIRROR:
                drawMirror(canvas, width, height, values, preset);
                break;
            case VisualizerPreset.PARTICLES:
                drawParticles(canvas, width, height, values, preset);
                break;
            default:
                drawSpectrum(canvas, width, height, values, preset);
        }
        canvas.restoreToCount(unscaled);
        layerRenderer.draw(canvas, width, height, layers);
    }

    private void drawSpectrum(Canvas canvas, float width, float height, float[] values, VisualizerPreset preset) {
        float step = width * .86f / BAND_COUNT;
        float base = height * .68f;
        float bar = Math.min(step * .98f, step * .66f * thickness(preset));
        for (int i = 0; i < BAND_COUNT; i++) {
            float x = width * .07f + i * step;
            float level = Math.min(1, values[i] * preset.response / 100f);
            float amplitude = height * (.015f + level * .48f);
            paint.setColor(color(preset, i / (float) BAND_COUNT));
            paint.setAlpha(170 + Math.round(level * 85));
            canvas.drawRoundRect(x, base - amplitude, x + bar, base, 2, 2, paint);
            paint.setAlpha(58);
            canvas.drawRoundRect(x, base + 4, x + bar, base + 4 + amplitude * .25f, 2, 2, paint);
        }
    }

    private void drawWaveform(Canvas canvas, float width, float height, float[] values, VisualizerPreset preset) {
        trace.reset();
        for (int i = 0; i < values.length; i++) {
            float x = width * (.07f + .86f * i / (values.length - 1));
            float y = height * (.5f - Math.max(-1f, Math.min(1f, values[i] * preset.response / 100f)) * .40f);
            if (i == 0) trace.moveTo(x, y);
            else trace.lineTo(x, y);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, height * .008f) * thickness(preset));
        paint.setColor(color(preset, 0));
        if (preset.palette == VisualizerPreset.RAINBOW) {
            paint.setStrokeCap(Paint.Cap.ROUND);
            float previousX = 0;
            float previousY = 0;
            for (int i = 0; i < values.length; i++) {
                float x = width * (.07f + .86f * i / (values.length - 1));
                float y = height * (.5f - Math.max(-1f, Math.min(1f, values[i] * preset.response / 100f)) * .40f);
                paint.setColor(color(preset, i / (float) values.length));
                if (i > 0) canvas.drawLine(previousX, previousY, x, y, paint);
                previousX = x;
                previousY = y;
            }
            paint.setStrokeCap(Paint.Cap.BUTT);
        } else {
            canvas.drawPath(trace, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawOrbit(Canvas canvas, float width, float height, float[] values, VisualizerPreset preset) {
        float centerX = width / 2;
        float centerY = height / 2;
        float dimension = Math.min(width, height);
        float radius = dimension * .25f;
        paint.setStrokeWidth(dimension * .009f * thickness(preset));
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < BAND_COUNT * 2; i++) {
            int index = i < BAND_COUNT ? i : BAND_COUNT * 2 - i - 1;
            double angle = Math.PI * i / BAND_COUNT - Math.PI / 2;
            float x = (float) Math.cos(angle);
            float y = (float) Math.sin(angle);
            float level = Math.min(1, values[index] * preset.response / 100f);
            float end = radius + dimension * (.026f + level * .17f);
            paint.setColor(color(preset, index / (float) BAND_COUNT));
            paint.setAlpha(160 + Math.round(level * 95));
            canvas.drawLine(centerX + x * radius, centerY + y * radius,
                    centerX + x * end, centerY + y * end, paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setColor(Color.argb(35, 228, 242, 255));
        canvas.drawCircle(centerX, centerY, radius * .65f, paint);
    }

    /** Fills the frame with the picture, cropping whichever sides overflow. */
    private void drawImage(Canvas canvas, int width, int height) {
        float scale = Math.max(width / (float) image.getWidth(), height / (float) image.getHeight());
        int cropWidth = Math.max(1, Math.min(image.getWidth(), Math.round(width / scale)));
        int cropHeight = Math.max(1, Math.min(image.getHeight(), Math.round(height / scale)));
        int left = (image.getWidth() - cropWidth) / 2;
        int top = (image.getHeight() - cropHeight) / 2;
        imageSource.set(left, top, left + cropWidth, top + cropHeight);
        imageBounds.set(0, 0, width, height);
        coverPaint.setAlpha(255);
        canvas.drawBitmap(image, imageSource, imageBounds, coverPaint);
        paint.setColor(Color.argb(imageDim * 255 / 100, 0, 0, 0));
        canvas.drawRect(0, 0, width, height, paint);
    }

    /** Radial bars around a circular cover that swells with the bass. */
    private void drawPulsar(Canvas canvas, float width, float height, float[] values,
            VisualizerPreset preset, VideoLayers layers) {
        float dimension = Math.min(width, height);
        boolean hasCover = layers.cover != null;
        float centerX = hasCover ? width * layers.coverPlacement.x / 100f : width / 2;
        float centerY = hasCover ? height * layers.coverPlacement.y / 100f : height / 2;
        float size = hasCover ? dimension * layers.coverPlacement.size / 200f : dimension * .2f;
        float bass = bass(values, preset);
        float radius = size * (1 + bass * .12f);
        int tint = color(preset, 0);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(tint);
        paint.setAlpha(25 + Math.round(bass * 55));
        canvas.drawCircle(centerX, centerY, radius * (1.18f + bass * .12f), paint);

        paint.setStrokeWidth(Math.max(1f, dimension * .007f * thickness(preset)));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(tint);
        for (int i = 0; i < BAND_COUNT * 2; i++) {
            int index = i < BAND_COUNT ? i : BAND_COUNT * 2 - i - 1;
            double angle = Math.PI * (i + .5) / BAND_COUNT + Math.PI / 2;
            float x = (float) Math.cos(angle);
            float y = (float) Math.sin(angle);
            float level = level(values[index], preset);
            float start = radius + dimension * .018f;
            float end = start + dimension * (.006f + level * .2f);
            paint.setColor(color(preset, index / (float) BAND_COUNT));
            paint.setAlpha(140 + Math.round(level * 115));
            canvas.drawLine(centerX + x * start, centerY + y * start,
                    centerX + x * end, centerY + y * end, paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setAlpha(255);

        if (hasCover && layers.coverPlacement.alpha() > 0) {
            int side = Math.min(layers.cover.getWidth(), layers.cover.getHeight());
            int left = (layers.cover.getWidth() - side) / 2;
            int top = (layers.cover.getHeight() - side) / 2;
            coverSource.set(left, top, left + side, top + side);
            coverBounds.set(centerX - radius, centerY - radius, centerX + radius, centerY + radius);
            coverClip.reset();
            coverClip.addCircle(centerX, centerY, radius, Path.Direction.CW);
            coverPaint.setAlpha(layers.coverPlacement.alpha());
            int save = canvas.save();
            canvas.clipPath(coverClip);
            canvas.drawBitmap(layers.cover, coverSource, coverBounds, coverPaint);
            canvas.restoreToCount(save);
        } else if (!hasCover) {
            paint.setAlpha(45 + Math.round(bass * 80));
            canvas.drawCircle(centerX, centerY, radius * .92f, paint);
            paint.setAlpha(255);
        }
    }

    /** Bars that grow from the middle line, with bass in the centre. */
    private void drawMirror(Canvas canvas, float width, float height, float[] values, VisualizerPreset preset) {
        float step = width * .9f / (BAND_COUNT * 2);
        float middle = height / 2;
        float gap = step * Math.max(.01f, (1 - .7f * thickness(preset)) / 2);
        for (int i = 0; i < BAND_COUNT; i++) {
            float level = level(values[i], preset);
            paint.setColor(color(preset, i / (float) BAND_COUNT));
            float half = height * (.006f + level * .32f);
            paint.setAlpha(150 + Math.round(level * 105));
            float right = width / 2 + i * step;
            float left = width / 2 - (i + 1) * step;
            canvas.drawRoundRect(right + gap, middle - half, right + step - gap, middle + half,
                    step * .35f, step * .35f, paint);
            canvas.drawRoundRect(left + gap, middle - half, left + step - gap, middle + half,
                    step * .35f, step * .35f, paint);
        }
    }

    /** Dots pushed outward by their band. Positions depend only on the levels, so export matches preview. */
    private void drawParticles(Canvas canvas, float width, float height, float[] values, VisualizerPreset preset) {
        float dimension = Math.min(width, height);
        float bass = bass(values, preset);
        for (int i = 0; i < BAND_COUNT * 6; i++) {
            paint.setColor(color(preset, (i % BAND_COUNT) / (float) BAND_COUNT));
            float level = level(values[i % BAND_COUNT], preset);
            double angle = i * 2.399963; // golden angle spreads the dots evenly
            float spread = .08f + .34f * ((i * 37) % 101) / 101f;
            float distance = dimension * (spread + level * .12f + bass * .04f);
            paint.setAlpha(60 + Math.round(level * 195));
            canvas.drawCircle(width / 2 + (float) Math.cos(angle) * distance,
                    height / 2 + (float) Math.sin(angle) * distance,
                    dimension * (.004f + level * .012f) * thickness(preset), paint);
        }
    }

    /** The colour at a position from 0 to 1 along the drawing; only the rainbow varies with it. */
    private int color(VisualizerPreset preset, float position) {
        if (preset.palette < VisualizerPreset.TINTS.length) return VisualizerPreset.TINTS[preset.palette];
        hsv[0] = preset.palette == VisualizerPreset.RAINBOW ? position * 300 : preset.hue;
        hsv[1] = .65f;
        hsv[2] = 1;
        return Color.HSVToColor(hsv);
    }

    private static float thickness(VisualizerPreset preset) {
        return preset.thickness / 100f;
    }

    private static float level(float value, VisualizerPreset preset) {
        return Math.max(0, Math.min(1, value * preset.response / 100f));
    }

    private static float bass(float[] values, VisualizerPreset preset) {
        float sum = 0;
        for (int i = 0; i < 6; i++) sum += level(values[i], preset);
        return sum / 6;
    }
}
