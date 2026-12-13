/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tiei.ajp.project.model.PatrolAlert;
import tiei.ajp.project.simulation.TrafficConfiguration;
import tiei.ajp.project.simulation.TrafficSettings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Exercises MySQL persistence and recovery using isolated schemas and separate JVM processes.
 */
public class MySqlTrafficRecoveryTest {
    private static final String MYSQL = "jdbc:mysql://127.0.0.1:3306/";
    private static final String OPTIONS = "?allowPublicKeyRetrieval=true&connectTimeout=3000&socketTimeout=15000";
    private static final List<String> SEED_SCRIPTS =
            List.of("schema.sql", "parking_layout_12000.sql", "airlines_flights.sql", "patrol_officers.sql");

    @TempDir
    Path logs;

    @Test
    void resumesSameRunAfterJvmIsKilled() throws Exception {
        runRecovery(Boolean.getBoolean("parking.test.full"), false, false);
    }

    @Test
    void resumesWithTheConfiguredAdmissionLimit() throws Exception {
        runRecovery(false, true, false);
    }

    @Test
    void restoresRepeatVisitsAndReportsOneMonthlyPaymentPerVehicle() throws Exception {
        runRecovery(false, false, true);
    }

    @Test
    void savesAPatrolReportDuringPlaybackAndRestoresItOnReopen() throws Exception {
        String schema = "spmss_recovery_" + UUID.randomUUID().toString().replace("-", "");
        String password = mysqlRootPassword();
        try (var admin = DriverManager.getConnection(MYSQL + OPTIONS + "&allowMultiQueries=true", "root", password);
             var setup = admin.createStatement()) {
            setup.execute("CREATE DATABASE " + schema);
            try {
                seed(setup, schema);
                setup.execute("DROP TABLE " + schema + ".alert_patrol_reports");
                Path workerLog = logs.resolve("patrol.log");
                Process worker = startWorker(MYSQL + schema + OPTIONS, password, workerLog, PatrolWorker.class);
                try {
                    assertTrue(worker.waitFor(35, TimeUnit.SECONDS), () -> readLog(workerLog));
                    assertEquals(0, worker.exitValue(), () -> readLog(workerLog));
                } finally {
                    stop(worker);
                }
                assertEquals(1, scalar(setup, "SELECT COUNT(*) FROM " + schema + ".alert_patrol_reports"));
            } finally {
                setup.execute("DROP DATABASE " + schema);
            }
        }
    }

    /**
     * Interrupts a run after MySQL commits progress, resumes it in a fresh JVM and verifies the final database state.
     *
     * @param full whether to run the 40,000-visit scenario
     * @param custom whether to enable the on-site limit override
     * @param repeats whether to exercise repeat visits and linked billing
     * @throws Exception if database setup, simulation execution or JVM recovery fails
     */
    private void runRecovery(boolean full, boolean custom, boolean repeats) throws Exception {
        String scenario = full || repeats ? "full-capacity" : "short";
        int expected = full ? 40_000 : repeats ? 1_000 : 5;
        String schema = "spmss_recovery_" + UUID.randomUUID().toString().replace("-", "");
        String password = mysqlRootPassword();

        try (var admin = DriverManager.getConnection(MYSQL + OPTIONS + "&allowMultiQueries=true", "root", password);
             var setup = admin.createStatement()) {
            setup.execute("CREATE DATABASE " + schema);
            try {
                seed(setup, schema);
                String url = MYSQL + schema + OPTIONS;
                try (var reader = DriverManager.getConnection(url, "root", password);
                     var query = reader.createStatement()) {
                    Path interruptedLog = logs.resolve("interrupted.log");
                    int vehicleOverride = repeats ? expected : 0;
                    Process interrupted = startWorker(url, password, scenario, 0, custom, vehicleOverride, interruptedLog);
                    long run;
                    try {
                        run = awaitProgress(query, interrupted, full ? 2_500 : 1, custom, repeats, interruptedLog);
                        interrupted.destroyForcibly();
                        assertTrue(interrupted.waitFor(15, TimeUnit.SECONDS), "Simulation JVM did not exit");
                    } finally {
                        stop(interrupted);
                    }
                    var committed = progress(query);
                    assertEquals(run, committed.runId());
                    assertEquals("RUNNING", committed.status());
                    assertTrue(committed.generated() > 0 && committed.generated() <= expected);
                    if (!custom) assertTrue(committed.generated() < expected);
                    assertEquals(committed.generated(), count(query, "entry_requests", run, "1=1"));
                    assertTrue(count(query, "simulation_events", run, "event_status='PENDING'") > 0);

                    Path resumedLog = logs.resolve("resumed.log");
                    Process resumed = startWorker(url, password, scenario, run, custom, vehicleOverride, resumedLog);
                    try {
                        assertTrue(resumed.waitFor(full ? 600 : 60, TimeUnit.SECONDS),
                                () -> "Resume timed out: " + readLog(resumedLog));
                        assertEquals(0, resumed.exitValue(), () -> readLog(resumedLog));
                    } finally {
                        stop(resumed);
                    }

                    assertEquals(new Progress(run, expected, "COMPLETED"), progress(query));
                    assertEquals(expected, count(query, "entry_requests", run, "1=1"));
                    assertEquals(expected - (full || repeats ? 2 : 0), scalar(query,
                            "SELECT COUNT(DISTINCT license_plate) FROM entry_requests WHERE run_id=" + run));
                    assertEquals(expected, count(query, "parking_sessions", run, "session_status='EXITED'"));
                    assertEquals(expected, count(query, "parking_charges", run, "1=1"));
                    assertEquals(0, count(query, "simulation_events", run, "event_status='PENDING'"));
                    if (custom) {
                        assertEquals(1, scalar(query, """
                                WITH events AS (
                                    SELECT entered_at AS at_time, 1 AS change_count FROM parking_sessions
                                    UNION ALL SELECT exited_at, -1 FROM parking_sessions
                                ), grouped AS (
                                    SELECT at_time, SUM(change_count) AS net FROM events GROUP BY at_time
                                ), totals AS (
                                    SELECT SUM(net) OVER (ORDER BY at_time) AS on_site FROM grouped
                                )
                                SELECT MAX(on_site) FROM totals
                                """));
                    }
                }
            } finally {
                setup.execute("DROP DATABASE " + schema);
            }
        }
    }

