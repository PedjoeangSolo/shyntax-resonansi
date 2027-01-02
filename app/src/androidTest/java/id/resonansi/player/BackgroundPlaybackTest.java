package id.resonansi.player;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.net.Uri;
import android.os.SystemClock;

import androidx.lifecycle.Lifecycle;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.common.util.concurrent.ListenableFuture;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
@UnstableApi
public class BackgroundPlaybackTest {
    @Test
    public void controllersCannotChangeTheQueue() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        AtomicReference<ListenableFuture<MediaController>> pending = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> pending.set(new MediaController.Builder(context,
                new SessionToken(context, new ComponentName(context, PlaybackService.class))).buildAsync()));
        MediaController controller = pending.get().get(10, TimeUnit.SECONDS);
        instrumentation.runOnMainSync(() -> {
            try {
                assertTrue(controller.isCommandAvailable(Player.COMMAND_PLAY_PAUSE));
                assertFalse(controller.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS));
                assertFalse(controller.isCommandAvailable(Player.COMMAND_SET_MEDIA_ITEM));
            } finally {
                controller.release();
            }
        });
    }

    @Test
    public void keepsPlayingAfterTheScreenStops() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        File audio = new File(instrumentation.getTargetContext().getCacheDir(), "background.mp3");
        try (InputStream input = instrumentation.getContext().getAssets().open("test-signal.mp3");
             FileOutputStream output = new FileOutputStream(audio)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        }
        try (ActivityScenario<PlayerActivity> screen = ActivityScenario.launch(PlayerActivity.class)) {
            Playback[] playback = new Playback[1];
            screen.onActivity(activity -> {
                playback[0] = Playback.acquire(activity);
                Player player = playback[0].player;
                player.setMediaItem(MediaItem.fromUri(Uri.fromFile(audio)));
                player.setRepeatMode(Player.REPEAT_MODE_ONE);
                player.prepare();
                player.play();
            });
            try {
                screen.moveToState(Lifecycle.State.CREATED);
                SystemClock.sleep(3000);
                AtomicBoolean playing = new AtomicBoolean();
                instrumentation.runOnMainSync(() -> playing.set(playback[0].player.isPlaying()));
                assertTrue("Playback stopped with the screen", playing.get());
            } finally {
                instrumentation.runOnMainSync(() -> {
                    playback[0].player.clearMediaItems();
                    playback[0].player.setRepeatMode(Player.REPEAT_MODE_OFF);
                    Playback.release();
                });
            }
        }
    }
}
