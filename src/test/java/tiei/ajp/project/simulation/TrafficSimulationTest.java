/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import org.junit.jupiter.api.Test;
import tiei.ajp.project.model.EntryQueueRequest;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.repository.InMemoryParkingSessionRepository;
import tiei.ajp.project.service.ParkingService;
import tiei.ajp.project.utils.ParkingLayoutLoader;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class TrafficSimulationTest {
    private static final Instant START = Instant.parse("2027-01-28T00:00:00Z");

    @Test
    void bundledTrafficCompletesAndReplaysWithTheSameSeed() throws IOException {
        ParkingLayout layout = ParkingLayoutLoader.loadDefault();
        var settings = TrafficSettings.loadDefault();
        var first = parking(layout);
        var second = parking(layout);

        assertTrue(new TrafficSimulation(layout, first, START, settings).runToEnd());
        assertTrue(new TrafficSimulation(layout, second, START, settings).runToEnd());
        List<EntryQueueRequest> scans = first.entryQueueRequests();
        List<EntryQueueRequest> replayScans = second.entryQueueRequests();
        assertEquals(5, scans.size());
        assertEquals(scans.size(), replayScans.size());
        for (int index = 0; index < scans.size(); index++) {
            var scan = scans.get(index);
            var replay = replayScans.get(index);
            var visit = first.findSession(scan.sessionId());
            var replayedVisit = second.findSession(replay.sessionId());
            assertEquals(scan.gateCode(), replay.gateCode());
            assertEquals(scan.requestedAt(), replay.requestedAt());
            assertEquals(scan.request().destinationHallCode(), replay.request().destinationHallCode());
            assertEquals(visit.spaceId(), replayedVisit.spaceId());
            assertEquals(visit.exitedAt(), replayedVisit.exitedAt());
            assertEquals(ParkingSession.Status.EXITED, visit.status());
            assertEquals(scan.request().intendedStay(), replay.request().intendedStay());
            assertEquals(scan.request().intendedStay(), visit.billableDuration());
            assertTrue(visit.settledCharge().penalties().isEmpty());
            long hours = (visit.billableDuration().toMinutes() + 59) / 60;
            assertEquals(BigDecimal.valueOf(2 * hours).setScale(2), visit.settledCharge().electronicPaymentAtExit());
        }
        assertTrue(first.zoneOccupancy().stream().allMatch(zone -> zone.occupiedSpaces() == 0));
    }

    @Test
    void pacedPlaybackUsesTheSameSimulationTimestampsAsFastForward() throws InterruptedException {
        ParkingLayout layout = ParkingSimulationTest.singleSpaceLayout();
        Properties properties = shortTraffic();
        properties.setProperty("timeScale", "1000000");
        properties.setProperty("traffic.vehicleCount", "1");
        TrafficSettings settings = TrafficSettings.from(properties);
        ParkingService fast = parking(layout);
        ParkingService paced = parking(layout);

        assertTrue(new TrafficSimulation(layout, fast, START, settings).runToEnd());
        assertTrue(new TrafficSimulation(layout, paced, START, settings).runAtConfiguredSpeed());
        ParkingSession expected = fast.parkingSessions().getFirst();
        ParkingSession actual = paced.parkingSessions().getFirst();
        assertEquals(expected.exitedAt(), actual.exitedAt());
        assertEquals(expected.billableDuration(), actual.billableDuration());
    }

    @Test
    void generatedVehiclesWaitAcrossGatesAndAutomaticallyEnterInScanOrder() {
        ParkingLayout layout = ParkingSimulationTest.singleSpaceLayout();
        var parking = parking(layout);
        var traffic = new TrafficSimulation(layout, parking, START, TrafficSettings.from(shortTraffic()));

        assertTrue(traffic.runToEnd());
        var scans = parking.entryQueueRequests();
        assertEquals(5, scans.size());
        assertEquals(2, scans.stream().map(EntryQueueRequest::gateCode).distinct().count());
        assertEquals(START, scans.getFirst().requestedAt());
        assertEquals(START, scans.getFirst().assignedAt());
        for (int index = 1; index < scans.size(); index++) {
            var previous = scans.get(index - 1);
            var waiting = scans.get(index);
            var departed = parking.findSession(previous.sessionId());
            var admitted = parking.findSession(waiting.sessionId());
            assertTrue(waiting.assignedAt().isAfter(waiting.requestedAt()));
            assertEquals(departed.leftSpaceAt(), waiting.assignedAt());
            assertEquals(waiting.assignedAt(), admitted.enteredAt());
            assertEquals(ParkingSession.Status.EXITED, admitted.status());
            assertEquals(waiting.request().intendedStay(), admitted.billableDuration());
            assertEquals(new BigDecimal("2.00"), admitted.settledCharge().electronicPaymentAtExit());
        }
    }

    @Test
    void blockedTrafficStopsUntilADeviceAllowsAllocationAgain() {
        ParkingLayout layout = ParkingSimulationTest.singleSpaceLayout();
        var parking = parking(layout);
        var traffic = new TrafficSimulation(layout, parking, START, TrafficSettings.from(shortTraffic()));
        traffic.devices().setSpaceEnabled(1, false);

        assertFalse(traffic.runToEnd());
        assertEquals(5, parking.entryQueueRequests().size());
        assertTrue(parking.entryQueueRequests().stream().allMatch(EntryQueueRequest::waiting));
        assertTrue(parking.parkingSessions().isEmpty());

        traffic.devices().setSpaceEnabled(1, true);
        assertTrue(traffic.runToEnd());
        assertEquals(5, parking.parkingSessions().size());
        assertTrue(parking.parkingSessions().stream().allMatch(visit -> visit.status() == ParkingSession.Status.EXITED));
    }

    @Test
    void changingTheScenarioRunsDifferentTrafficAtTheMainConfigurationSpeed() {
        Properties main = TrafficSettings.readBundledProperties();
        assertEquals(5, TrafficSettings.fromScenario(main, TrafficSettings.class::getResourceAsStream).vehicleCount);
        main.setProperty("timeScale", "120");
        main.setProperty("scenario", "traffic/alternate.properties");
        TrafficSettings settings = TrafficSettings.fromScenario(main, resource -> {
            assertEquals("/traffic/alternate.properties", resource);
            return new ByteArrayInputStream("""
                    traffic.vehicleCount=2
                    traffic.randomSeed=9
                    traffic.arrivalGap.minSeconds=2
                    traffic.arrivalGap.maxSeconds=2
                    traffic.stay.minMinutes=3
                    traffic.stay.maxMinutes=3
                    traffic.travelSeconds=60
                    """.getBytes(StandardCharsets.UTF_8));
        });

        assertEquals(120, settings.timeScale);
        ParkingLayout layout = ParkingSimulationTest.singleSpaceLayout();
        ParkingService parking = parking(layout);
        assertTrue(new TrafficSimulation(layout, parking, START, settings).runToEnd());
        List<EntryQueueRequest> scans = parking.entryQueueRequests();
        assertEquals(2, scans.size());
        assertEquals(START.plusSeconds(2), scans.getLast().requestedAt());
        assertEquals(3, parking.findSession(scans.getLast().sessionId()).billableDuration().toMinutes());
    }

    @Test
    void reportsTheMissingScenarioPath() {
        Properties main = TrafficSettings.readBundledProperties();
        main.setProperty("scenario", "traffic/missing.properties");
        var error = assertThrows(UncheckedIOException.class,
                () -> TrafficSettings.fromScenario(main, TrafficSettings.class::getResourceAsStream));
        assertTrue(error.getMessage().contains("/traffic/missing.properties"));
    }

    @Test
    void rejectsInvalidTrafficParameters() {
        Properties settings = shortTraffic();
        settings.setProperty("traffic.arrivalGap.maxSeconds", "0");
        var error = assertThrows(IllegalArgumentException.class, () -> TrafficSettings.from(settings));
        assertTrue(error.getMessage().contains("traffic.arrivalGap.maxSeconds"));

        settings.setProperty("traffic.arrivalGap.minSeconds", "10");
        settings.setProperty("traffic.arrivalGap.maxSeconds", "9");
        assertThrows(IllegalArgumentException.class, () -> TrafficSettings.from(settings));
    }

    private static ParkingService parking(ParkingLayout layout) {
        return new ParkingService(layout, new InMemoryParkingSessionRepository());
    }

    private static Properties shortTraffic() {
        Properties settings = new Properties();
        settings.setProperty("timeScale", "60");
        settings.setProperty("traffic.vehicleCount", "5");
        settings.setProperty("traffic.randomSeed", "42");
        settings.setProperty("traffic.arrivalGap.minSeconds", "1");
        settings.setProperty("traffic.arrivalGap.maxSeconds", "3");
        settings.setProperty("traffic.stay.minMinutes", "1");
        settings.setProperty("traffic.stay.maxMinutes", "2");
        settings.setProperty("traffic.travelSeconds", "60");
        return settings;
    }
}
