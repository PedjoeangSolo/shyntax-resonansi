package id.resonansi.player;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;

/** Paints the same preset into the live view and video frames. */
final class VisualizerRenderer {
    static final int BAND_COUNT = 40;
    static final int WAVE_POINTS = 128;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path trace = new Path();
    private final LayerRenderer layerRenderer = new LayerRenderer();
    private final VizRenderer vizRenderer = new VizRenderer();
    private Shader background;
    private int lastWidth;
    private int lastHeight;
    private int lastBackground = -1;

    void draw(Canvas canvas, int width, int height, VisualizerPreset preset, float[] values, VideoLayers layers) {
        draw(null, canvas, width, height, preset, values, layers, 0L, 0L);
    }

    void draw(Context context, Canvas canvas, int width, int height, VisualizerPreset preset, float[] values, VideoLayers layers) {
        draw(context, canvas, width, height, preset, values, layers, 0L, 0L);
    }

    void draw(Context context, Canvas canvas, int width, int height, VisualizerPreset preset, float[] values,
            VideoLayers layers, long positionMs, long durationMs) {
        if (width == 0 || height == 0) return;
        if (preset.hasVizTemplate()
                && vizRenderer.draw(context, canvas, width, height, preset, values, layers, positionMs, durationMs)) {
            layerRenderer.draw(canvas, width, height, layers);
            return;
        }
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

        paint.setStrokeWidth(1);
        paint.setColor(0x1c9fb8c7);
        for (int column = 1; column < 9; column++) {
            float x = width * column / 9;
            canvas.drawLine(x, height * .13f, x, height * .87f, paint);
        }
        for (int row = 1; row < 5; row++) {
            float y = height * row / 5;
            canvas.drawLine(width * .06f, y, width * .94f, y, paint);
        }

        switch (preset.style) {
            case VisualizerPreset.WAVEFORM:
                drawWaveform(canvas, width, height, values, preset);
                break;
            case VisualizerPreset.ORBIT:
                drawOrbit(canvas, width, height, values, preset);
                break;
            case VisualizerPreset.MIRROR:
                drawMirror(canvas, width, height, values, preset);
                break;
            case VisualizerPreset.PULSE:
                drawPulse(canvas, width, height, values, preset);
                break;
            case VisualizerPreset.RIBBON:
                drawRibbon(canvas, width, height, values, preset);
                break;
            default:
                drawSpectrum(canvas, width, height, values, preset);
        }
        layerRenderer.draw(canvas, width, height, layers);
    }

