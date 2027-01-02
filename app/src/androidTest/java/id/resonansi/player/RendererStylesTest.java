package id.resonansi.player;

import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;

@RunWith(AndroidJUnit4.class)
public class RendererStylesTest {
    @Test
    public void everyStyleReactsToAudioWithAndWithoutCover() {
        Bitmap cover = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888);
        cover.eraseColor(Color.RED);
        VideoLayers withCover = new VideoLayers(cover, "Judul",
                VideoLayers.EMPTY.coverPlacement, VideoLayers.EMPTY.titlePlacement);
        for (int style = 0; style < VisualizerPreset.STYLES.length; style++) {
            for (VideoLayers layers : new VideoLayers[]{VideoLayers.EMPTY, withCover}) {
                Bitmap quiet = render(style, layers, 0f);
                Bitmap loud = render(style, layers, .8f);
                assertTrue("Style " + style + " ignores audio", !quiet.sameAs(loud));
            }
        }
    }

    @Test
    public void shapeAndColourSettingsChangeEveryStyle() {
        for (int style = 0; style < VisualizerPreset.STYLES.length; style++) {
            Bitmap usual = render(new VisualizerPreset("Uji", style, 0, 0, 100));
            VisualizerPreset[] changed = {
                    new VisualizerPreset("Uji", style, 0, 0, 100, 60, 100, 83, 0),
                    new VisualizerPreset("Uji", style, 0, 0, 100, 100, 180, 83, 0),
                    new VisualizerPreset("Uji", style, VisualizerPreset.RAINBOW, 0, 100),
                    new VisualizerPreset("Uji", style, VisualizerPreset.CUSTOM, 0, 100, 100, 100, 83, 200)};
            for (VisualizerPreset preset : changed) {
                assertTrue("Style " + style + " ignores a setting", !usual.sameAs(render(preset)));
            }
        }
    }

    @Test
    public void pictureFillsTheFrameAndIsDimmed() {
        Bitmap picture = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888);
        picture.eraseColor(Color.RED);
        VisualizerRenderer renderer = new VisualizerRenderer();
        renderer.setBackgroundImage(picture, 50);
        Bitmap frame = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888);
        renderer.draw(new Canvas(frame), 360, 640, new VisualizerPreset("Uji", 0, 0, 0, 100),
                new float[VisualizerRenderer.BAND_COUNT], VideoLayers.EMPTY);
        for (int pixel : new int[]{frame.getPixel(0, 0), frame.getPixel(359, 639)}) {
            assertTrue(Math.abs(Color.red(pixel) - 128) <= 3);
            assertTrue(Color.green(pixel) <= 3 && Color.blue(pixel) <= 3);
        }
    }

    private static Bitmap render(VisualizerPreset preset) {
        float[] values = new float[preset.style == VisualizerPreset.WAVEFORM
                ? VisualizerRenderer.WAVE_POINTS : VisualizerRenderer.BAND_COUNT];
        for (int i = 0; i < values.length; i++) values[i] = .3f + .5f * (i % 3) / 2;
        Bitmap bitmap = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888);
        new VisualizerRenderer().draw(new Canvas(bitmap), 360, 640, preset, values, VideoLayers.EMPTY);
        return bitmap;
    }

    private static Bitmap render(int style, VideoLayers layers, float level) {
        float[] values = new float[style == VisualizerPreset.WAVEFORM
                ? VisualizerRenderer.WAVE_POINTS : VisualizerRenderer.BAND_COUNT];
        Arrays.fill(values, level);
        Bitmap bitmap = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888);
        new VisualizerRenderer().draw(new Canvas(bitmap), 360, 640,
                new VisualizerPreset("Uji", style, 0, 0, 100), values, layers);
        return bitmap;
    }
}
