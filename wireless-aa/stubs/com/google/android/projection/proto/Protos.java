package com.google.android.projection.proto;

public final class Protos {
    public enum MediaCodecType { MEDIA_CODEC_VIDEO_H264_BP, MEDIA_CODEC_AUDIO_PCM }
    public enum DisplayType { DISPLAY_TYPE_MAIN }
    public enum AudioStreamType { AUDIO_STREAM_GUIDANCE, AUDIO_STREAM_MEDIA }
    public enum FuelType { FUEL_TYPE_UNLEADED }
    public enum EvConnectorType { EV_CONNECTOR_TYPE_UNKNOWN }
    public enum KeyCode { KEYCODE_HOME }
    public enum MessageStatus { STATUS_SUCCESS }
    public static final class VideoConfiguration {
        public static final class Builder {
            public Builder setCodecResolution(VideoCodecResolutionType v) { return this; }
            public Builder setFrameRate(VideoFrameRateType v) { return this; }
            public Builder setWidthMargin(int v) { return this; }
            public Builder setHeightMargin(int v) { return this; }
            public Builder setDensity(int v) { return this; }
            public Builder setDecoderAdditionalDepth(int v) { return this; }
            public VideoConfiguration build() { return new VideoConfiguration(); }
        }
        public static Builder newBuilder() { return new Builder(); }
    }
    public enum VideoCodecResolutionType { VIDEO_800x480, VIDEO_1280x720, VIDEO_1920x1080 }
    public enum VideoFrameRateType { VIDEO_FPS_60, VIDEO_FPS_30 }
    public static final class NavigationStatusService {
        public enum InstrumentClusterType { ENUM, IMAGE }
    }
    public static final class NavigationCurrentPosition {}
    public static final class NavigationState {}
}
