package id.resonansi.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.content.Context;
import android.media.AudioManager;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class EqualizerTest {
    @Test
    public void remembersSettings() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        int session = context.getSystemService(AudioManager.class).generateAudioSessionId();
        AudioTone first = new AudioTone(context, session);
        assumeTrue("No equalizer on this device", first.available());
        first.setLevel(0, first.maximum());
        first.setEnabled(true);
        int saved = first.level(0);
        first.release();

        AudioTone second = new AudioTone(context, session);
        try {
            assertEquals(saved, second.level(0));
            assertTrue(second.enabled());
        } finally {
            second.setLevel(0, 0);
            second.setEnabled(false);
            second.release();
        }
    }
}