    private static void seed(Statement setup, String schema) throws Exception {
        for (String filename : SEED_SCRIPTS) {
            if (filename.equals("parking_layout_12000.sql")) {
                // The MySQL airport lock uses the airport ID across schemas on the same server.
                long airport = ThreadLocalRandom.current().nextLong(1_000_000, 1_000_000_000_000L);
                setup.execute("ALTER TABLE " + schema + ".airports AUTO_INCREMENT=" + airport);
            }
            try (var input = MySqlTrafficRecoveryTest.class.getResourceAsStream("/db/" + filename)) {
                assertNotNull(input, filename);
                String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("spmss_server", schema);
                setup.execute(sql);
                while (setup.getMoreResults() || setup.getUpdateCount() != -1) {
                    // Drain each script before executing the next.
                }
            }
        }
    }

    private static String mysqlRootPassword() throws IOException {
        String override = System.getenv("PARKING_TEST_DB_PASSWORD");
        if (override != null) return override;
        var config = new Properties();
        try (var input = MySqlTrafficRecoveryTest.class.getResourceAsStream("/database-test.properties")) {
            assertNotNull(input, "Missing database-test.properties");
            config.load(new java.io.InputStreamReader(input, StandardCharsets.UTF_8));
        }
        return config.getProperty("jdbc.rootPassword");
    }

    private static Process startWorker(String url, String password, String scenario, long run, boolean custom,
                                       int vehicleOverride, Path log) throws IOException {
        return startWorker(url, password, log, SimulationWorker.class, scenario, Long.toString(run),
                Boolean.toString(custom), Integer.toString(vehicleOverride));
    }

    private static Process startWorker(String url, String password, Path log, Class<?> worker, String... args) throws IOException {
        var java = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java");
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        var command = new java.util.ArrayList<>(List.of(java.toString(), "-Xmx1000m", "-cp", classpath, worker.getName()));
        command.addAll(List.of(args));
        var builder = new ProcessBuilder(command);
        builder.environment().put("PARKING_JDBC_URL", url);
        builder.environment().put("PARKING_DB_USER", "root");
        builder.environment().put("PARKING_DB_PASSWORD", password);
        builder.environment().put("PARKING_AIRPORT_CODE", "SIM-AIRPORT-01");
        return builder.redirectErrorStream(true).redirectOutput(log.toFile()).start();
    }

