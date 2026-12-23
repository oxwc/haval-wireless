package com.google.android.projection.protocol;

import com.google.android.projection.proto.Protos;

public class NavigationStatus implements CarServiceProvider {
    public interface NavigationStatusListener {
        void onNavigationCurrentPosition(Protos.NavigationCurrentPosition pos);
        void onNavigationState(Protos.NavigationState state);
        void onNextTurn(String roadName, int turnSide, int event, byte[] image, int turnNumber, int turnUnit);
        void onNextTurnDistance(int distanceMeters, int timeSeconds, int displayDistance, int displayUnit);
        void onStatus(int status);
    }
    public NavigationStatus(NavigationStatusListener listener, int minIntervalMs,
                            Protos.NavigationStatusService.InstrumentClusterType type,
                            int imageWidth, int imageHeight, int imageColorDepthBits) {}
}
