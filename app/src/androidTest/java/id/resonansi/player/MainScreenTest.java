package id.resonansi.player;

import static org.junit.Assert.assertTrue;

import androidx.media3.common.util.UnstableApi;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@UnstableApi
public class MainScreenTest {
    @Test
    public void opensTheFullscreenVisualizer() {
        try (ActivityScenario<PlayerActivity> screen = ActivityScenario.launch(PlayerActivity.class)) {
            screen.onActivity(activity -> {
                activity.showFullscreen();
                assertTrue(activity.fullscreenOpen());
            });
        }
    }
}
