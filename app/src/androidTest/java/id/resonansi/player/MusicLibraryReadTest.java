package id.resonansi.player;

import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.app.Instrumentation;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.InputStream;
import java.io.OutputStream;

@RunWith(AndroidJUnit4.class)
public class MusicLibraryReadTest {
    @Test
    public void findsMusicAndItsFolder() throws Exception {
        assumeTrue(Build.VERSION.SDK_INT >= 29);
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        ContentResolver resolver = instrumentation.getTargetContext().getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Audio.Media.DISPLAY_NAME, "library-test.mp3");
        values.put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg");
        values.put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/ShyntaxTest");
        values.put(MediaStore.Audio.Media.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values);
        try {
            try (InputStream input = instrumentation.getContext().getAssets().open("test-signal.mp3");
                 OutputStream output = resolver.openOutputStream(uri)) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            }
            ContentValues published = new ContentValues();
            published.put(MediaStore.Audio.Media.IS_PENDING, 0);
            resolver.update(uri, published, null, null);

            boolean found = false;
            for (MusicLibrary.Song song : MusicLibrary.load(instrumentation.getTargetContext())) {
                found |= song.uri().getLastPathSegment().equals(uri.getLastPathSegment())
                        && song.folder.equals("Music/ShyntaxTest");
            }
            assertTrue(found);
        } finally {
            resolver.delete(uri, null, null);
        }
    }
}
