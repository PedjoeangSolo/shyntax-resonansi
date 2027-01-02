package id.resonansi.player;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.util.Log;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.VideoFrameProcessingException;
import androidx.media3.common.audio.ToInt16PcmAudioProcessor;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.BitmapOverlay;
import androidx.media3.effect.OverlayEffect;
import androidx.media3.exoplayer.audio.TeeAudioProcessor;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.EditedMediaItemSequence;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.ProgressHolder;
import androidx.media3.transformer.Transformer;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Handles the two Transformer runs and a separate, retryable save to the file picker URI. */
@UnstableApi
final class VideoExport {
    interface Listener {
        void changed();
        void notifyUser(String message);
    }

    enum State { IDLE, ANALYZING, RENDERING, READY, SAVING }

    private static final String LOG_TAG = "ResonansiExport";

    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService files = Executors.newSingleThreadExecutor();
    private final ProgressHolder progress = new ProgressHolder();
    private State state = State.IDLE;
    private Transformer transformer;
    private ExportTimeline timeline;
    private File directory;
    private File audio;
    private File background;
    private File result;
    private String name;
    private boolean disposed;

    VideoExport(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    State state() {
        return state;
    }

    int progressPercent() {
        if (transformer == null) return -1;
        return transformer.getProgress(progress) == Transformer.PROGRESS_STATE_AVAILABLE
                ? progress.progress : -1;
    }

    String suggestedName() {
        return name;
    }

    void start(Uri source, String title, VisualizerPreset preset, VideoAspect aspect, AudioClip clip, VideoLayers layers, ExportQuality quality) {
        if (state != State.IDLE) return;
        String fileName = title.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        int extension = fileName.lastIndexOf('.');
        if (extension > 0) fileName = fileName.substring(0, extension);
        name = (fileName.isEmpty() ? "Resonansi" : fileName) + " - Resonansi.mp4";
        try {
            directory = new File(context.getCacheDir(), "export-" + UUID.randomUUID());
            if (!directory.mkdir()) throw new IOException("Unable to create export directory");
            audio = new File(directory, "audio.m4a");
            background = new File(directory, "background.png");
            result = new File(directory, "resonansi.mp4");
            timeline = new ExportTimeline(new File(directory, "frames"),
                    preset.hasVizTemplate() ? VisualizerPreset.SPECTRUM : preset.style, quality.fps);

            EditedMediaItem item = new EditedMediaItem.Builder(clip.applyTo(MediaItem.fromUri(source)))
                    .setRemoveVideo(true)
                    .setEffects(new Effects(Arrays.asList(new ToInt16PcmAudioProcessor(),
                            new TeeAudioProcessor(timeline)), Collections.emptyList()))
                    .build();
            transformer = transformerBuilder().setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(new Transformer.Listener() {
                        @Override
                        public void onCompleted(Composition composition, ExportResult completed) {
                            transformer = null;
                            try {
                                AudioMetadata meta = preset.hasVizTemplate()
                                        ? AudioMetadata.read(context, source, title) : null;
                                render(preset, aspect, timeline.finish(), layers, quality, meta);
                            } catch (IOException | RuntimeException error) {
                                fail("Visualisasi tidak dapat disiapkan.", error);
                            }
                        }
                    }).build();
            state = State.ANALYZING;
            transformer.start(item, audio.getAbsolutePath());
            listener.changed();
        } catch (IOException | RuntimeException error) {
            fail("Ekspor tidak dapat dimulai. Periksa akses file dan ruang penyimpanan.", error);
        }
    }

    private void render(VisualizerPreset preset, VideoAspect aspect, long durationMs,
            VideoLayers layers, ExportQuality quality, AudioMetadata metadata) throws IOException {
        Bitmap base = Bitmap.createBitmap(quality.pixels(aspect.width), quality.pixels(aspect.height), Bitmap.Config.ARGB_8888);
        base.eraseColor(VisualizerPreset.BACKGROUND_END[preset.background]);
        try (FileOutputStream output = new FileOutputStream(background)) {
            if (!base.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                throw new IOException("Unable to write video background");
            }
        } finally {
            base.recycle();
        }

        EditedMediaItem video = new EditedMediaItem.Builder(new MediaItem.Builder()
                .setUri(Uri.fromFile(background)).setMimeType(MimeTypes.IMAGE_PNG)
                .setImageDurationMs(durationMs).build())
                .setFrameRate(quality.fps)
                .setEffects(new Effects(Collections.emptyList(), Collections.singletonList(
                        new OverlayEffect(Collections.singletonList(
                                new TimelineOverlay(context, timeline, preset, aspect, layers, quality, durationMs, metadata))))))
                .build();
        EditedMediaItem soundtrack = new EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(audio)))
                .setRemoveVideo(true)
                .build();
        Composition composition = new Composition.Builder(
                new EditedMediaItemSequence.Builder(video).build(),
                new EditedMediaItemSequence.Builder(soundtrack).build())
                .setTransmuxAudio(true)
                .build();
        transformer = transformerBuilder().setVideoMimeType(MimeTypes.VIDEO_H264)
                .setEncoderFactory(new androidx.media3.transformer.DefaultEncoderFactory.Builder(context)
                        .setRequestedVideoEncoderSettings(new androidx.media3.transformer.VideoEncoderSettings.Builder()
                                .setBitrate(quality.videoBitrate).build()).build())
                .addListener(new Transformer.Listener() {
                    @Override
                    public void onCompleted(Composition composition, ExportResult completed) {
                        transformer = null;
                        if (completed.videoFrameCount <= 0 || completed.audioMimeType == null) {
                            fail("MP4 tidak berisi video dan audio yang lengkap.", null);
                            return;
                        }
                        state = State.READY;
                        listener.changed();
                    }
                }).build();
        state = State.RENDERING;
        transformer.start(composition, result.getAbsolutePath());
        listener.changed();
    }

    private Transformer.Builder transformerBuilder() {
        return new Transformer.Builder(context).addListener(new Transformer.Listener() {
            @Override
            public void onError(Composition composition, ExportResult result, ExportException error) {
                transformer = null;
                fail(state == State.ANALYZING
                        ? "Audio tidak dapat diproses untuk ekspor."
                        : "Video tidak dapat dibuat pada perangkat ini.", error);
            }
        });
    }

    void save(Uri destination) {
        if (state != State.READY) return;
        state = State.SAVING;
        listener.changed();
        File source = result;
        files.execute(() -> {
            boolean opened = false;
            try (FileInputStream input = new FileInputStream(source);
                 OutputStream output = context.getContentResolver().openOutputStream(destination, "wt")) {
                if (output == null) throw new IOException("Unable to open MP4 destination");
                opened = true;
                byte[] buffer = new byte[128 * 1024];
                int bytes;
                while ((bytes = input.read(buffer)) != -1) output.write(buffer, 0, bytes);
            } catch (IOException | RuntimeException error) {
                if (opened) {
                    try {
                        DocumentsContract.deleteDocument(context.getContentResolver(), destination);
                    } catch (IOException | RuntimeException cleanupError) {
                        Log.w(LOG_TAG, "Unable to remove partial destination", cleanupError);
                    }
                }
                main.post(() -> {
                    if (disposed) {
                        cleanUp();
                        return;
                    }
                    Log.w(LOG_TAG, "Unable to save MP4", error);
                    state = State.READY;
                    listener.changed();
                    listener.notifyUser("MP4 belum tersimpan. Pilih lokasi lain dan coba lagi.");
                });
                return;
            }
            main.post(() -> {
                cleanUp();
                state = State.IDLE;
                if (!disposed) {
                    listener.changed();
                    listener.notifyUser("Video MP4 tersimpan.");
                }
            });
        });
    }

    void cancel() {
        if (state == State.SAVING) return;
        if (transformer != null) {
            transformer.cancel();
            transformer = null;
        }
        cleanUp();
        state = State.IDLE;
        if (!disposed) listener.changed();
    }

    void dispose() {
        disposed = true;
        cancel();
        files.shutdown();
    }

    private void fail(String message, Exception error) {
        if (error != null) Log.w(LOG_TAG, message, error);
        cancel();
        if (!disposed) listener.notifyUser(message);
    }

    private void cleanUp() {
        if (timeline != null) {
            try {
                timeline.close();
            } catch (IOException error) {
                Log.w(LOG_TAG, "Unable to close frame file", error);
            }
            timeline = null;
        }
        if (directory != null) {
            File[] temporaryFiles = directory.listFiles();
            if (temporaryFiles != null) {
                for (File temporary : temporaryFiles) {
                    if (!temporary.delete()) Log.w(LOG_TAG, "Unable to remove temporary export file");
                }
            }
            if (!directory.delete()) Log.w(LOG_TAG, "Unable to remove temporary export directory");
            directory = null;
        }
    }

    private static final class TimelineOverlay extends BitmapOverlay {
        private final Context context;
        private final ExportTimeline timeline;
        private final VisualizerPreset preset;
        private final float[] values;
        private final VideoLayers layers;
        private final AudioMetadata metadata;
        private final long durationMs;
        private final Bitmap bitmap;
        private final Canvas canvas;
        private final VisualizerRenderer renderer = new VisualizerRenderer();

        TimelineOverlay(Context context, ExportTimeline timeline, VisualizerPreset preset,
                VideoAspect aspect, VideoLayers layers, ExportQuality quality, long durationMs,
                AudioMetadata metadata) {
            this.context = context;
            this.timeline = timeline;
            this.preset = preset;
            this.layers = layers;
            this.metadata = metadata;
            this.durationMs = durationMs;
            renderer.setTrackMetadata(metadata);
            values = new float[timeline.valueCount()];
            bitmap = Bitmap.createBitmap(quality.pixels(aspect.width), quality.pixels(aspect.height), Bitmap.Config.ARGB_8888);
            canvas = new Canvas(bitmap);
        }

        @Override
        public Bitmap getBitmap(long presentationTimeUs) throws VideoFrameProcessingException {
            try {
                timeline.read(presentationTimeUs, values);
            } catch (IOException error) {
                throw new VideoFrameProcessingException(error);
            }
            renderer.draw(context, canvas, bitmap.getWidth(), bitmap.getHeight(), preset, values,
                    layers, presentationTimeUs / 1000L, durationMs);
            return bitmap;
        }

        @Override
        public void release() throws VideoFrameProcessingException {
            try {
                super.release();
            } finally {
                renderer.release();
                if (metadata != null && metadata.cover != null && !metadata.cover.isRecycled()) {
                    metadata.cover.recycle();
                }
                bitmap.recycle();
            }
        }
    }
}
