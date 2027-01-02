package id.resonansi.player;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.view.View;

import java.util.Arrays;

@SuppressLint("ViewConstructor")
final class VisualizerView extends View {
    private final PcmWindow pcm;
    private final Spectrum spectrum = new Spectrum();
    private final VisualizerRenderer renderer = new VisualizerRenderer();
    private final float[] samples = new float[PcmWindow.SIZE];
    private final float[] levels = new float[VisualizerRenderer.BAND_COUNT];
    private final float[] smoothed = new float[VisualizerRenderer.BAND_COUNT];
    private final float[] waveform = new float[VisualizerRenderer.WAVE_POINTS];
    private VisualizerPreset preset;
    private VideoAspect aspect;
    private VideoLayers layers = VideoLayers.EMPTY;
    private boolean playing;

    VisualizerView(Context context, PcmWindow pcm) {
        super(context);
        this.pcm = pcm;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void configure(VisualizerPreset preset) {
        this.preset = preset;
        invalidate();
    }

    void setLayers(VideoLayers layers) {
        this.layers = layers;
        invalidate();
    }

    void setAspect(VideoAspect aspect) {
        this.aspect = aspect;
        invalidate();
    }

    void setPlaying(boolean playing) {
        this.playing = playing;
        if (!playing) {
            Arrays.fill(smoothed, 0);
            Arrays.fill(waveform, 0);
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (preset == null) return;
        renderer.setBackgroundImage(BackgroundImage.current(), BackgroundImage.dim());
        boolean wave = preset.style == VisualizerPreset.WAVEFORM;
        if (playing) {
            int rate = pcm.copyTo(samples);
            if (wave) {
                for (int i = 0; i < waveform.length; i++) waveform[i] = samples[i * samples.length / waveform.length];
            } else {
                spectrum.measure(samples, rate, levels);
                for (int i = 0; i < levels.length; i++) {
                    smoothed[i] = Math.max(levels[i], smoothed[i] * preset.smoothness / 100f);
                }
            }
        }
        float[] values = wave ? waveform : smoothed;
        if (aspect == null) {
            renderer.draw(canvas, getWidth(), getHeight(), preset, values, layers);
        } else {
            float scale = aspect.scaleToFit(getWidth(), getHeight());
            int save = canvas.save();
            canvas.translate((getWidth() - aspect.width * scale) / 2,
                    (getHeight() - aspect.height * scale) / 2);
            canvas.scale(scale, scale);
            canvas.clipRect(0, 0, aspect.width, aspect.height);
            renderer.draw(canvas, aspect.width, aspect.height, preset, values, layers);
            canvas.restoreToCount(save);
        }
        if (playing) postInvalidateDelayed(32);
    }
}
