/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import tiei.ajp.project.device.DeviceAlert;
import tiei.ajp.project.device.SpaceDevice;
import tiei.ajp.project.model.EntryQueueRequest;
import tiei.ajp.project.model.ParkingCharge;

/**
 * Device operations used by scheduled vehicle events.
 */
public interface TrafficDevices {
    Entrance entrance(String gate);

    Exit exit(String gate);

    ParkingSpot space(long spaceId);

    void configureScenario(TrafficScenario scenario);

    void resetForRun(Instant start);

    void clearRun();

    void setSpaceEnabled(long spaceId, boolean enabled);

    void setSpacesEnabled(List<Long> spaces, boolean enabled, Instant at);

    void checkDeadlines();

    void checkDeadlines(Instant at);

    List<DeviceAlert> alerts();

    void withParkingState(Runnable work);

    public interface Entrance {
        EntryQueueRequest scan(String plate, double length, double width, double height, EntryTerminalInput input);

        String authorizedPlate();

        void cross(String plate);
    }

    public interface Exit {
        long scan(String plate);

        ParkingCharge charge();

        void payByBankCard(BigDecimal amount);

        void settleWithoutElectronicPayment();

        void cross(String plate);
    }

    public interface ParkingSpot {
        boolean isEnabled();

        void vehicleArrives(String plate);

        void vehicleDeparts(String plate);

        void fail(SpaceDevice.Component component);

        void repair(SpaceDevice.Component component);
    }
}
