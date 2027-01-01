package id.resonansi.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import androidx.media3.common.C;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class ExportTimelineTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void keepsFrameTimingAcrossInputBuffersAndAFlush() throws Exception {
        try (ExportTimeline timeline = new ExportTimeline(temporary.newFile(), VisualizerPreset.WAVEFORM)) {
            timeline.flush(48000, 1, C.ENCODING_PCM_16BIT);
            timeline.handleBuffer(pcm(900, (short) 16000));
            timeline.handleBuffer(pcm(700, (short) 16000));
            timeline.handleBuffer(pcm(1600, (short) -16000));
            timeline.handleBuffer(pcm(400, (short) -16000));
            timeline.flush(48000, 1, C.ENCODING_PCM_16BIT);

            assertEquals(75, timeline.finish());
            float[] values = new float[timeline.valueCount()];
            timeline.read(66_666, values);
            assertTrue(values[values.length - 1] < -.4f);
            timeline.read(0, values);
            assertTrue(values[values.length - 1] > .4f);
            timeline.read(33_333, values);
            assertTrue(values[values.length - 1] < -.4f);
        }
    }

    @Test
    public void requiresDecodedAudioBeforeStartingVideo() throws Exception {
        try (ExportTimeline timeline = new ExportTimeline(temporary.newFile(), VisualizerPreset.ORBIT)) {
            timeline.flush(44100, 2, C.ENCODING_PCM_16BIT);
            try {
                timeline.finish();
                fail("An empty audio stream cannot provide a video duration");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("sampel"));
            }
        }
    }

    private static ByteBuffer pcm(int count, short value) {
        ByteBuffer buffer = ByteBuffer.allocate(count * 2).order(ByteOrder.nativeOrder());
        for (int i = 0; i < count; i++) buffer.putShort(value);
        buffer.flip();
        return buffer;
    }
}