    private void drawSpectrum(Canvas canvas, float width, float height, float[] values, VisualizerPreset preset) {
        float step = width * .86f / BAND_COUNT;
        float base = height * .68f;
        for (int i = 0; i < BAND_COUNT; i++) {
            float x = width * .07f + i * step;
            float level = Math.min(1, values[i] * preset.response / 100f);
            float amplitude = height * (.015f + level * .48f);
            paint.setColor(VisualizerPreset.TINTS[preset.palette]);
            paint.setAlpha(170 + Math.round(level * 85));
            canvas.drawRoundRect(x, base - amplitude, x + step * .66f, base, 2, 2, paint);
            paint.setAlpha(58);
            canvas.drawRoundRect(x, base + 4, x + step * .66f, base + 4 + amplitude * .25f, 2, 2, paint);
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
        paint.setStrokeWidth(Math.max(2f, height * .008f));
        paint.setColor(VisualizerPreset.TINTS[preset.palette]);
        canvas.drawPath(trace, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawOrbit(Canvas canvas, float width, float height, float[] values, VisualizerPreset preset) {
        float centerX = width / 2;
        float centerY = height / 2;
        float dimension = Math.min(width, height);
        float radius = dimension * .25f;
        paint.setStrokeWidth(dimension * .009f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < BAND_COUNT * 2; i++) {
            int index = i < BAND_COUNT ? i : BAND_COUNT * 2 - i - 1;
            double angle = Math.PI * i / BAND_COUNT - Math.PI / 2;
            float x = (float) Math.cos(angle);
            float y = (float) Math.sin(angle);
            float level = Math.min(1, values[index] * preset.response / 100f);
            float end = radius + dimension * (.026f + level * .17f);
            paint.setColor(VisualizerPreset.TINTS[preset.palette]);
            paint.setAlpha(160 + Math.round(level * 95));
            canvas.drawLine(centerX + x * radius, centerY + y * radius,
                    centerX + x * end, centerY + y * end, paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setColor(Color.argb(35, 228, 242, 255));
        canvas.drawCircle(centerX, centerY, radius * .65f, paint);
    }

    private void drawMirror(Canvas canvas, float width, float height, float[] values, VisualizerPreset preset) {
        float step = width * .86f / BAND_COUNT;
        float centerY = height * .5f;
        float barWidth = step * .64f;
        float gap = Math.max(2f, height * .006f);
        int tint = VisualizerPreset.TINTS[preset.palette];
        paint.setColor(tint);
        paint.setAlpha(45);
        canvas.drawRect(width * .07f, centerY - 1, width * .93f, centerY + 1, paint);
        for (int i = 0; i < BAND_COUNT; i++) {
            float x = width * .07f + i * step;
            float level = Math.min(1, values[i] * preset.response / 100f);
            float half = height * (.012f + level * .34f);
            paint.setAlpha(175 + Math.round(level * 80));
            canvas.drawRoundRect(x, centerY - gap - half, x + barWidth, centerY - gap, 3, 3, paint);
            paint.setAlpha(110 + Math.round(level * 70));
            canvas.drawRoundRect(x, centerY + gap, x + barWidth, centerY + gap + half, 3, 3, paint);
        }
    }

    private void drawPulse(Canvas canvas, float width, float height, float[] values, VisualizerPreset preset) {
        float centerX = width * .5f;
        float centerY = height * .5f;
        float dimension = Math.min(width, height);
        float bass = 0;
        for (int i = 0; i < 8; i++) bass += values[i];
        bass = Math.min(1, (bass / 8f) * preset.response / 100f);
        int tint = VisualizerPreset.TINTS[preset.palette];

        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(tint);
        for (int ring = 0; ring < 3; ring++) {
            float r = dimension * (.14f + ring * .09f + bass * (.05f + ring * .025f));
            paint.setStrokeWidth(Math.max(2f, dimension * (.009f - ring * .002f)));
            paint.setAlpha(Math.max(30, 130 - ring * 35 + Math.round(bass * 60)));
            canvas.drawCircle(centerX, centerY, r, paint);
        }

        trace.reset();
        int points = BAND_COUNT * 2;
        float baseRadius = dimension * (.19f + bass * .04f);
        for (int i = 0; i < points; i++) {
            int index = i < BAND_COUNT ? i : points - i - 1;
            double angle = 2 * Math.PI * i / points - Math.PI / 2;
            float level = Math.min(1, values[index] * preset.response / 100f);
            float r = baseRadius + dimension * (.018f + level * .18f);
            float px = centerX + (float) Math.cos(angle) * r;
            float py = centerY + (float) Math.sin(angle) * r;
            if (i == 0) trace.moveTo(px, py);
            else trace.lineTo(px, py);
        }
        trace.close();

        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(42 + Math.round(bass * 35));
        canvas.drawPath(trace, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, dimension * .008f));
        paint.setAlpha(210 + Math.round(bass * 45));
        canvas.drawPath(trace, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(40 + Math.round(bass * 50), 228, 242, 255));
        canvas.drawCircle(centerX, centerY, dimension * (.09f + bass * .03f), paint);
    }

    private void drawRibbon(Canvas canvas, float width, float height, float[] values, VisualizerPreset preset) {
        float left = width * .07f;
        float span = width * .86f;
        float base = height * .72f;
        int tint = VisualizerPreset.TINTS[preset.palette];

        trace.reset();
        trace.moveTo(left, base);
        float prevX = left;
        float prevY = base - height * (.018f + Math.min(1, values[0] * preset.response / 100f) * .46f);
        trace.lineTo(prevX, prevY);
        for (int i = 1; i < BAND_COUNT; i++) {
            float x = left + span * i / (BAND_COUNT - 1);
            float level = Math.min(1, values[i] * preset.response / 100f);
            float y = base - height * (.018f + level * .46f);
            float midX = (prevX + x) * .5f;
            float midY = (prevY + y) * .5f;
            trace.quadTo(prevX, prevY, midX, midY);
            prevX = x;
            prevY = y;
        }
        trace.lineTo(prevX, prevY);
        trace.lineTo(left + span, base);
        trace.close();

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(tint);
        paint.setAlpha(68);
        canvas.drawPath(trace, paint);

        trace.reset();
        prevX = left;
        prevY = base - height * (.018f + Math.min(1, values[0] * preset.response / 100f) * .46f);
        trace.moveTo(prevX, prevY);
        for (int i = 1; i < BAND_COUNT; i++) {
            float x = left + span * i / (BAND_COUNT - 1);
            float level = Math.min(1, values[i] * preset.response / 100f);
            float y = base - height * (.018f + level * .46f);
            float midX = (prevX + x) * .5f;
            float midY = (prevY + y) * .5f;
            trace.quadTo(prevX, prevY, midX, midY);
            prevX = x;
            prevY = y;
        }
        trace.lineTo(prevX, prevY);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2.5f, height * .009f));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setAlpha(240);
        canvas.drawPath(trace, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setAlpha(55);
        canvas.drawRect(left, base + 2, left + span, base + 4, paint);
    }

    void setTrackMetadata(AudioMetadata metadata) {
        if (metadata == null) vizRenderer.setTrackMetadata("", "", null);
        else vizRenderer.setTrackMetadata(metadata.title, metadata.artist, metadata.cover);
    }

    void release() {
        vizRenderer.release();
    }
}
