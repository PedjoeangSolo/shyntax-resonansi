package id.resonansi.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class AudioAnalysisTest {
    @Test
    public void pcmWindowDownmixesAndKeepsTheNewestFrames() {
        PcmWindow window = new PcmWindow();
        ByteBuffer input = ByteBuffer.allocate((PcmWindow.SIZE + 1) * 4).order(ByteOrder.nativeOrder());
        input.putShort((short) 100).putShort((short) 200);
        for (int i = 0; i < PcmWindow.SIZE; i++) {
            input.putShort((short) (i * 2)).putShort((short) 0);
        }
        input.flip();

        window.reset(44100);
        window.append(input.asReadOnlyBuffer(), 2);
        float[] samples = new float[PcmWindow.SIZE];
        assertEquals(44100, window.copyTo(samples));
        assertEquals(0f, samples[0], 0f);
        assertEquals((PcmWindow.SIZE - 1) / 32768f, samples[PcmWindow.SIZE - 1], 0f);
        assertEquals(0, input.position());
    }

    @Test
    public void spectrumSeparatesToneFromSilence() {
        int rate = 48000;
        float[] samples = new float[PcmWindow.SIZE];
        float[] bands = new float[40];
        Spectrum spectrum = new Spectrum();
        spectrum.measure(samples, rate, bands);
        for (float band : bands) assertEquals(0f, band, 0f);

        for (int i = 0; i < samples.length; i++) {
            samples[i] = (float) (0.55 * Math.sin(2 * Math.PI * 1000 * i / rate));
        }
        spectrum.measure(samples, rate, bands);
        int strongest = 0;
        for (int i = 1; i < bands.length; i++) {
            if (bands[i] > bands[strongest]) strongest = i;
        }
        int frequencyBand = (int) (bands.length * Math.log(1000.0 / 50) / Math.log(16000.0 / 50));
        assertTrue(Math.abs(strongest - frequencyBand) <= 1);
        assertTrue(bands[strongest] > 0.85f);
        assertEquals(0f, bands[bands.length - 1], 0f);
    }
}
