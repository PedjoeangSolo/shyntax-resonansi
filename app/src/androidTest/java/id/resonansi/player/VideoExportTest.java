package id.resonansi.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

import androidx.media3.common.util.UnstableApi;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
@UnstableApi
public class VideoExportTest {
    private static final long CLIP_START_MS = 700;
    private static final long CLIP_END_MS = 1450;
    private static final long SOURCE_MS = 2400;

    @Test
    public void exportsPortraitFromWav() throws Exception {
        verifyExport(VideoAspect.PORTRAIT, "wav", ExportQuality.HD);
    }

    @Test
    public void exportsSquareFromMp3() throws Exception {
        verifyExport(VideoAspect.SQUARE, "mp3", ExportQuality.FULL_HD);
    }

    @Test
    public void exportsLandscapeFromM4a() throws Exception {
        verifyExport(VideoAspect.LANDSCAPE, "m4a", ExportQuality.FULL_HD);
    }

    private static void verifyExport(VideoAspect aspect, String extension, ExportQuality quality) throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        File directory = new File(context.getCacheDir(), "export-test");
        assertTrue(directory.isDirectory() || directory.mkdir());
        File source = new File(directory, "test-signal." + extension);
        if ("wav".equals(extension)) {
            writeTone(source);
        } else {
            try (InputStream input = instrumentation.getContext().getAssets().open(source.getName());
                 FileOutputStream output = new FileOutputStream(source)) {
                byte[] bytes = new byte[8192];
                int count;
                while ((count = input.read(bytes)) != -1) output.write(bytes, 0, count);
            }
        }
        File output = new File(directory, aspect.name() + ".mp4");
        Bitmap cover = Bitmap.createBitmap(48, 36, Bitmap.Config.ARGB_8888);
        cover.eraseColor(Color.MAGENTA);
        VideoLayers layers = new VideoLayers(cover, "RESONANSI",
                new VideoLayers.Placement(30, 53, 30, 40), new VideoLayers.Placement(62, 22, 9, 20));
        try {
            VisualizerPreset preset = new VisualizerPreset("Uji", VisualizerPreset.SPECTRUM, 2, 1, 150);
            new ExportDraft.Store(context).save(new ExportDraft(
                    new QueueStore.Track(Uri.fromFile(source), source.getName(), true), preset,
                    aspect, quality, CLIP_START_MS, CLIP_END_MS, layers));
            ExportDraft reopened = new ExportDraft.Store(context).load();
            assertNotNull(reopened);
            assertEquals(Uri.fromFile(source), reopened.track.uri);
            assertEquals(aspect, reopened.aspect);
            assertEquals(quality, reopened.quality);
            assertEquals(CLIP_START_MS, reopened.from);
            assertEquals(CLIP_END_MS, reopened.to);
            assertEquals(preset.name, reopened.preset.name);
            assertEquals(layers.title, reopened.layers.title);
            assertEquals(Color.MAGENTA, reopened.layers.cover.getPixel(0, 0));
            export(instrumentation, context, output, reopened);
            verifyTracks(output, aspect, quality);
            reopened.layers.cover.recycle();
        } finally {
            cover.recycle();
        }
    }

    private static void export(Instrumentation instrumentation, Context context, File output, ExportDraft draft) throws InterruptedException {
        CountDownLatch saved = new CountDownLatch(1);
        AtomicReference<String> error = new AtomicReference<>();
        AtomicReference<VideoExport> controller = new AtomicReference<>();
        AtomicBoolean saveStarted = new AtomicBoolean();
        instrumentation.runOnMainSync(() -> {
            VideoExport exporter = new VideoExport(context, new VideoExport.Listener() {
                @Override
                public void changed() {
                    VideoExport current = controller.get();
                    if (current.state() == VideoExport.State.READY && saveStarted.compareAndSet(false, true)) {
                        current.save(Uri.fromFile(output));
                    }
                }

                @Override
                public void notifyUser(String message) {
                    if (!message.equals("Video MP4 tersimpan.")) error.set(message);
                    saved.countDown();
                }
            });
            controller.set(exporter);
            exporter.start(draft.track.uri, draft.track.title, draft.preset,
                    draft.aspect, AudioClip.within(draft.from, draft.to, SOURCE_MS), draft.layers, draft.quality);
        });
        try {
            assertTrue(draft.aspect.label + ": export did not complete", saved.await(2, TimeUnit.MINUTES));
            assertNull(draft.aspect.label + ": export failed", error.get());
        } finally {
            instrumentation.runOnMainSync(() -> controller.get().dispose());
        }
    }

    private static void verifyTracks(File output, VideoAspect aspect, ExportQuality quality) throws Exception {
        MediaExtractor media = new MediaExtractor();
        MediaMetadataRetriever metadata = new MediaMetadataRetriever();
        try {
            media.setDataSource(output.getAbsolutePath());
            metadata.setDataSource(output.getAbsolutePath());
            MediaFormat video = null;
            MediaFormat audio = null;
            for (int i = 0; i < media.getTrackCount(); i++) {
                MediaFormat track = media.getTrackFormat(i);
                String mime = track.getString(MediaFormat.KEY_MIME);
                if ("video/avc".equals(mime)) video = track;
                if ("audio/mp4a-latm".equals(mime)) audio = track;
            }
            assertNotNull(aspect.label + ": missing H.264 track", video);
            assertNotNull(aspect.label + ": missing AAC track", audio);
            int width = video.getInteger(MediaFormat.KEY_WIDTH);
            int height = video.getInteger(MediaFormat.KEY_HEIGHT);
            String rotation = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            boolean rotated = "90".equals(rotation) || "270".equals(rotation);
            assertEquals(aspect.label, quality.pixels(aspect.width), rotated ? height : width);
            assertEquals(aspect.label, quality.pixels(aspect.height), rotated ? width : height);
            long expectedUs = (CLIP_END_MS - CLIP_START_MS) * 1000;
            long audioUs = audio.getLong(MediaFormat.KEY_DURATION);
            long videoUs = video.getLong(MediaFormat.KEY_DURATION);
            // AAC samples and video frame timestamps each round to their native sample quantum.
            assertTrue(aspect.label + ": audio duration " + audioUs, Math.abs(audioUs - expectedUs) <= 80_000);
            assertTrue(aspect.label + ": video duration " + videoUs, Math.abs(videoUs - expectedUs) <= 80_000);
            assertTrue(aspect.label + ": stream duration difference", Math.abs(audioUs - videoUs) <= 80_000);
            verifyLayers(metadata, aspect, quality, rotated ? Integer.parseInt(rotation) : 0);
        } finally {
            metadata.release();
            media.release();
        }
    }

    private static void verifyLayers(MediaMetadataRetriever metadata, VideoAspect aspect, ExportQuality quality, int rotation) {
        int frameWidth = quality.pixels(aspect.width);
        int frameHeight = quality.pixels(aspect.height);
        Bitmap decoded = metadata.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
        assertNotNull(aspect.label + ": could not decode an exported frame", decoded);
        Bitmap preview = decoded;
        try {
            if (rotation != 0 && decoded.getWidth() == frameHeight && decoded.getHeight() == frameWidth) {
                Matrix matrix = new Matrix();
                matrix.postRotate(rotation);
                preview = Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), matrix, true);
            }
            assertEquals(frameWidth, preview.getWidth());
            assertEquals(frameHeight, preview.getHeight());
            int cover = preview.getPixel(Math.round(frameWidth * .30f), Math.round(frameHeight * .53f));
            int red = Color.red(cover);
            assertTrue(aspect.label + ": cover placement and alpha, red=" + red,
                    red >= 115 && red <= 205 && Color.blue(cover) >= 115 && Color.green(cover) < 80);

            int titlePixels = 0;
            int opaqueTitlePixels = 0;
            for (int y = frameHeight * 17 / 100; y < frameHeight * 28 / 100; y += 2) {
                for (int x = frameWidth * 40 / 100; x < frameWidth * 85 / 100; x += 2) {
                    int pixel = preview.getPixel(x, y);
                    int darkest = Math.min(Color.red(pixel), Math.min(Color.green(pixel), Color.blue(pixel)));
                    if (darkest >= 155) titlePixels++;
                    if (darkest > 235) opaqueTitlePixels++;
                }
            }
            assertTrue(aspect.label + ": title missing at its selected position", titlePixels > 20);
            assertTrue(aspect.label + ": title transparency not applied", opaqueTitlePixels < titlePixels / 5);
        } finally {
            if (preview != decoded) preview.recycle();
            decoded.recycle();
        }
    }

    private static void writeTone(File destination) throws Exception {
        int rate = 48_000;
        int samples = (int) (SOURCE_MS * rate / 1000);
        int dataBytes = samples * 2;
        ByteBuffer wav = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN);
        wav.putInt(0x46464952).putInt(36 + dataBytes).putInt(0x45564157);
        wav.putInt(0x20746d66).putInt(16).putShort((short) 1).putShort((short) 1);
        wav.putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16);
        wav.putInt(0x61746164).putInt(dataBytes);
        for (int i = 0; i < samples; i++) {
            double time = i / (double) rate;
            int frequency = time >= 0.6 && time < 1.6 ? 880 : 220;
            wav.putShort((short) (10_000 * Math.sin(2 * Math.PI * frequency * time)));
        }
        try (FileOutputStream file = new FileOutputStream(destination)) {
            file.write(wav.array());
        }
    }
}
