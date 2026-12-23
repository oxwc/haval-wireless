package com.google.android.projection.protocol;

public class MediaPlaybackStatus implements CarServiceProvider {
    public interface MediaPlaybackStatusListener {
        void onMediaMetadata(String title, String artist, String album, byte[] albumArt,
                             String playlist, int durationSeconds, int rating);
        void onMediaStatus(int state, String source, int positionSeconds,
                           boolean shuffle, boolean repeat, boolean repeatOne);
    }
    public MediaPlaybackStatus(MediaPlaybackStatusListener listener) {}
}
