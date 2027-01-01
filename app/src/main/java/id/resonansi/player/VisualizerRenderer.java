package id.resonansi.player;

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
    private Shader background;
    private int lastWidth;
    private int lastHeight;
    private int lastBackground = -1;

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
}
