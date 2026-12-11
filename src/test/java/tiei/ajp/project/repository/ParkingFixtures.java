/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.repository;

import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.service.ParkingService;
import tiei.ajp.project.utils.ParkingPricingLoader;

import java.time.Duration;
import java.util.List;

/**
 * Supplies isolated repositories for domain tests.
 */
public class ParkingFixtures {
    public static ParkingService parking(ParkingLayout layout, ParkingSessionRepository sessions) {
        return new ParkingService(layout, sessions, new InMemorySecurityIncidentRepository(), List.of(),
                Duration.ofMinutes(3), ParkingPricingLoader.loadDefault());
    }

    public static ParkingService parking(List<ParkingSpace> spaces, ParkingSessionRepository sessions) {
        return new ParkingService(spaces, sessions, new InMemorySecurityIncidentRepository(), List.of(),
                Duration.ofMinutes(3));
    }
}
