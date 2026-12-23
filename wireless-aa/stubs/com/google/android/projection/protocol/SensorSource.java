package com.google.android.projection.protocol;

import com.google.android.projection.proto.Protos;

public class SensorSource implements CarServiceProvider {
    public SensorSource(int[] sensors, int locationCharacterization,
                        Protos.FuelType[] fuelTypes, Protos.EvConnectorType[] evTypes) {}
    public void reportDrivingStatusData(int status) {}
    public void reportNightModeData(boolean night) {}
}
