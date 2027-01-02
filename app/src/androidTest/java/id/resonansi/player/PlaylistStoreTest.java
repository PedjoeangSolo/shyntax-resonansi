package id.resonansi.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;

@RunWith(AndroidJUnit4.class)
public class PlaylistStoreTest {
    @Test
    public void savesOnlyLastingTracksAndDeletes() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Uri kept = Uri.parse("content://uji/1");
        Uri temporary = Uri.parse("content://uji/2");
        new PlaylistStore(context).save("Uji playlist", Arrays.asList(
                new QueueStore.Track(kept, "Lagu", true), new QueueStore.Track(temporary, "Sementara", false)));

        PlaylistStore reloaded = new PlaylistStore(context);
        try {
            assertEquals(1, reloaded.tracks("Uji playlist").size());
            assertEquals("Lagu", reloaded.tracks("Uji playlist").get(0).title);
            assertTrue(reloaded.contains(kept));
            assertFalse(reloaded.contains(temporary));
        } finally {
            reloaded.delete("Uji playlist");
        }
        assertFalse(new PlaylistStore(context).exists("Uji playlist"));
    }
}
