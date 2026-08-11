package com.ife.simulator.infrastructure.diagnostics;

/**
 * A retained padding chunk used only to help a heap dump approach its requested target size.
 * Deliberately a distinct, clearly-named class (not one of the scenario's own marker types)
 * so anyone inspecting the resulting heap dump's class histogram can tell calibration padding
 * apart from genuine scenario evidence such as {@code IfeLeakMarker}.
 */
final class HeapCalibrationChunk {

    private final byte[] bytes;

    HeapCalibrationChunk(int size) {
        this.bytes = new byte[size];
    }

    int size() {
        return bytes.length;
    }
}
