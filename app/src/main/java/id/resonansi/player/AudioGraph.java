package id.resonansi.player;

import android.content.Context;

import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.exoplayer.audio.TeeAudioProcessor;

import java.nio.ByteBuffer;

@UnstableApi
final class AudioGraph {
    static ExoPlayer create(Context context, PcmWindow samples) {
        TeeAudioProcessor tap = new TeeAudioProcessor(new TeeAudioProcessor.AudioBufferSink() {
            private int channels;

            @Override
            public void flush(int sampleRateHz, int channelCount, int encoding) {
                channels = encoding == C.ENCODING_PCM_16BIT ? channelCount : 0;
                samples.reset(sampleRateHz);
            }

            @Override
            public void handleBuffer(ByteBuffer buffer) {
                samples.append(buffer, channels);
            }
        });
        DefaultRenderersFactory factory = new DefaultRenderersFactory(context) {
            @Override
            protected AudioSink buildAudioSink(Context context, boolean floatOutput,
                    boolean playbackParameters) {
                return new DefaultAudioSink.Builder(context)
                        .setAudioProcessors(new AudioProcessor[]{tap})
                        .setEnableFloatOutput(false)
                        .setEnableAudioTrackPlaybackParams(playbackParameters)
                        .build();
            }
        };
        ExoPlayer player = new ExoPlayer.Builder(context, factory).build();
        player.setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true);
        player.setHandleAudioBecomingNoisy(true);
        return player;
    }
}
