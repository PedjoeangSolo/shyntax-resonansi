package id.resonansi.player;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Transfers the newest decoded samples from the audio thread to the renderer. */
final class PcmWindow {
    static final int SIZE = 2048;
    private static final int PCM_16_BYTES = 2;
    private final float[] samples = new float[SIZE];
    private int cursor;
    private int sampleRate = 48000;

    synchronized void append(ByteBuffer input, int channels) {
        if (channels <= 0) return;
        ByteBuffer pcm = input.duplicate().order(ByteOrder.nativeOrder());
        int frameBytes = channels * PCM_16_BYTES;
        int frames = pcm.remaining() / frameBytes;
        if (frames > SIZE) pcm.position(pcm.position() + (frames - SIZE) * frameBytes);
        while (pcm.remaining() >= frameBytes) {
            int sum = 0;
            for (int channel = 0; channel < channels; channel++) sum += pcm.getShort();
            samples[cursor] = sum / (channels * 32768f);
            cursor = (cursor + 1) % SIZE;
        }
    }

    synchronized int copyTo(float[] target) {
        System.arraycopy(samples, cursor, target, 0, SIZE - cursor);
        System.arraycopy(samples, 0, target, SIZE - cursor, cursor);
        return sampleRate;
    }

    synchronized void reset(int rate) {
        if (rate > 0) sampleRate = rate;
        Arrays.fill(samples, 0);
        cursor = 0;
    }
}
