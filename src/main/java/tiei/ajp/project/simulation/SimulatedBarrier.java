/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import tiei.ajp.project.device.GateBarrier;

/**
 * Opens only on a controller command and admits only the authorized plate.
 */
class SimulatedBarrier implements GateBarrier {
    private volatile String authorizedPlate;

    @Override
    public void openFor(String plate) {
        authorizedPlate = plate;
    }

    @Override
    public void close() {
        authorizedPlate = null;
    }

    boolean isOpen() {
        return authorizedPlate != null;
    }

    String authorizedPlate() {
        return authorizedPlate;
    }

    void requirePassage(String plate) {
        if (!plate.equals(authorizedPlate)) {
            throw new IllegalStateException("Barrier is closed for " + plate);
        }
    }
}
