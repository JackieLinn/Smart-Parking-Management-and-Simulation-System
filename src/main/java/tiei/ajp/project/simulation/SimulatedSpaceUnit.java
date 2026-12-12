/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import tiei.ajp.project.device.ParkingDeviceController;
import tiei.ajp.project.device.SpaceDevice;

import java.util.EnumSet;
import java.util.Objects;

/**
 * Simulates a sensor triggering a space camera on arrival and departure.
 */
public class SimulatedSpaceUnit implements SpaceDevice, TrafficDevices.ParkingSpot {
    private final long spaceId;
    private final ParkingDeviceController controller;
    private final SimulationClock clock;
    private final SimulatedCamera camera = new SimulatedCamera();
    private final EnumSet<Component> failed = EnumSet.noneOf(Component.class);
    private boolean enabled = true;

    SimulatedSpaceUnit(long spaceId, ParkingDeviceController controller, SimulationClock clock) {
        this.spaceId = spaceId;
        this.controller = controller;
        this.clock = clock;
    }

    public void vehicleArrives(String plate) {
        requireEnabled();
        controller.spaceArrival(spaceId, camera.capturePlate(plate), clock.instant());
    }

    public void vehicleDeparts(String plate) {
        requireEnabled();
        controller.spaceDeparture(spaceId, camera.capturePlate(plate), clock.instant());
    }

    public void fail(Component component) {
        failed.add(Objects.requireNonNull(component));
        selfTest();
    }

    public void repair(Component component) {
        failed.remove(Objects.requireNonNull(component));
        selfTest();
    }

    /**
     * Health reports can be sent while the parking unit is disabled.
     */
    public void selfTest() {
        controller.reportSpaceSelfTest(spaceId, failed, clock.instant());
    }

    @Override
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public void restore(boolean manuallyDisabled, java.util.Set<Component> failures) {
        failed.clear();
        failed.addAll(failures);
        enabled = !manuallyDisabled && failures.isEmpty();
    }

    public boolean isEnabled() {
        return enabled;
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new IllegalStateException("Space camera and sensor are disabled: " + spaceId);
        }
    }
}