    private static long awaitProgress(Statement query, Process worker, int minimum, boolean custom, boolean repeats, Path log) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
        while (worker.isAlive() && System.nanoTime() < until) {
            var progress = progress(query);
            if (progress != null && progress.generated() >= minimum
                    && (!repeats || count(query, "simulation_runs", progress.runId(),
                            "JSON_CONTAINS_PATH(random_state_json,'one','$.repeatVehicles.\"transport-commercial-large-vehicle\"')") == 1)
                    && (!custom || count(query, "parking_sessions", progress.runId(), "entered_at IS NOT NULL AND exited_at IS NULL") == 1
                    && count(query, "entry_requests", progress.runId(), "request_status IN ('WAITING','ASSIGNED')") > 0)) {
                return progress.runId();
            }
            Thread.sleep(25);
        }
        return fail("Simulation did not commit expected progress: " + readLog(log));
    }

    private record Progress(long runId, int generated, String status) {
    }

    private static Progress progress(Statement query) throws Exception {
        try (var row = query.executeQuery("SELECT run_id, generated_vehicle_count, run_status FROM simulation_runs")) {
            if (!row.next()) return null;
            var progress = new Progress(row.getLong(1), row.getInt(2), row.getString(3));
            assertFalse(row.next(), "Expected only one simulation run");
            return progress;
        }
    }

    private static int count(Statement query, String table, long run, String filter) throws Exception {
        return scalar(query, "SELECT COUNT(*) FROM " + table + " WHERE run_id=" + run + " AND " + filter);
    }

    private static int scalar(Statement query, String sql) throws Exception {
        try (var row = query.executeQuery(sql)) {
            assertTrue(row.next());
            return row.getInt(1);
        }
    }

    private static String readLog(Path log) {
        try {
            return Files.readString(log);
        } catch (IOException error) {
            return error.toString();
        }
    }

    private static void stop(Process worker) throws InterruptedException {
        if (worker.isAlive()) {
            worker.destroyForcibly();
            assertTrue(worker.waitFor(15, TimeUnit.SECONDS), "Simulation JVM did not exit");
        }
    }

    /**
     * Runs a patrol follow-up in a child JVM and verifies the committed report after reopening the console.
     */
    public static class PatrolWorker {
        public static void main(String[] args) throws Exception {
            var desk = ParkingDesk.load();
            long run;
            long officer;
            try (var database = desk.database) {
                var properties = new Properties();
                properties.setProperty("scenario", "traffic/short.properties");
                properties.setProperty("timeScale", "3600");
                var settings = TrafficSettings.fromScenario(properties, TrafficSettings.class::getResourceAsStream);
                var prepared = desk.trafficRuns.prepare(false, () -> settings);
                desk.trafficRuns.start(prepared);
                run = database.runId();
                officer = desk.service.defaultPatrolOfficerId();
                var playback = new FutureTask<>(() -> {
                    try {
                        return desk.trafficRuns.play(prepared);
                    } catch (InterruptedException stopped) {
                        return false;
                    }
                });
                Thread.startVirtualThread(playback);
                try {
                    var alert = awaitEntryTimeout(desk, playback);
                    desk.trafficRuns.submitPatrolAction(run, at ->
                            desk.service.reportPatrolFollowUp(alert.key(), officer, "Vehicle located", at))
                            .get(10, TimeUnit.SECONDS);
                } finally {
                    prepared.simulation().requestStop();
                    assertFalse(playback.get(10, TimeUnit.SECONDS));
                }
            }
            var restored = ParkingDesk.load();
            try (var database = restored.database) {
                assertEquals(run, database.runId());
                var report = restored.service.patrolAlerts().stream().map(PatrolAlert::report)
                        .filter(java.util.Objects::nonNull).findFirst().orElseThrow();
                assertEquals(officer, report.officerId());
                assertEquals("Vehicle located", report.notes());
            }
        }

        private static PatrolAlert awaitEntryTimeout(ParkingDesk desk, FutureTask<Boolean> playback) throws InterruptedException {
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
            while (!playback.isDone() && System.nanoTime() < until) {
                var alert = desk.service.patrolAlerts().stream()
                        .filter(item -> item.key().type() == PatrolAlert.Type.ENTRY_TRAVEL_TIMEOUT).findFirst();
                if (alert.isPresent()) return alert.get();
                Thread.sleep(25);
            }
            return fail("No entry travel timeout was detected during playback");
        }
    }

    /**
     * Starts or resumes one simulation in a separate process so the test can simulate abrupt JVM termination.
     */
    public static class SimulationWorker {
        public static void main(String[] args) throws Exception {
            var desk = ParkingDesk.load();
            try (var database = desk.database) {
                long expectedRun = Long.parseLong(args[1]);
                boolean custom = Boolean.parseBoolean(args[2]);
                int vehicleOverride = Integer.parseInt(args[3]);
                var saved = desk.savedRun();
                TrafficSettings settings;
                if (expectedRun == 0) {
                    assertNull(saved);
                    var properties = new Properties();
                    properties.setProperty("scenario", "traffic/" + args[0] + ".properties");
                    properties.setProperty("timeScale", args[0].equals("short") ? "10" : "3600");
                    settings = TrafficSettings.fromScenario(properties, TrafficSettings.class::getResourceAsStream);
                } else {
                    assertNotNull(saved);
                    assertEquals(expectedRun, saved.id());
                    settings = TrafficSettings.fromSnapshot(saved.config());
                }
                TrafficSettings selected = settings;
                if (custom && expectedRun == 0) {
                    var base = settings.configurationFor(database.layout());
                    selected = settings.withConfiguration(new TrafficConfiguration(60, base.vehicles(), base.randomSeed(),
                            base.travelSeconds(), 1, 1, 0, 1, Map.of(), base.profiles()));
                } else if (vehicleOverride > 0 && expectedRun == 0) {
                    var base = settings.configurationFor(database.layout());
                    selected = settings.withConfiguration(new TrafficConfiguration(base.timeScale(), vehicleOverride, base.randomSeed(),
                            base.travelSeconds(), base.minimumArrivalGap(), base.maximumArrivalGap(),
                            base.arrivalWindowSeconds(), base.maxOnSite(), base.zonePercentages(), base.profiles()));
                }
                TrafficSettings nextRunSettings = selected;
                var prepared = desk.trafficRuns.prepare(false, () -> nextRunSettings);
                assertEquals(custom, prepared.simulation().limitsOnSiteTraffic());
                desk.trafficRuns.start(prepared);
                if (expectedRun == 0) desk.trafficRuns.play(prepared);
                else {
                    assertTrue(prepared.simulation().runToEnd());
                    desk.trafficRuns.finish();
                    var reports = desk.reports;
                    var reportRun = reports.runs().getFirst();
                    assertEquals(expectedRun, reportRun.id());
                    assertEquals(database.timetable().firstFlightDay(), reportRun.start());
                    var window = ReportPeriod.RUN.window(reportRun.start().atZone(UiText.ZONE).toLocalDate(),
                            0, reportRun.start(), reportRun.at());
                    var report = reports.finance(reportRun, window.interval(), null);
                    assertFalse(report.payments().isEmpty());
                    assertTrue(report.outstanding().isEmpty());
                    var exit = reports.finance(reportRun, window.interval(), "EXIT_PAYMENT");
                    assertEquals(report.payments().stream().filter(payment -> payment.type().equals("EXIT_PAYMENT"))
                            .map(payment -> payment.id()).toList(),
                            exit.payments().stream().map(payment -> payment.id()).toList());
                    if (args[0].equals("full-capacity")) verifyRepeatReports(reports, reportRun, report);
                }
            }
        }

        private static void verifyRepeatReports(tiei.ajp.project.application.ParkingReportingService reports,
                                                tiei.ajp.project.repository.ReportingStore.ReportRun run,
                                                tiei.ajp.project.application.FinanceReport finance) {
            var plates = reports.repeatVisitPlates(run);
            assertEquals(2, plates.size());
            for (String plate : plates) {
                var history = reports.vehicleHistory(run, plate);
                assertEquals(2, history.visits().size());
                var first = history.visits().getFirst();
                var second = history.visits().getLast();
                assertNotNull(first.userId());
                assertEquals(first.userId(), second.userId());
                assertFalse(first.exitedAt().isAfter(second.enteredAt()));
                assertEquals(1, history.monthlyPayments().size(), plate);
                var payment = history.monthlyPayments().getFirst();
                assertNotNull(payment.paidAt());
                if (plate.startsWith("FULL-APT-")) {
                    assertEquals("EMPLOYEE_MONTHLY_DEBIT", payment.type());
                    assertEquals(payment.id(), first.billId());
                    assertEquals(payment.id(), second.billId());
                    assertEquals(0, payment.amount().compareTo(first.parkingFee().add(second.parkingFee())));
                } else {
                    assertTrue(plate.startsWith("FULL-OPS-"));
                    assertEquals("TRANSPORT_PASS_PURCHASE", payment.type());
                    assertEquals(1, finance.payments().stream()
                            .filter(row -> payment.type().equals(row.type()) && plate.equals(row.plate())).count());
                }
            }
        }
    }
}
