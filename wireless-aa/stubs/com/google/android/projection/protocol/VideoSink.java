package com.google.android.projection.protocol;

import com.google.android.projection.proto.Protos;

public class VideoSink implements CarServiceProvider {
    public static abstract class ProjectionListener {
        public void onCodecConfig(byte[] data) {}
        public void onCodecSetup(int mediaCodecType) {}
        public void onProjectionUpdate(VideoFrame frame) {}
        public void onSourceVideoConfigChanged(int width, int height, Protos.VideoConfiguration config) {}
        public void onVideoFocusModeChange(int focusMode, int reason) {}
        public void onVideoFocusRequest(int focus, int reason) {}
    }
    public VideoSink(ProjectionListener listener, boolean autoStart, int maxUnacked) {}
    public void setCodecType(Protos.MediaCodecType type) {}
    public void setDisplayIdAndType(int id, Protos.DisplayType type) {}
    public void addSupportedConfiguration(Protos.VideoConfiguration config) {}
    public void setVideoFocus(int focusMode, int reason, boolean unsolicited) {}
    public void ackFrames(int sessionId, int count) {}
}
