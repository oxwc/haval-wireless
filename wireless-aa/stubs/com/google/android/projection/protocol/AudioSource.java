package com.google.android.projection.protocol;

import com.google.android.projection.proto.Protos;

public class AudioSource implements CarServiceProvider {
    public interface AudioSourceListener {
        void ackCallback(int sessionId, int ackCount);
        int microphoneRequestCallback(boolean open, boolean ancEnabled, boolean ecEnabled, int maxUnacked);
    }
    public AudioSource(Protos.MediaCodecType codecType, AudioSourceListener listener) {}
    public void setConfig(int sampleRate, int bits, int channels) {}
    public void send(long timestamp, byte[] data) {}
}
