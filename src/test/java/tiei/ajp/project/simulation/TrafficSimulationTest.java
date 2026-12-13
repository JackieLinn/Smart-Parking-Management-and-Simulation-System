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
import tiei.ajp.project.model.ParkingPricing;
import tiei.ajp.project.model.ParkingPenalty;
import tiei.ajp.project.model.PatrolOfficer;
import tiei.ajp.project.model.UserType;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.repository.InMemoryParkingSessionRepository;
import tiei.ajp.project.repository.InMemorySecurityIncidentRepository;
import tiei.ajp.project.service.ParkingService;
import tiei.ajp.project.utils.ParkingLayoutLoader;
import tiei.ajp.project.utils.ParkingPricingLoader;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs traffic scenarios through the event scheduler and verifies timing, allocation and billing outcomes.
 */
public class TrafficSimulationTest {
    private static final Instant START = Instant.parse("2027-01-28T00:00:00Z");

    @Test
    void showcaseTrafficCompletesAndReplaysWithTheSameSeed() throws IOException {
        ParkingLayout layout = ParkingLayoutLoader.loadDefault();
        var settings = settingsForScenario("traffic/short.properties", 60);
        var first = parking(layout);
        var second = parking(layout);
        var firstTraffic = new TrafficSimulation(layout, first, START, settings);
        var secondTraffic = new TrafficSimulation(layout, second, START, settings);

        assertTrue(firstTraffic.runToEnd());
        assertTrue(secondTraffic.runToEnd());
        List<EntryQueueRequest> scans = first.entryQueueRequests();
        List<EntryQueueRequest> replayScans = second.entryQueueRequests();
        assertEquals(5, scans.size());
        assertEquals(scans.size(), replayScans.size());
        assertTrue(scans.getFirst().assignedAt().isAfter(scans.getFirst().requestedAt()));
        assertTrue(!scans.getFirst().assignedAt().isBefore(START.plusSeconds(120)));
        assertEquals(java.util.EnumSet.allOf(UserType.class), first.parkingSessions().stream()
                .map(ParkingSession::userType).collect(java.util.stream.Collectors.toSet()));
        assertEquals(java.util.EnumSet.allOf(VehicleType.class), first.parkingSessions().stream()
                .map(session -> session.request().vehicleType()).collect(java.util.stream.Collectors.toSet()));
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
            if (visit.userType() == UserType.TRANSPORT_OPERATOR) {
                assertTrue(visit.billableDuration().compareTo(scan.request().intendedStay()) > 0);
                assertEquals(1, visit.settledCharge().penalties().size());
            } else if (scan.request().licensePlate().startsWith("SIM-OCC")) {
                assertTrue(visit.settledCharge().penalties().stream().anyMatch(penalty ->
                        penalty.type() == tiei.ajp.project.model.ParkingPenalty.Type.WRONG_PARKING));
            } else {
                assertEquals(scan.request().intendedStay(), visit.billableDuration());
                assertTrue(visit.settledCharge().penalties().isEmpty());
            }
            assertSettlementByUserType(visit);
        }
        assertEquals(1, first.transportPassPayments().size());
        assertEquals(new BigDecimal("500.00"), first.transportPassPayments().getFirst().amount());
        assertTrue(first.parkingSessions().stream().anyMatch(session -> session.request().needsCharging()));
        assertTrue(first.parkingSessions().stream().anyMatch(session -> session.request().needsAccessibleSpace()
                && session.request().hasAccessiblePermit()));
        assertEquals("H4", first.parkingSessions().stream().filter(session -> session.userType() == UserType.AIRPORT_EMPLOYEE)
                .findFirst().orElseThrow().request().destinationHallCode());
        ParkingSession airportEmployee = first.parkingSessions().stream()
                .filter(session -> session.userType() == UserType.AIRPORT_EMPLOYEE).findFirst().orElseThrow();
        assertEquals("AX101", airportEmployee.request().departingFlightNumber());
        assertEquals(START.plusSeconds(1800), airportEmployee.request().departingFlightAt());
        assertEquals("H3", first.parkingSessions().stream().filter(session -> session.userType() == UserType.AIRLINE_STAFF)
                .findFirst().orElseThrow().request().destinationHallCode());
        assertEquals("AX", first.parkingSessions().stream().filter(session -> session.userType() == UserType.AIRLINE_STAFF)
                .findFirst().orElseThrow().request().airlineCode());
        assertEquals("H6", first.parkingSessions().stream().filter(session -> session.userType() == UserType.TRANSPORT_OPERATOR)
                .findFirst().orElseThrow().request().destinationHallCode());
        ParkingSession transportOperator = first.parkingSessions().stream()
                .filter(session -> session.userType() == UserType.TRANSPORT_OPERATOR).findFirst().orElseThrow();
        assertEquals("AX202", transportOperator.request().arrivingFlightNumber());
        assertEquals("G", transportOperator.exitGateCode().substring(0, 1));
        assertEquals("BANK_CARD", transportOperator.paymentMethod());
        assertEquals("AUTOMATIC_DEBIT", first.parkingSessions().stream()
                .filter(session -> session.userType() == UserType.SUBSCRIBER).findFirst().orElseThrow().paymentMethod());
        assertEquals(1, first.securityIncidents().size());
        assertTrue(first.securityIncidents().getFirst().fine() != null);
        var anomalyTypes = first.parkingSessions().stream().flatMap(session ->
                        session.settledCharge().penalties().stream())
                .map(ParkingPenalty::type).collect(java.util.stream.Collectors.toSet());
        assertTrue(anomalyTypes.contains(ParkingPenalty.Type.UNAUTHORIZED_ACCESSIBLE_SPACE_USE));
        assertTrue(firstTraffic.devices().alerts().stream().anyMatch(alert ->
                alert.type() == tiei.ajp.project.device.DeviceAlert.Type.ENTRY_TRAVEL_TIMEOUT));
        assertTrue(firstTraffic.devices().alerts().stream().anyMatch(alert ->
                alert.type() == tiei.ajp.project.device.DeviceAlert.Type.EXIT_TRAVEL_TIMEOUT));
        assertTrue(firstTraffic.devices().alerts().stream().anyMatch(alert ->
                alert.type() == tiei.ajp.project.device.DeviceAlert.Type.DEVICE_FAULT
                        && alert.resolvedAt() != null));
        assertTrue(first.zoneOccupancy().stream().allMatch(zone -> zone.occupiedSpaces() == 0));
    }

    @Test
    void fullCapacityScenarioRunsQueuesThresholdsLongTermParkingAndMonthlyBilling() throws IOException {
        ParkingLayout layout = ParkingLayoutLoader.loadDefault();
        TrafficSettings settings = settingsForScenario("traffic/full-capacity.properties", 1000000);
        ParkingService parking = parking(layout, settings.patrolOfficerCount());

        var fullRun = new TrafficSimulation(layout, parking, START, settings);
        assertTrue(fullRun.runToEnd());

        assertEquals(4000, parking.entryQueueRequests().size());
        assertEquals(4000, parking.parkingSessions().size());
        assertTrue(parking.parkingSessions().stream().allMatch(session ->
                session.status() == ParkingSession.Status.EXITED));
        assertTrue(parking.parkingSessions().stream().allMatch(session ->
                session.exitGateCode() != null && session.paymentMethod() != null));
        assertTrue(parking.entryQueueRequests().stream().anyMatch(entry ->
                entry.assignedAt().isAfter(entry.requestedAt())));
        Instant cutoff = START.plus(Duration.ofDays(7));
        List<EntryQueueRequest> requests = parking.entryQueueRequests();
        assertTrue(requests.stream().allMatch(entry -> !entry.requestedAt().isBefore(START)
                && entry.requestedAt().isBefore(cutoff)));
        assertTrue(requests.stream().noneMatch(EntryQueueRequest::waiting));
        assertEquals(7, parking.entryQueueRequests().stream()
                .map(entry -> Duration.between(START, entry.requestedAt()).toDays())
                .distinct().count(), "arrivals should continue throughout all seven days");
        List<ParkingSession> visits = parking.parkingSessions();
        assertEquals(7, visits.stream().map(ParkingSession::exitedAt).filter(at -> at.isBefore(cutoff))
                .map(at -> Duration.between(START, at).toDays()).distinct().count(),
                "vehicles should exit on each of the seven days");
        assertTrue(visits.stream().anyMatch(visit -> visit.exitedAt().isAfter(cutoff)),
                "some vehicles should still be completing their visits at the end of the arrival window");
        assertTrue(visits.stream().noneMatch(visit -> visit.exitedAt().isAfter(cutoff.plus(Duration.ofHours(24)))),
                "all vehicles should finish their visits within 24 hours of the cutoff");
        assertTrue(parking.zoneOccupancy().stream().allMatch(zone -> zone.occupiedSpaces() == 0));
        assertTrue(requests.stream().filter(entry -> entry.request().departingFlightNumber() != null)
                .allMatch(entry -> !entry.request().departingFlightAt().isBefore(entry.requestedAt())),
                "departure times should refer to the next flight at the entrance scan");
        assertTrue(parking.parkingSessions().stream()
                        .filter(session -> session.plate().startsWith("FULL-MED"))
                        .map(session -> session.request().destinationHallCode())
                        .collect(java.util.stream.Collectors.toSet()).containsAll(List.of("H1", "H3", "H5")),
                "the three arrival waves should direct general trips to their configured halls");
        assertTrue(parking.parkingSessions().stream().filter(session -> session.plate().startsWith("FULL-SHORT"))
                        .anyMatch(session -> session.billableDuration().compareTo(Duration.ofHours(1)) < 0),
                "short-stay occasional users should demonstrate visits shorter than one hour");
        int allocationPauseEpisodes = fullRun.allocationPauseEpisodesByZone().values().stream()
                .mapToInt(Integer::intValue).sum();
        assertTrue(allocationPauseEpisodes >= 1,
                "the seven-day traffic should trigger allocation pauses: "
                        + fullRun.allocationPauseEpisodesByZone());
        assertTrue(parking.zoneAllocationPauses().stream().anyMatch(alert -> !alert.active()),
                "the 90 percent pause should remain in the history after it clears");
        assertTrue(parking.entryQueueRequests().stream()
                        .filter(entry -> "H6".equals(entry.request().destinationHallCode()))
                        .map(entry -> layout.positionOf(parking.findSession(entry.sessionId()).spaceId()).zoneCode())
                        .anyMatch(zone -> !zone.equals("C")),
                "vehicles headed for the saturated C zone should be redirected into another zone");
        assertTrue(parking.zoneOccupancyAlerts().stream().map(alert -> alert.zoneCode()).distinct().count() >= 2);
        assertTrue(parking.zoneOccupancyAlerts().stream().allMatch(alert ->
                alert.occupiedSpaces() * 100 >= alert.capacity() * 80));
        assertTrue(parking.parkingSessions().stream().anyMatch(session ->
                layout.spaces().stream().filter(space -> space.id() == session.spaceId())
                        .anyMatch(space -> space.category() == tiei.ajp.project.model.SpaceCategory.LONG_TERM)));
        for (long userId : List.of(1002L, 1003L)) {
            var employeeSessions = parking.parkingSessions().stream()
                    .filter(session -> session.userId() != null && session.userId() == userId)
                    .toList();
            assertFalse(employeeSessions.isEmpty());
            var months = employeeSessions.stream().map(session ->
                            java.time.YearMonth.from(session.exitedAt().atZone(java.time.ZoneId.of("Asia/Shanghai"))))
                    .distinct().toList();
            assertTrue(months.stream().allMatch(month -> parking.monthlyBill(userId, month).debitedAt() != null));
        }
        assertTrue(parking.transportPassPayments().size() > 0);
        assertEquals(3998, visits.stream().map(ParkingSession::plate).distinct().count());
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var baseline = mapper.readTree(settings.snapshot(START, 4000));
        ((com.fasterxml.jackson.databind.node.ObjectNode) baseline.get("settings")).remove("traffic.repeatVisitProfiles");
        var originalParking = parking(layout, settings.patrolOfficerCount());
        var original = new TrafficSimulation(layout, originalParking, START, TrafficSettings.fromSnapshot(baseline.toString()));
        assertTrue(original.runToEnd());
        assertEquals(originalParking.zoneOccupancyAlerts(), parking.zoneOccupancyAlerts());
        assertEquals(originalParking.zoneAllocationPauses(), parking.zoneAllocationPauses());
        assertEquals(original.peakOccupiedByZone(), fullRun.peakOccupiedByZone());
    }

    @Test
    void sevenDayArrivalPlanScalesWithTheConfiguredVehicleCount() {
        TrafficSettings settings = settingsForScenario("traffic/full-capacity.properties", 60);
        assertEquals(4000, settings.vehicleCountFor(1200));
        assertEquals(40000, settings.vehicleCountFor(12000));
        TrafficScenario.ArrivalPlan scaled = settings.scenario.arrivalPlan().scaledTo(settings.vehicleCountFor(12000));

        assertEquals(11000, scaled.baselineVehicleCount());
        assertEquals(List.of(15500, 10500, 3000), scaled.waves().stream()
                .map(TrafficScenario.ArrivalWave::vehicleCount).toList());
        assertEquals(List.of("H1", "H3", "H5"), scaled.waves().stream()
                .map(TrafficScenario.ArrivalWave::hallCode).toList());
    }

    private static void assertSettlementByUserType(ParkingSession session) {
        var charge = session.settledCharge();
        switch (session.userType()) {
            case OCCASIONAL -> assertEquals(charge.baseParkingFee(), charge.parkingFee());
            case SUBSCRIBER -> {
                assertEquals(ParkingPricing.Settlement.AUTOMATIC_DEBIT_PER_VISIT, charge.settlement());
                assertEquals(charge.parkingFee(), charge.automaticDebitAtExit());
            }
            case AIRPORT_EMPLOYEE -> {
                assertEquals(ParkingPricing.Settlement.MONTHLY_AUTOMATIC_DEBIT, charge.settlement());
                assertEquals(charge.parkingFee(), charge.monthlyParkingFee());
                assertEquals(charge.baseParkingFee(), charge.parkingFee());
            }
            case AIRLINE_STAFF -> {
                assertEquals(ParkingPricing.Settlement.MONTHLY_AUTOMATIC_DEBIT, charge.settlement());
                assertEquals(charge.baseParkingFee().divide(BigDecimal.valueOf(2)), charge.parkingFee());
            }
            case TRANSPORT_OPERATOR -> {
                assertEquals(ParkingPricing.Settlement.MONTHLY_PASS, charge.settlement());
                assertTrue(charge.electronicPaymentAtExit().signum() > 0);
                assertEquals(tiei.ajp.project.model.ParkingPenalty.Type.DECLARED_STAY_OVERRUN,
                        charge.penalties().getFirst().type());
            }
        }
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
    void pacedPlaybackSkipsTheIdleWaitAfterClearanceAndKeepsTheBillingDate() throws IOException {
        var layout = ParkingLayoutLoader.loadDefault();
        var settings = settingsForScenario("traffic/short.properties", 40_000);
        var start = Instant.parse("2027-01-31T16:00:00Z");
        var expectedBillingTime = Instant.parse("2027-02-28T16:00:00Z");
        var reference = parking(layout, settings.patrolOfficerCount());
        var paced = parking(layout, settings.patrolOfficerCount());
        assertTrue(new TrafficSimulation(layout, reference, start, settings).runToEnd());

        var simulation = new TrafficSimulation(layout, paced, start, settings);
        assertTrue(assertTimeoutPreemptively(Duration.ofSeconds(10), simulation::runAtConfiguredSpeed));
        assertEquals(expectedBillingTime, simulation.currentTime());
        assertEquals(reference.parkingSessions().stream().map(ParkingSession::exitedAt).toList(),
                paced.parkingSessions().stream().map(ParkingSession::exitedAt).toList());
        var month = YearMonth.of(2027, 2);
        for (long user : List.of(1002L, 1003L)) {
            var bill = paced.monthlyBill(user, month);
            assertEquals(expectedBillingTime, bill.debitedAt());
            assertEquals(reference.monthlyBill(user, month).total(), bill.total());
        }
    }

    @Test
    void playbackClockAdvancesWhileTheNextParkingEventIsStillPending() throws InterruptedException {
        ParkingLayout layout = ParkingSimulationTest.singleSpaceLayout();
        Properties properties = shortTraffic();
        properties.setProperty("traffic.vehicleCount", "1");
        properties.setProperty("traffic.travelSeconds", "600");
        ParkingService service = parking(layout);
        TrafficSimulation traffic = new TrafficSimulation(layout, service, START, TrafficSettings.from(properties));
        FutureTask<Boolean> run = new FutureTask<>(traffic::runAtConfiguredSpeed);
        Thread worker = Thread.startVirtualThread(run);
        try {
            Instant nextParking = START.plusSeconds(600);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!nextParking.equals(traffic.nextEventTime()) && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertEquals(nextParking, traffic.nextEventTime());
            Instant displayed = traffic.playbackTime();
            Thread.sleep(50);
            assertTrue(traffic.playbackTime().isAfter(displayed));
            assertTrue(traffic.playbackTime().isBefore(nextParking));
            assertEquals(START, traffic.currentTime());
            assertEquals(ParkingSession.Status.ENTERED, service.parkingSessions().getFirst().status());
        } finally {
            run.cancel(true);
            worker.join();
        }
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
        Properties main = new Properties();
        main.setProperty("scenario", "traffic/short.properties");
        main.setProperty("timeScale", "60");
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
        Properties main = new Properties();
        main.setProperty("timeScale", "60");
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

    @Test
    void appliedSettingsSurviveTheSnapshotAndControlNewArrivals() throws IOException {
        var layout = ParkingLayoutLoader.loadDefault();
        var defaults = TrafficSettings.from(shortTraffic());
        var base = defaults.configurationFor(layout);
        var targetZone = layout.zones().getLast();
        var percentages = new java.util.LinkedHashMap<String, Integer>();
        layout.zones().forEach(zone -> percentages.put(zone.code(), zone == targetZone ? 100 : 0));
        var profile = new TrafficConfiguration.Profile(3, 3, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        var options = new TrafficConfiguration(120, 3, base.randomSeed(), 45, 2, 2, 0, 1,
                percentages, List.of(profile));
        var settings = defaults.withConfiguration(options);
        var restored = TrafficSettings.fromSnapshot(settings.snapshot(START, 3));
        assertEquals(options, restored.configurationFor(layout));
        assertEquals(base, defaults.configurationFor(layout));
        var parking = parking(layout);
        assertTrue(new TrafficSimulation(layout, parking, START, restored).runToEnd());
        var visits = parking.parkingSessions().stream().sorted(java.util.Comparator.comparing(ParkingSession::enteredAt)).toList();
        assertEquals(3, visits.size());
        assertEquals(START.plusSeconds(2), parking.entryQueueRequests().get(1).requestedAt());
        for (int i = 0; i < visits.size(); i++) {
            var visit = visits.get(i);
            assertTrue(targetZone.hallCodes().contains(visit.request().destinationHallCode()));
            assertEquals(Duration.ofMinutes(3), visit.billableDuration());
            assertEquals(Duration.ofSeconds(45), Duration.between(visit.enteredAt(), visit.parkedAt()));
            if (i > 0) assertFalse(visit.enteredAt().isBefore(visits.get(i - 1).exitedAt()));
        }
        assertThrows(IllegalArgumentException.class, () -> new TrafficConfiguration(120, 3, base.randomSeed(),
                45, 2, 2, 0, 1, Map.of(targetZone.code(), 99), List.of(profile)));
    }

    private static ParkingService parking(ParkingLayout layout) {
        return parking(layout, 1);
    }

    private static TrafficSettings settingsForScenario(String scenario, int timeScale) {
        Properties main = new Properties();
        main.setProperty("scenario", scenario);
        main.setProperty("timeScale", Integer.toString(timeScale));
        return TrafficSettings.fromScenario(main, TrafficSettings.class::getResourceAsStream);
    }

    private static ParkingService parking(ParkingLayout layout, int patrolOfficerCount) {
        return new ParkingService(layout, new InMemoryParkingSessionRepository(),
                new InMemorySecurityIncidentRepository(), java.util.stream.LongStream.rangeClosed(1, patrolOfficerCount)
                .mapToObj(id -> new PatrolOfficer(id, "P%02d".formatted(id), "Demo patrol " + id)).toList(),
                java.time.Duration.ofMinutes(3), ParkingPricingLoader.loadDefault());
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
