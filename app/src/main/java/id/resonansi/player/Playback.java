package id.resonansi.player;

import android.content.Context;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;

import java.util.ArrayList;
import java.util.List;

/**
 * The one player and queue shared by the screen and the background service. Each holder calls
 * acquire() and release(); the player lives until the last one lets go. Main thread only.
 */
@UnstableApi
final class Playback {
    private static Playback current;
    private static int holders;

    final PcmWindow pcm = new PcmWindow();
    final QueueStore store;
    final List<QueueStore.Track> tracks;
    final ExoPlayer player;
    final AudioTone tone;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private long sleepAt;
    private final Runnable sleep;
    private static final long POSITION_SAVE_MS = 10_000;
    private final Runnable rememberPosition = new Runnable() {
        @Override
        public void run() {
            MediaItem item = player.getCurrentMediaItem();
            if (item != null) store.savePosition(item.mediaId, player.getCurrentPosition());
            handler.postDelayed(this, POSITION_SAVE_MS);
        }
    };

    private Playback(Context context) {
        store = new QueueStore(context);
        tracks = store.restoreTracks();
        player = AudioGraph.create(context, pcm);
        player.setWakeMode(C.WAKE_MODE_LOCAL);
        int audioSession = context.getSystemService(AudioManager.class).generateAudioSessionId();
        player.setAudioSessionId(audioSession);
        tone = new AudioTone(context, audioSession);
        player.setRepeatMode(store.repeatMode());
        player.setShuffleModeEnabled(store.shuffle());
        sleep = () -> {
            sleepAt = 0;
            player.pause();
        };
        restoreQueue();
        player.addListener(new Player.Listener() {
            @Override
            public void onEvents(Player source, Player.Events events) {
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)
                        || events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)) save();
                if (events.contains(Player.EVENT_REPEAT_MODE_CHANGED)
                        || events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
                    store.saveModes(source.getRepeatMode(), source.getShuffleModeEnabled());
                }
                if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) {
                    // Keeps the position recent in case the system ends the process mid-song.
                    handler.removeCallbacks(rememberPosition);
                    if (source.isPlaying()) handler.postDelayed(rememberPosition, POSITION_SAVE_MS);
                }
            }
        });
    }

    static Playback acquire(Context context) {
        if (current == null) current = new Playback(context.getApplicationContext());
        holders++;
        return current;
    }

    static void release() {
        if (current == null || --holders > 0) return;
        current.handler.removeCallbacks(current.sleep);
        current.handler.removeCallbacks(current.rememberPosition);
        current.save();
        current.tone.release();
        current.player.release();
        current = null;
    }

    private void restoreQueue() {
        if (tracks.isEmpty()) return;
        String active = store.activeUri();
        int index = 0;
        long position = 0;
        List<MediaItem> items = new ArrayList<>(tracks.size());
        for (int i = 0; i < tracks.size(); i++) {
            if (tracks.get(i).uri.toString().equals(active)) {
                index = i;
                position = store.position();
            }
            items.add(tracks.get(i).mediaItem());
        }
        player.setMediaItems(items, index, position);
        player.prepare();
    }

    void save() {
        MediaItem item = player.getCurrentMediaItem();
        store.save(tracks, item == null ? "" : item.mediaId, player.getCurrentPosition());
    }

    /** Pauses after the given number of minutes. Zero cancels the timer. */
    void sleepAfter(int minutes) {
        handler.removeCallbacks(sleep);
        sleepAt = 0;
        if (minutes <= 0) return;
        long delay = minutes * 60_000L;
        sleepAt = SystemClock.elapsedRealtime() + delay;
        handler.postDelayed(sleep, delay);
    }

    /** Whole minutes left on the sleep timer, rounded up, or zero when off. */
    int sleepMinutesLeft() {
        if (sleepAt == 0) return 0;
        return (int) Math.max(1, (sleepAt - SystemClock.elapsedRealtime() + 59_999) / 60_000);
    }
}
