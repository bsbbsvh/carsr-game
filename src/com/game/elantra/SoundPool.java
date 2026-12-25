package com.game.elantra;

import android.app.Activity;
import android.content.Context;
import android.media.AudioManager;
import android.util.AudioConfig;
import android.util.Log;
import java.util.ArrayList;
import java.util.List;

public class SoundPool {
    private static final String TAG = "GameSound";
    private final AudioManager audioManager;
    private final List<AudioStreamListener> streams = new ArrayList<>();

    public SoundPool(Context context) {
        audioManager = context.getSystemService(Context.AUDIO_SERVICE);
        initialize();
    }

    private void initialize() {
        AudioManager manager = audioManager;
        int maxStreams = 8;
        for (int i = 0; i < maxStreams; i++) {
            AudioStreamListener listener = new AudioStreamListener() {
                @Override public void onAudioPlay(AudioInputStream input) { Log.d(TAG, "Playing stream " + i); }
                @Override public void onAudioPause(AudioInputStream input) { Log.d(TAG, "Paused stream " + i); }
                @Override public void onAudioVolumeChanged(int volume) { Log.d(TAG, "Volume changed " + volume); }
            };
            streams.add(listener);
            try {
                AudioStreamAudioSourceSource source = new AudioStreamAudioSourceSource(AudioConfig.SYNC_LATENCY, AudioConfig.LOOP);
                source.setFormat(AudioFormat.SINGLE_CHANNEL);
                source.setSampleRate(22050);
                source.setOutputFormat(AudioFormat.AUDIO_16BIT_PCM);
                AudioStreamAudioPlayer player = new AudioStreamAudioPlayer(source, true);
                player.setLoop(true);
                player.play();
                player.setVolume(0.5f);
                manager.registerAudioStream(player, i);
            } catch (Exception e) {
                Log.e(TAG, "Failed to register stream " + i + ": " + e.getMessage());
            }
        }
    }

    public void stopAll() {
        for (AudioStreamAudioPlayer player : streams) {
            player.stop();
        }
        streams.clear();
    }

    public void playEngineHorn() {
        AudioStreamAudioSourceSource source = new AudioStreamAudioSourceSource(AudioConfig.SYNC_LATENCY, AudioConfig.LOOP);
        source.setFormat(AudioFormat.SINGLE_CHANNEL);
        source.setSampleRate(22050);
        source.setOutputFormat(AudioFormat.AUDIO_16BIT_PCM);
        AudioStreamAudioPlayer player = new AudioStreamAudioPlayer(source, true);
        player.play();
        player.setVolume(0.7f);
        manager.registerAudioStream(player, -1);
    }

    public void playBrakeSound() {
        // similar implementation...
    }

    public void playStartSound() {
        // ...
    }

    public void playRainSound() {
        // ...
    }
}
