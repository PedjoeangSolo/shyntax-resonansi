package id.resonansi.player;

import android.app.PendingIntent;
import android.content.Intent;

import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

/** Keeps audio playing off screen, with notification, lock screen and headset controls. */
@UnstableApi
public final class PlaybackService extends MediaSessionService {
    private Playback playback;
    private MediaSession session;

    @Override
    public void onCreate() {
        super.onCreate();
        playback = Playback.acquire(this);
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, PlayerActivity.class), PendingIntent.FLAG_IMMUTABLE);
        session = new MediaSession.Builder(this, playback.player).setSessionActivity(open)
                .setCallback(new MediaSession.Callback() {
                    @Override
                    public MediaSession.ConnectionResult onConnect(MediaSession target,
                            MediaSession.ControllerInfo controller) {
                        // The queue is managed in the app; controllers may only drive playback.
                        Player.Commands commands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
                                .buildUpon()
                                .removeAll(Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_CHANGE_MEDIA_ITEMS)
                                .build();
                        return new MediaSession.ConnectionResult.AcceptedResultBuilder(target)
                                .setAvailablePlayerCommands(commands)
                                .build();
                    }
                }).build();
        addSession(session);
    }

    @Override
    public MediaSession onGetSession(MediaSession.ControllerInfo controller) {
        return session;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        Player player = playback.player;
        playback.save();
        if (!player.getPlayWhenReady() || player.getMediaItemCount() == 0
                || player.getPlaybackState() == Player.STATE_ENDED) {
            stopSelf();
        }
    }

    @Override
    public void onDestroy() {
        session.release();
        Playback.release();
        super.onDestroy();
    }
}
