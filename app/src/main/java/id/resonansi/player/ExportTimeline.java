package id.resonansi.player;

import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.audio.TeeAudioProcessor;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.util.Arrays;

/** Captures one compact drawing frame per video timestamp while audio is decoded. */
@UnstableApi
final class ExportTimeline implements TeeAudioProcessor.AudioBufferSink, Closeable {
    static final int FPS = 30;
    private final RandomAccessFile data;
    private final PcmWindow window = new PcmWindow();
    private final Spectrum spectrum = new Spectrum();
    private final float[] samples = new float[PcmWindow.SIZE];
    private final float[] bands = new float[VisualizerRenderer.BAND_COUNT];
    private final float[] peaks = new float[VisualizerRenderer.BAND_COUNT];
    private final byte[] frame;
    private final boolean waveform;
    private final float decay;
    private int rate;
    private int channels;
    private long sampleCount;
    private long frameCount;
    private IOException failure;

    ExportTimeline(File file, int style) throws IOException {
        this(file, style, VisualizerPreset.DEFAULT_SMOOTHNESS);
    }

    ExportTimeline(File file, int style, int smoothness) throws IOException {
        decay = smoothness / 100f;
        data = new RandomAccessFile(file, "rw");
        waveform = style == VisualizerPreset.WAVEFORM;
        frame = new byte[waveform ? VisualizerRenderer.WAVE_POINTS : VisualizerRenderer.BAND_COUNT];
    }

    @Override
    public synchronized void flush(int sampleRate, int channelCount, int encoding) {
        if (sampleRate <= 0 || channelCount <= 0 || encoding != C.ENCODING_PCM_16BIT) {
            failure = new IOException("Format PCM tidak didukung");
            return;
        }
        if (rate == 0) {
            rate = sampleRate;
            channels = channelCount;
            window.reset(rate);
        } else if (sampleRate != rate || channelCount != channels) {
            failure = new IOException("Format PCM berubah selama ekspor");
        }
    }

    @Override
    public synchronized void handleBuffer(ByteBuffer buffer) {
        if (failure != null || rate == 0) return;
        int frameBytes = channels * 2;
        ByteBuffer input = buffer.duplicate();
        int end = input.limit();
        try {
            while (end - input.position() >= frameBytes) {
                long boundary = ((frameCount + 1) * rate + FPS - 1) / FPS;
                int frames = (int) Math.min((end - input.position()) / frameBytes, boundary - sampleCount);
                input.limit(input.position() + frames * frameBytes);
                window.append(input, channels);
                input.position(input.limit());
                input.limit(end);
                sampleCount += frames;
                if (sampleCount == boundary) writeFrame();
            }
        } catch (IOException error) {
            failure = error;
        }
    }

    synchronized long finish() throws IOException {
        if (failure != null) throw failure;
        if (sampleCount == 0) throw new IOException("Audio tidak memiliki sampel yang dapat diputar");
        if (frameCount == 0 || sampleCount > (frameCount * rate + FPS - 1) / FPS) writeFrame();
        return (sampleCount * 1000 + rate - 1) / rate;
    }

    synchronized void read(long timestampUs, float[] destination) throws IOException {
        // The frame timestamp is rounded down by the image loader.
        long index = (timestampUs * FPS + 500_000) / 1_000_000;
        if (frameCount == 0) {
            Arrays.fill(destination, 0);
            return;
        }
        data.seek(Math.min(index, frameCount - 1) * frame.length);
        data.readFully(frame);
        for (int i = 0; i < frame.length; i++) destination[i] = frame[i] / 127f;
    }

    int valueCount() {
        return frame.length;
    }

    private void writeFrame() throws IOException {
        window.copyTo(samples);
        if (waveform) {
            for (int i = 0; i < frame.length; i++) {
                frame[i] = (byte) Math.round(samples[i * samples.length / frame.length] * 127);
            }
        } else {
            spectrum.measure(samples, rate, bands);
            for (int i = 0; i < frame.length; i++) {
                peaks[i] = Math.max(bands[i], peaks[i] * decay);
                frame[i] = (byte) Math.round(peaks[i] * 127);
            }
        }
        data.write(frame);
        frameCount++;
    }

    @Override
    public synchronized void close() throws IOException {
        data.close();
    }
}
