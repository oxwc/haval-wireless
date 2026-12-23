package com.google.android.projection.protocol;

import com.google.android.projection.proto.Protos;

public class AudioSink implements CarServiceProvider {
    public interface AudioListener {
        void mediaConfigurationCallback(int configIndex);
        void onAudioData(int sessionId, long timestamp, byte[] data);
        void onCodecConfig(byte[] data);
        void onSetUp(int codecType);
        void onShutdown();
        void onStart(int sessionId);
        void onStop(int sessionId);
    }
    public AudioSink(AudioListener listener) {}
    public void setAudioType(Protos.AudioStreamType type) {}
    public void setCodecType(Protos.MediaCodecType type) {}
    public void addSupportedConfiguration(int sampleRate, int bits, int channels) {}
    public void ackFrames(int sessionId, int count) {}
    public void ackFrames(int sessionId, long[] receiveTimestampNs) {}
    public void sendUnderflowNotification(int sessionId) {}
}
