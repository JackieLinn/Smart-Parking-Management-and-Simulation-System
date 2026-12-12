/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.repository;

import tiei.ajp.project.device.DeviceAlert;
import tiei.ajp.project.model.*;
import tiei.ajp.project.utils.Jdbc;
import tiei.ajp.project.utils.Jdbc.Key;
import tiei.ajp.project.utils.ParkingLayoutLoader;
import tiei.ajp.project.utils.ParkingPricingLoader;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;

/**
 * Owns the JDBC connection and the database identifiers used by one parking console.
 */
public class ParkingDatabase implements AutoCloseable {
    private final Jdbc jdbc;
    private final ParkingSql sql;
    private final long airport;
    private final String layoutJson;
    private String pricingJson;
    private final ParkingLayout layout;
    private final ZoneId zone;
    private final Map<String, Long> halls;
    private final Map<String, Long> zones;
    private final Map<String, Long> gates;
    private final Map<String, Long> airlines;
    private final Map<Long, Long> spaces;
    private final Map<Long, Long> localSpaces = new HashMap<>();
    private final Set<Long> closedSpaces = new HashSet<>();
    private final Map<Long, String> zoneCodes = new HashMap<>();
    private final List<PatrolOfficer> officers;
    private final List<Flight> flights;
    private final Map<LocalDate, List<Flight>> flightsByDay = new HashMap<>();
    private final Map<String, Long> flightIds = new HashMap<>();
    private final Map<Long, Object> requests = new HashMap<>();
    private final Map<Long, Key> requestKeys = new HashMap<>();
    private final Map<Long, Key> sessionKeys = new HashMap<>();
    private final Map<Long, Key> accountKeys = new HashMap<>();
    private final Map<Long, ParkingSession> visits = new LinkedHashMap<>();
    private final Map<String, ParkingSession> activePlates = new LinkedHashMap<>();
    private final Map<Long, SecurityIncident> incidents = new LinkedHashMap<>();
    private final Map<Long, Object> incidentIds = new HashMap<>();
    private final Map<DeviceAlert, Object> deviceAlerts = new IdentityHashMap<>();
    private final Map<String, Object> zoneAlerts = new HashMap<>();
    private final Map<String, Object> registered = new HashMap<>();
    private final Map<String, Long> accounts = new HashMap<>();
    private String currency;
    private List<ParkingSession> visitSnapshot = List.of();
    private List<SecurityIncident> incidentSnapshot = List.of();
    private volatile long run;
    private long historyCacheRun;
    private List<ParkingSession> historyCache = List.of();
    private long nextIncident = 1;
    // Keep live console IDs increasing and separate from IDs loaded on resume.
    private long nextLiveId = 1L << 62;

    private ParkingDatabase(Jdbc jdbc, String airportCode) throws IOException {
        this.jdbc = jdbc;
        sql = jdbc.repository(ParkingSql.class);
        var airportInfo = sql.airport(airportCode, row -> List.of(row.getLong("airport_id"),
                row.getString("time_zone"), row.getString("layout_config")));
        if (airportInfo.isEmpty())
            throw new IllegalStateException("Airport layout is missing in MySQL: " + airportCode);
        airport = (Long) airportInfo.getFirst().get(0);
        if (sql.lockAirport("spmss-airport-" + airport, row -> row.getInt(1)).getFirst() != 1) {
            throw new IllegalStateException("Another parking console is already connected to this airport");
        }
        zone = ZoneId.of((String) airportInfo.getFirst().get(1));
        layoutJson = (String) airportInfo.getFirst().get(2);
        layout = ParkingLayoutLoader.loadJson(layoutJson, "airports.layout_config");
        try (var input = ParkingDatabase.class.getResourceAsStream("/data/parking-pricing.json")) {
            pricingJson = new String(Objects.requireNonNull(input).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        currency = new com.fasterxml.jackson.databind.ObjectMapper().readTree(pricingJson).path("currency").asText();
        halls = ids(sql.halls(airport, ParkingDatabase::id));
        zones = ids(sql.zones(airport, ParkingDatabase::id));
        zones.forEach((code, id) -> zoneCodes.put(id, code));
        gates = ids(sql.gates(airport, ParkingDatabase::id));
        airlines = ids(sql.airlines(airport, ParkingDatabase::id));
        Map<String, Long> inventory = new HashMap<>();
        Set<String> closed = new HashSet<>();
        sql.spaces(airport, row -> {
            String code = row.getString("code");
            inventory.put(code, row.getLong("id"));
            if (!row.getBoolean("is_operational")) closed.add(code);
            return code;
        });
        spaces = new HashMap<>();
        for (var space : layout.spaces()) {
            Long databaseId = inventory.get(space.code());
            if (databaseId == null) throw new IllegalStateException("Missing database space " + space.code());
            spaces.put(space.id(), databaseId);
            localSpaces.put(databaseId, space.id());
            if (closed.contains(space.code())) closedSpaces.add(space.id());
        }
        officers = List.copyOf(sql.officers(airport, row -> new PatrolOfficer(row.getLong(1), row.getString(2),
                row.getString(3))));
        flights = List.copyOf(sql.flights(airport, row -> new Flight(row.getLong("flight_id"),
                row.getString("flight_number"), row.getString("flight_direction"),
                row.getObject("service_date", LocalDate.class), Jdbc.instant(row, "scheduled_at"),
                row.getString("hall_code"), row.getString("airline_code"))));
        for (Flight flight : flights) {
            flightsByDay.computeIfAbsent(flight.day(), ignored -> new ArrayList<>()).add(flight);
            flightIds.put(flight.day() + ":" + flight.direction() + ":" + flight.number(), flight.id());
        }
        if (flights.isEmpty() || officers.isEmpty()) {
            throw new IllegalStateException("Import flights and patrol officers before starting the console");
        }
    }

    public static ParkingDatabase open() throws IOException {
        Properties config = new Properties();
        Path compose = Path.of("compose.yaml");
        if (Files.isRegularFile(compose)) {
            for (String line : Files.readAllLines(compose)) {
                String value = line.strip();
                if (!value.startsWith("- 'MYSQL_") || !value.endsWith("'")) continue;
                String[] entry = value.substring(3, value.length() - 1).split("=", 2);
                if (entry.length == 2) config.setProperty(entry[0], entry[1]);
            }
        }
        String url = setting("PARKING_JDBC_URL", "jdbc:mysql://127.0.0.1:3306/"
                + config.getProperty("MYSQL_DATABASE", "spmss_server")
                + "?connectTimeout=3000&socketTimeout=15000&sslMode=PREFERRED&allowPublicKeyRetrieval=true");
        String user = setting("PARKING_DB_USER", config.getProperty("MYSQL_USER", "myuser"));
        String password = setting("PARKING_DB_PASSWORD", config.getProperty("MYSQL_PASSWORD", ""));
        Jdbc jdbc = new Jdbc(url, user, password, true);
        try {
            return new ParkingDatabase(jdbc, setting("PARKING_AIRPORT_CODE", "SIM-AIRPORT-01"));
        } catch (IOException | RuntimeException error) {
            jdbc.close();
            throw error;
        }
    }

    private static String setting(String name, String fallback) {
        return System.getenv().getOrDefault(name, fallback);
    }

    public ParkingLayout layout() {
        return layout;
    }

    public List<PatrolOfficer> officers() {
        return officers;
    }

    public ZoneId timeZone() {
        return zone;
    }

    public ParkingPricing pricing() throws IOException {
        return ParkingPricingLoader.load(new java.io.ByteArrayInputStream(
                pricingJson.getBytes(java.nio.charset.StandardCharsets.UTF_8)), "stored parking pricing");
    }

    public Set<Long> closedSpaces() {
        return Set.copyOf(closedSpaces);
    }

    public boolean isClosed(long space) {
        return closedSpaces.contains(space);
    }

    public Instant firstFlightDay() {
        LocalDate first = flights.stream().map(Flight::day).min(LocalDate::compareTo).orElseThrow();
        return first.atStartOfDay(zone).toInstant();
    }

    public Instant latestHistoryTime() {
        var times = sql.latestHistoryTime(airport, row -> Jdbc.instant(row, "simulation_time"));
        return times.isEmpty() ? null : times.getFirst();
    }

    public void manualArrival(Instant at) {
        sql.manualArrival(run, at);
    }

    public void manualProgress(Instant at) {
        sql.manualProgress(run, at);
    }

    /**
     * Resolves simulated flight trips against the imported timetable.
     */
    public Flight flight(String number, String direction, String airline, Instant at) {
        var day = at.atZone(zone).toLocalDate();
        var daily = flightsByDay.getOrDefault(day, List.of());
        for (Flight flight : daily) {
            if (flight.number().equals(number) && flight.direction().equals(direction)) return flight;
        }
        Flight best = null;
        long difference = Long.MAX_VALUE;
        for (Flight flight : daily) {
            if (direction != null && !flight.direction().equals(direction)) continue;
            if (airline != null && !flight.airline().equals(airline)) continue;
            long seconds = Math.abs(Duration.between(at, flight.at()).getSeconds());
            if (seconds < difference) {
                best = flight;
                difference = seconds;
            }
        }
        if (best == null) throw new IllegalArgumentException("No matching MySQL flight on " + day);
        return best;
    }

    public static class Flight {
        private final long id;
        private final String number;
        private final String direction;
        private final LocalDate day;
        private final Instant at;
        private final String hall;
        private final String airline;

        Flight(long id, String number, String direction, LocalDate day, Instant at, String hall, String airline) {
            this.id = id;
            this.number = number;
            this.direction = direction;
            this.day = day;
            this.at = at;
            this.hall = hall;
            this.airline = airline;
        }

        public long id() {
            return id;
        }

        public String number() {
            return number;
        }

        public String direction() {
            return direction;
        }

        public LocalDate day() {
            return day;
        }

        public Instant at() {
            return at;
        }

        public String hall() {
            return hall;
        }

        public String airline() {
            return airline;
        }
    }

    public <T> T transaction(Supplier<T> action) {
        return jdbc.transaction(action);
    }

    public boolean inTransaction() {
        return jdbc.inTransaction();
    }

    public Jdbc.WriteBatch recordWrites(Runnable action) {
        return jdbc.recordWrites(action);
    }

    public void writeBatches(List<Jdbc.WriteBatch> batches) {
        jdbc.writeBatches(batches);
    }

    private long liveId(Key key, Map<Long, Key> keys) {
        if (!jdbc.recordingWrites()) return key.value();
        long id = nextLiveId++;
        keys.put(id, key);
        return id;
    }

    private static Object databaseId(Long id, Map<Long, Key> keys) {
        if (id == null) return null;
        var key = keys.get(id);
        return key == null ? id : key;
    }

    public void begin(String name, Instant at, int scale, int count, long seed, String config) {
        run = sql.simulationRuns(values("airport_id", airport, "run_name", name, "run_status", "RUNNING",
                "scenario_name", name, "scenario_config", config, "pricing_config", pricingJson,
                "random_seed", seed, "generator_version", "jdbc-1", "time_scale", scale,
                "started_at", Instant.now(), "simulation_time", at, "expected_vehicle_count", count,
                "layout_fingerprint", sha256(layoutJson)));
        requests.clear();
        requestKeys.clear();
        sessionKeys.clear();
        accountKeys.clear();
        registered.clear();
        accounts.clear();
        zoneAlerts.clear();
        deviceAlerts.clear();
        visits.clear();
        activePlates.clear();
        incidents.clear();
        incidentIds.clear();
        visitSnapshot = List.of();
        incidentSnapshot = List.of();
        nextIncident = 1;
    }

    public long runId() {
        return run;
    }

    public void cancelUnfinishedRun(long runId) {
        if (runId != run || sql.cancelRun(runId, airport) != 1) {
            throw new IllegalStateException("This simulation is no longer available to restart");
        }
    }

    public void finishManualRun() {
        if (run != 0) sql.finishManualRun(run);
    }

    public Run resume() {
        var runs = sql.latestRun(airport, row -> new Run(row.getLong("run_id"), row.getString("scenario_name"),
                Jdbc.instant(row, "simulation_time"), row.getString("layout_fingerprint"),
                row.getString("scenario_config"), row.getString("random_state_json"), row.getString("pricing_config")));
        if (runs.isEmpty()) return null;
        Run current = runs.getFirst();
        if (!current.layoutHash().equals(sha256(layoutJson))) {
            throw new IllegalStateException("The database layout has changed since run " + current.id() + " started");
        }
        run = current.id();
        pricingJson = current.pricing();
        try {
            currency = new com.fasterxml.jackson.databind.ObjectMapper().readTree(pricingJson).path("currency").asText();
        } catch (IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
        loadVisits(run).forEach(visit -> {
            visits.put(visit.id(), visit);
            if (visit.status() != ParkingSession.Status.EXITED) activePlates.put(visit.plate(), visit);
        });
        visitSnapshot = null;
        loadIncidents();
        return current;
    }

    public static class Run {
        private final long id;
        private final String name;
        private final Instant at;
        private final String layoutHash;
        private final String config;
        private final String progress;
        private final String pricing;

        Run(long id, String name, Instant at, String layoutHash, String config, String progress, String pricing) {
            this.id = id;
            this.name = name;
            this.at = at;
            this.layoutHash = layoutHash;
            this.config = config;
            this.progress = progress;
            this.pricing = pricing;
        }

        public long id() {
            return id;
        }

        public String name() {
            return name;
        }

        public Instant at() {
            return at;
        }

        String layoutHash() {
            return layoutHash;
        }

        public String config() {
            return config;
        }

        public String progress() {
            return progress;
        }

        String pricing() {
            return pricing;
        }
    }

    private List<EntryQueueRequest> loadRequests(long runId, boolean restore) {
        return sql.runRequests(runId, row -> {
            var request = new ParkingRequest(row.getString("license_plate"), VehicleType.valueOf(row.getString("vehicle_type")),
                    Duration.ofSeconds(row.getLong("intended_stay_seconds")), row.getBoolean("needs_charging"),
                    row.getBoolean("needs_accessible_space"), row.getBoolean("accessible_permit_verified"),
                    row.getString("hall_code"), row.getString("departing_flight_number_input"),
                    row.getString("arriving_flight_number_input"), row.getString("airline_code_input"),
                    Jdbc.instant(row, "departing_flight_at"), row.getBoolean("is_arrival_flight_trip"));
            Long userId = row.getObject("user_id", Long.class);
            Long session = row.getObject("session_id", Long.class);
            long id = row.getLong("entry_request_id");
            var user = userId == null ? null : new ParkingUser(userId, row.getString("display_name"),
                    UserType.valueOf(row.getString("user_type_snapshot")), row.getString("credential_code_snapshot"));
            if (restore) {
                Long vehicle = row.getObject("vehicle_id", Long.class);
                if (vehicle != null) registered.put(request.licensePlate(), vehicle);
                if (session != null) requests.put(session, id);
            }
            return new EntryQueueRequest(id, request, user, row.getString("gate_code"), Jdbc.instant(row, "requested_at"),
                    session == null ? EntryQueueRequest.Status.WAITING : EntryQueueRequest.Status.ASSIGNED,
                    session, Jdbc.instant(row, "assigned_at"));
        });
    }

    public List<EntryQueueRequest> restoreRequests() {
        return loadRequests(run, true);
    }

    private ParkingPenalty loadPenalty(ResultSet row) throws SQLException {
        return new ParkingPenalty(ParkingPenalty.Type.valueOf(row.getString("penalty_type")), row.getBigDecimal("amount"),
                Jdbc.instant(row, "issued_at"), localSpace(row.getObject("space_id", Long.class)),
                row.getObject("officer_id", Long.class));
    }

    private List<ParkingSession> loadVisits(long runId) {
        Map<Long, EntryQueueRequest> entryBySession = new HashMap<>();
        for (var entry : loadRequests(runId, runId == run)) {
            if (entry.sessionId() != null) entryBySession.put(entry.sessionId(), entry);
        }
        Map<Long, List<ParkingPenalty>> penalties = new HashMap<>();
        Map<Long, ParkingPenalty> accessible = new HashMap<>();
        Map<Long, ParkingPenalty> overstays = new HashMap<>();
        sql.runPenalties(runId, row -> {
            var penalty = loadPenalty(row);
            long session = row.getLong("session_id");
            penalties.computeIfAbsent(session, ignored -> new ArrayList<>()).add(penalty);
            if (penalty.type() == ParkingPenalty.Type.UNAUTHORIZED_ACCESSIBLE_SPACE_USE) {
                accessible.put(row.getLong("occupancy_id"), penalty);
            } else if (penalty.type() == ParkingPenalty.Type.DECLARED_STAY_OVERRUN) {
                overstays.put(session, penalty);
            }
            return session;
        });
        Map<Long, List<SpaceOccupancy>> occupancies = new HashMap<>();
        sql.runOccupancies(runId, row -> {
            var occupancy = SpaceOccupancy.restore(localSpace(row.getLong("space_id")), Jdbc.instant(row, "parked_at"),
                    Jdbc.instant(row, "left_at"), row.getBoolean("correctly_parked"),
                    accessible.get(row.getLong("occupancy_id")));
            occupancies.computeIfAbsent(row.getLong("session_id"), ignored -> new ArrayList<>()).add(occupancy);
            return occupancy;
        });
        Map<Long, ParkingCharge> charges = new HashMap<>();
        sql.runCharges(runId, row -> {
            long session = row.getLong("session_id");
            var charge = new ParkingCharge(Currency.getInstance(row.getString("currency_code")),
                    Duration.ofSeconds(row.getLong("billable_duration_seconds")), row.getBigDecimal("base_parking_amount"),
                    row.getBigDecimal("parking_amount"), ParkingPricing.Settlement.valueOf(row.getString("settlement_type")),
                    penalties.getOrDefault(session, List.of()));
            charges.put(session, charge);
            return charge;
        });
        return sql.runVisits(runId, row -> {
            long id = row.getLong("session_id");
            var entry = Objects.requireNonNull(entryBySession.get(id), "Visit has no entrance request");
            var visit = new ParkingSession(id, localSpace(row.getLong("assigned_space_id")), Jdbc.instant(row, "reserved_at"),
                    entry.user(), entry.request());
            visit.restoreState(ParkingSession.Status.valueOf(row.getString("session_status")),
                    row.getBoolean("assigned_space_released"), Jdbc.instant(row, "entered_at"),
                    Jdbc.instant(row, "arrived_at_exit"), row.getString("exit_code"), Jdbc.instant(row, "paid_at"),
                    row.getString("payment_method"), Jdbc.instant(row, "exited_at"),
                    occupancies.getOrDefault(id, List.of()), charges.get(id), overstays.get(id));
            return visit;
        });
    }

    public List<ParkingSession> history() {
        if (run != 0) return List.copyOf(visits.values());
        var latest = sql.latestHistoryRun(airport, row -> row.getLong(1));
        return latest.isEmpty() ? List.of() : loadVisits(latest.getFirst());
    }

    public List<ParkingSession> history(long runId) {
        if (runId == run) return List.copyOf(visits.values());
        if (historyCacheRun != runId) {
            historyCache = List.copyOf(loadVisits(runId));
            historyCacheRun = runId;
        }
        return historyCache;
    }

    public List<ReportRun> reportRuns() {
        return sql.reportRuns(airport, row -> {
            String start = row.getString("scenario_start");
            Instant end = Jdbc.instant(row, "simulation_time");
            Instant first = Jdbc.instant(row, "first_request");
            return new ReportRun(row.getLong("run_id"), row.getString("run_name"), end,
                    start == null ? Objects.requireNonNullElse(first, end) : Instant.parse(start));
        });
    }

    public record ReportPayment(long id, String type, String method, BigDecimal amount,
                                String currency, Instant at, String plate) {}

    public record CurrencyTotal(String currency, BigDecimal amount) {}

    public record FinanceData(List<ReportPayment> payments, List<CurrencyTotal> outstanding) {}

    public FinanceData financeData(long run, Instant from, Instant until, String type) {
        return jdbc.transaction(() -> new FinanceData(
                sql.reportPayments(run, from, until, type, row -> new ReportPayment(row.getLong("payment_transaction_id"),
                        row.getString("transaction_type"), row.getString("payment_method"), row.getBigDecimal("amount"),
                        row.getString("currency_code"), Jdbc.instant(row, "completed_at"), row.getString("plate"))),
                sql.unpaidMonthlyTotals(run, row -> new CurrencyTotal(row.getString("currency_code"),
                        row.getBigDecimal("amount")))));
    }

    public static class ReportRun {
        private final long id;
        private final String name;
        private final Instant at;
        private final Instant start;

        ReportRun(long id, String name, Instant at, Instant start) {
            this.id = id;
            this.name = name;
            this.at = at;
            this.start = start;
        }

        public long id() {
            return id;
        }

        public String name() {
            return name;
        }

        public Instant at() {
            return at;
        }

        public Instant start() {
            return start;
        }

        @Override
        public String toString() {
            return "#" + id + " · " + name;
        }
    }

    private void loadIncidents() {
        Map<Long, List<PatrolMessage>> messages = new HashMap<>();
        sql.runPatrol(run, row -> {
            var message = new PatrolMessage(row.getLong("officer_id"),
                    PatrolMessage.Type.valueOf(row.getString("message_type")), row.getString("message_text"),
                    Jdbc.instant(row, "sent_at"));
            messages.computeIfAbsent(row.getLong("incident_id"), ignored -> new ArrayList<>()).add(message);
            return message;
        });
        Map<Long, Fine> fines = new HashMap<>();
        sql.runPenalties(run, row -> {
            Long id = row.getObject("incident_id", Long.class);
            if (id != null && "WRONG_PARKING".equals(row.getString("penalty_type"))) {
                fines.put(id, new Fine(id, Fine.Reason.valueOf(row.getString("fine_reason")),
                        row.getBigDecimal("amount"), Jdbc.instant(row, "issued_at")));
            }
            return id;
        });
        sql.runIncidents(run, row -> {
            long id = row.getLong("incident_id");
            var incident = new SecurityIncident(id, row.getLong("session_id"),
                    localSpace(row.getLong("assigned_space_id")), localSpace(row.getLong("last_observed_space_id")),
                    Jdbc.instant(row, "detected_at"));
            incident.restoreState(row.getObject("assigned_officer_id", Long.class), Jdbc.instant(row, "officer_assigned_at"),
                    Jdbc.instant(row, "patrol_completed_at"), Jdbc.instant(row, "move_deadline"), Jdbc.instant(row, "closed_at"),
                    row.getBoolean("corrected"), row.getBoolean("review_required"), row.getBoolean("reviewed"),
                    messages.getOrDefault(id, List.of()), fines.get(id));
            incidentIds.put(id, id);
            incidents.put(id, incident);
            nextIncident = Math.max(nextIncident, id + 1);
            return incident;
        });
        incidentSnapshot = null;
    }

    public List<TransportPassPayment> restorePasses() {
        return sql.runPasses(run, row -> new TransportPassPayment(row.getLong("user_id"), row.getString("license_plate"),
                YearMonth.from(row.getObject("billing_month", LocalDate.class)), row.getBigDecimal("amount"),
                Jdbc.instant(row, "paid_at")));
    }

    public List<MonthlyParkingBill> restoreBills() {
        return sql.runBills(run, row -> new MonthlyParkingBill(row.getLong("user_id"),
                YearMonth.from(row.getObject("billing_month", LocalDate.class)), List.of(), row.getBigDecimal("total_amount"),
                Jdbc.instant(row, "debited_at")));
    }

    public List<ZoneOccupancyAlert> restoreZoneAlerts(int threshold) {
        return sql.runAlerts(run, row -> {
            if (!"ZONE_OCCUPANCY".equals(row.getString("alert_type")) || row.getInt("threshold_percent") != threshold) {
                return null;
            }
            long id = row.getLong("zone_id");
            String code = zoneCodes.get(id);
            var alert = new ZoneOccupancyAlert(code, row.getInt("occupied_spaces"), row.getInt("zone_capacity"),
                    Jdbc.instant(row, "detected_at"), Jdbc.instant(row, "resolved_at"));
            if (alert.active()) zoneAlerts.put(code + threshold, row.getLong("parking_alert_id"));
            return alert;
        }).stream().filter(Objects::nonNull).toList();
    }

    public List<DeviceAlert> restoreDeviceAlerts() {
        return sql.runAlerts(run, row -> {
            var type = switch (row.getString("alert_type")) {
                case "DEVICE_FAULT" -> DeviceAlert.Type.DEVICE_FAULT;
                case "ENTRY_TRAVEL_TIMEOUT" -> DeviceAlert.Type.ENTRY_TRAVEL_TIMEOUT;
                case "EXIT_TRAVEL_TIMEOUT" -> DeviceAlert.Type.EXIT_TRAVEL_TIMEOUT;
                default -> null;
            };
            if (type == null) return null;
            String component = row.getString("device_component");
            var alert = new DeviceAlert(type, localSpace(row.getLong("space_id")), row.getObject("session_id", Long.class),
                    component == null ? null : tiei.ajp.project.device.SpaceDevice.Component.valueOf(component),
                    Jdbc.instant(row, "detected_at"));
            Instant resolved = Jdbc.instant(row, "resolved_at");
            if (resolved != null) alert.resolve(resolved);
            else deviceAlerts.put(alert, row.getLong("parking_alert_id"));
            return alert;
        }).stream().filter(Objects::nonNull).toList();
    }

    public List<SpaceState> restoreSpaces() {
        return sql.runSpaces(run, row -> new SpaceState(localSpace(row.getLong("space_id")),
                row.getBoolean("manually_disabled"), row.getBoolean("camera_failed"), row.getBoolean("sensor_failed")));
    }

    public static class SpaceState {
        private final long space;
        private final boolean manual;
        private final boolean camera;
        private final boolean sensor;

        SpaceState(long space, boolean manual, boolean camera, boolean sensor) {
            this.space = space;
            this.manual = manual;
            this.camera = camera;
            this.sensor = sensor;
        }

        public long space() {
            return space;
        }

        public boolean manual() {
            return manual;
        }

        public boolean camera() {
            return camera;
        }

        public boolean sensor() {
            return sensor;
        }
    }

    public void appendEvent(long sequence, String type, Instant at, String payload) {
        sql.simulationEvents(values("run_id", run, "event_sequence", sequence, "event_type", type,
                "scheduled_at", at, "event_status", "PENDING", "event_payload", payload));
    }

    public void appendInitialEvents(String events) {
        sql.initialEvents(run, events);
    }

    public void completeEvents(String sequences) {
        sql.completeEvents(run, sequences);
    }

    public long nextEvent() {
        return sql.maxEvent(run, row -> row.getLong("seq")).getFirst() + 1;
    }

    public void appendPatrolResponse(long sequence, Instant at, long incident) {
        sql.patrolResponse(values("run", run, "sequence", sequence, "at", at,
                "incident", incidentIds.getOrDefault(incident, incident)));
    }

    public List<Event> pendingEvents() {
        return sql.pendingEvents(run, row -> new Event(row.getLong("event_sequence"), row.getString("event_type"),
                Jdbc.instant(row, "scheduled_at"), row.getString("event_payload")));
    }

    public static class Event {
        private final long sequence;
        private final String type;
        private final Instant at;
        private final String payload;

        Event(long sequence, String type, Instant at, String payload) {
            this.sequence = sequence;
            this.type = type;
            this.at = at;
            this.payload = payload;
        }

        public long sequence() {
            return sequence;
        }

        public String type() {
            return type;
        }

        public Instant at() {
            return at;
        }

        public String payload() {
            return payload;
        }
    }

    public void checkpoint(long sequence, Instant at, String payload) {
        sql.simulationCheckpoints(values("run_id", run, "checkpoint_sequence", sequence,
                "last_completed_event_sequence", sequence, "simulation_time", at, "state_schema_version", 1,
                "state_payload", payload, "payload_sha256", sha256(payload)));
    }

    public void saveProgress(String state, Instant at, int generated) {
        sql.saveProgress(values("run", run, "state", state, "at", at, "generated", generated));
    }

    public void waitingPlan(long request, String payload) {
        sql.setWaitingPlan(databaseId(request, requestKeys), payload);
    }

    public List<String> waitingPlans() {
        return sql.waitingPlans(run, row -> row.getString(1));
    }

    private Long localSpace(Long databaseId) {
        return databaseId == null ? null : localSpaces.get(databaseId);
    }

    public void updateRun(String status, Instant at, int generated) {
        sql.runState(values("status", status, "at", at, "finished", status.equals("RUNNING") ? null : Instant.now(),
                "generated_vehicle_count", generated, "id", run));
    }


    public ParkingUser onboard(ParkingUser prototype, ParkingRequest request, double[] dimensions) {
        if (prototype == null) return null;
        String code = accountCode(prototype, request);
        Long id = accounts.get(code);
        if (id == null) {
            Long airline = prototype.type() == UserType.AIRLINE_STAFF ? airlines.get(request.airlineCode()) : null;
            var fields = values("airport_id", airport, "user_code", code, "display_name",
                    prototype.displayName() + " " + request.licensePlate(), "user_type", prototype.type(),
                    "airline_id", airline, "credential_code", code, "credential_type", switch (prototype.type()) {
                        case SUBSCRIBER -> "SUBSCRIPTION_CARD";
                        case TRANSPORT_OPERATOR -> "TRANSPORT_PASS";
                        default -> "BADGE";
                    });
            if (jdbc.recordingWrites()) {
                id = liveId(sql.parkingUsers(fields), accountKeys);
            } else {
                var existing = sql.account(airport, code, row -> row.getLong(1));
                id = existing.isEmpty() ? sql.parkingUsers(fields).value() : existing.getFirst();
            }
            accounts.put(code, id);
        }
        if (prototype.type() == UserType.TRANSPORT_OPERATOR || request.hasAccessiblePermit()) {
            Object account = databaseId(id, accountKeys);
            registered.computeIfAbsent(request.licensePlate(), plate -> {
                var fields = values("user_id", account, "license_plate", plate, "vehicle_type", request.vehicleType(),
                        "length_m", dimensions[0], "width_m", dimensions[1], "height_m", dimensions[2],
                        "accessible_permit_verified", request.hasAccessiblePermit());
                if (jdbc.recordingWrites()) return sql.registeredVehicles(fields);
                var existing = sql.vehicle(plate, row -> row.getLong(1));
                return existing.isEmpty() ? sql.registeredVehicles(fields).value()
                        : updateRegistration(existing.getFirst(), fields);
            });
        }
        return new ParkingUser(id, prototype.displayName(), prototype.type(),
                Objects.requireNonNullElse(prototype.credential(), code));
    }

    private long updateRegistration(long id, Map<String, Object> fields) {
        fields.put("id", id);
        sql.updateRegistration(fields);
        return id;
    }

    private String accountCode(ParkingUser user, ParkingRequest request) {
        return "R" + run + "-" + user.type().name() + "-" + request.licensePlate();
    }

    public long addRequest(ParkingRequest request, ParkingUser user, String gate, Instant at, double[] dimensions) {
        Long departure = flightId(request.departingFlightNumber(), "DEPARTURE", at);
        Long arrival = flightId(request.arrivingFlightNumber(), "ARRIVAL", at);
        var key = sql.entryRequests(values(
                "run_id", run, "gate_id", gates.get(gate), "request_status", "WAITING",
                "license_plate", request.licensePlate(), "user_id", user == null ? null : databaseId(user.id(), accountKeys),
                "user_type_snapshot", user == null ? UserType.OCCASIONAL : user.type(),
                "vehicle_id", registered.get(request.licensePlate()), "vehicle_type", request.vehicleType(),
                "vehicle_length_m", dimensions[0], "vehicle_width_m", dimensions[1], "vehicle_height_m", dimensions[2],
                "credential_code_snapshot", user == null ? null : user.credential(),
                "departing_flight_number_input", request.departingFlightNumber(),
                "arriving_flight_number_input", request.arrivingFlightNumber(), "airline_code_input", request.airlineCode(),
                "destination_hall_code_input", request.destinationHallCode(), "departing_flight_id", departure,
                "arriving_flight_id", arrival, "airline_id", airlines.get(request.airlineCode()),
                "requested_hall_id", halls.get(request.destinationHallCode()), "intended_stay_seconds", request.intendedStay().toSeconds(),
                "needs_charging", request.needsCharging(), "needs_accessible_space", request.needsAccessibleSpace(),
                "accessible_permit_verified", request.hasAccessiblePermit(), "departing_flight_at", request.departingFlightAt(),
                "is_arrival_flight_trip", request.arrivingFlight(), "requested_at", at, "assigned_at", null));
        return liveId(key, requestKeys);
    }

    private Long flightId(String number, String direction, Instant at) {
        if (number == null) return null;
        Long id = flightIds.get(at.atZone(zone).toLocalDate() + ":" + direction + ":" + number);
        return id == null ? flight(number, direction, null, at).id() : id;
    }

    public long addSession(long entry, String gate, ParkingRequest request, ParkingUser user, long space,
                           Instant requestedAt, Instant assignedAt) {
        Object entryKey = databaseId(entry, requestKeys);
        var key = sql.parkingSessions(values(
                "run_id", run, "entry_request_id", entryKey, "vehicle_id", registered.get(request.licensePlate()),
                "user_id", user == null ? null : databaseId(user.id(), accountKeys), "license_plate", request.licensePlate(),
                "user_type_snapshot", user == null ? UserType.OCCASIONAL : user.type(),
                "vehicle_type_snapshot", request.vehicleType(), "assigned_space_id", spaces.get(space),
                "resolved_hall_id", halls.get(request.destinationHallCode()),
                "departing_flight_id", flightId(request.departingFlightNumber(), "DEPARTURE", requestedAt),
                "arriving_flight_id", flightId(request.arrivingFlightNumber(), "ARRIVAL", requestedAt),
                "airline_id", airlines.get(request.airlineCode()), "intended_stay_seconds", request.intendedStay().toSeconds(),
                "needs_charging", request.needsCharging(), "needs_accessible_space", request.needsAccessibleSpace(),
                "accessible_permit_verified", request.hasAccessiblePermit(), "session_status", "RESERVED",
                "reserved_at", assignedAt, "assigned_at", assignedAt, "entry_gate_id", gates.get(gate)));
        long id = liveId(key, sessionKeys);
        sql.requestAssigned(values("id", entryKey, "assigned_at", assignedAt));
        requests.put(id, entryKey);
        return id;
    }

    public ParkingSessionRepository sessions() {
        return new ParkingSessionRepository() {
            @Override
            public long nextId() {
                throw new IllegalStateException("Use the generated MySQL visit ID");
            }

            @Override
            public void save(ParkingSession session) {
                if (visits.putIfAbsent(session.id(), session) == null) {
                    activePlates.put(session.plate(), session);
                    visitSnapshot = null;
                } else {
                    storeSession(session);
                    if (session.status() == ParkingSession.Status.EXITED) activePlates.remove(session.plate());
                }
            }

            @Override
            public Optional<ParkingSession> findById(long id) {
                return Optional.ofNullable(visits.get(id));
            }

            @Override
            public List<ParkingSession> findAll() {
                if (visitSnapshot == null) visitSnapshot = List.copyOf(visits.values());
                return visitSnapshot;
            }
        };
    }

    public ParkingSession activeVisit(String plate) {
        return activePlates.get(plate);
    }

    public List<ParkingSession> activeVisits() {
        return List.copyOf(activePlates.values());
    }

    private void storeSession(ParkingSession session) {
        Object id = databaseId(session.id(), sessionKeys);
        sql.sessionState(values("status", session.status(), "released", !session.holdsSpace(),
                "entered_at", session.enteredAt(), "arrived_at_exit", session.arrivedAtExit(),
                "exit_gate_id", gates.get(session.exitGateCode()), "paid_at", session.paidAt(),
                "payment_method", session.paymentMethod(), "exited_at", session.exitedAt(), "id", id));
        if (session.status() == ParkingSession.Status.ENTERED) {
            sql.requestEntered(values("id", requests.get(session.id()), "entered_at", session.enteredAt()));
        }
        var occupancies = session.occupancies();
        if (!occupancies.isEmpty()) {
            int sequence = occupancies.size();
            var occupancy = occupancies.getLast();
            sql.spaceOccupancies(values("run_id", run, "session_id", id, "space_id", spaces.get(occupancy.spaceId()),
                    "occupancy_sequence", sequence, "correctly_parked", occupancy.correctlyParked(),
                    "parked_at", occupancy.parkedAt(), "left_at", occupancy.leftAt()));
            if (occupancy.accessibleSpacePenalty() != null) {
                var occupancyId = sql.occupancy(id, sequence);
                storePenalty(id, null, occupancyId, occupancy.accessibleSpacePenalty(), "ACCESSIBILITY_CHECK");
            }
        }
        if (session.overstayPenalty() != null) {
            storePenalty(id, null, null, session.overstayPenalty(), "DECLARED_STAY_LIMIT_EXCEEDED");
            if (session.status() == ParkingSession.Status.LEFT_SPACE) {
                sql.resolveOverstay(run, id, session.leftSpaceAt());
            }
        }
        if (session.status() == ParkingSession.Status.PAID) storeCharge(session);
    }

    public SecurityIncidentRepository incidents() {
        return new SecurityIncidentRepository() {
            @Override
            public long nextId() {
                return nextIncident++;
            }

            @Override
            public void save(SecurityIncident incident) {
                storeIncident(incident);
            }

            @Override
            public List<SecurityIncident> findAll() {
                if (incidentSnapshot == null) incidentSnapshot = List.copyOf(incidents.values());
                return incidentSnapshot;
            }
        };
    }

    private void storeIncident(SecurityIncident incident) {
        Object id = incidentIds.computeIfAbsent(incident.id(), ignored -> sql.securityIncidents(values(
                "run_id", run, "session_id", databaseId(incident.sessionId(), sessionKeys), "incident_type", "WRONG_PARKING",
                "assigned_space_id", spaces.get(incident.assignedSpaceId()), "last_observed_space_id",
                spaces.get(incident.lastWrongSpaceId()), "incident_status", incident.status(),
                "detected_at", incident.detectedAt())));
        if (incidents.putIfAbsent(incident.id(), incident) == null) incidentSnapshot = null;
        var assignment = incident.assignment();
        sql.incidentState(values("id", id, "space", spaces.get(incident.lastWrongSpaceId()), "status", incident.status(),
                "officer", assignment == null ? null : assignment.officerId(),
                "assigned", assignment == null ? null : assignment.assignedAt(),
                "completed", assignment == null ? null : assignment.completedAt(),
                "deadline", incident.moveDeadline(), "notified", incident.messages().stream()
                        .filter(m -> m.type() == PatrolMessage.Type.DRIVER_NOTIFIED).map(PatrolMessage::sentAt)
                        .findFirst().orElse(null),
                "closed", incident.closedAt(), "corrected", incident.corrected(),
                "review", incident.status() == SecurityIncident.Status.REVIEW_REQUIRED, "reviewed", incident.reviewed()));
        for (var message : incident.messages()) {
            sql.patrolMessages(values("run_id", run, "incident_id", id, "officer_id", message.officerId(),
                    "message_type", message.type(), "message_text", message.text(), "sent_at", message.sentAt()));
        }
        var fine = incident.fine();
        if (fine == null) {
            if (incident.reviewed()) sql.waiveIncidentFine(values("id", id));
        } else {
            storePenalty(databaseId(incident.sessionId(), sessionKeys), id, null, new ParkingPenalty(ParkingPenalty.Type.WRONG_PARKING,
                    fine.amount(), fine.issuedAt(), incident.lastWrongSpaceId(),
                    assignment == null ? null : assignment.officerId()), fine.reason().name());
        }
    }

    private void storePenalty(Object session, Object incident, Object occupancy, ParkingPenalty penalty, String reason) {
        sql.parkingPenalties(values("run_id", run, "session_id", session, "incident_id", incident, "occupancy_id", occupancy,
                "space_id", spaces.get(penalty.spaceId()), "officer_id", penalty.officerId(), "penalty_type", penalty.type(),
                "fine_reason", reason, "amount", penalty.amount(), "currency_code", currency(), "issued_at", penalty.issuedAt()));
    }

    private void storeCharge(ParkingSession session) {
        var charge = session.settledCharge();
        Object id = databaseId(session.id(), sessionKeys);
        BigDecimal discount = BigDecimal.ZERO;
        if (charge.settlement() != ParkingPricing.Settlement.MONTHLY_PASS && charge.baseParkingFee().signum() > 0) {
            discount = charge.baseParkingFee().subtract(charge.parkingFee()).multiply(BigDecimal.valueOf(100))
                    .divide(charge.baseParkingFee(), 2, RoundingMode.HALF_UP);
        }
        sql.parkingCharges(values(
                "run_id", run, "session_id", id, "currency_code", charge.currency().getCurrencyCode(),
                "billable_duration_seconds", charge.duration().toSeconds(), "base_parking_amount", charge.baseParkingFee(),
                "discount_percent", discount, "parking_amount", charge.parkingFee(), "penalty_amount", charge.penaltyTotal(),
                "electronic_due_amount", charge.electronicPaymentAtExit(), "automatic_debit_amount", charge.automaticDebitAtExit(),
                "monthly_bill_amount", charge.monthlyParkingFee(), "settlement_type", charge.settlement(),
                "tariff_snapshot", pricingJson, "calculated_at", session.paidAt()));
        String method = switch (session.paymentMethod()) {
            case "BANK_CARD", "MOBILE", "SUBSCRIPTION_CARD" -> session.paymentMethod();
            default -> "BANK_CARD";
        };
        payment(id, null, null, "EXIT_PAYMENT", method, charge.electronicPaymentAtExit(), session.paidAt());
        payment(id, null, null, "SUBSCRIPTION_DEBIT", "AUTOMATIC_DEBIT", charge.automaticDebitAtExit(), session.paidAt());
        sql.visitPaid(values("id", id));
    }

    public void bill(MonthlyParkingBill bill) {
        if (bill.total().signum() == 0) return;
        var month = bill.month().atDay(1);
        Object user = databaseId(bill.userId(), accountKeys);
        sql.employeeMonthlyBills(values("run_id", run, "user_id", user, "billing_month", month,
                "currency_code", currency(), "total_amount", bill.total(),
                "bill_status", bill.debitedAt() == null ? "OPEN" : "DEBITED",
                "debit_due_at", month.plusMonths(1).atStartOfDay(zone).toInstant(), "debited_at", bill.debitedAt()));
        var id = sql.bill(run, user, month);
        for (Long session : bill.sessionIds()) sql.linkBill(values("bill", id, "session", databaseId(session, sessionKeys)));
        if (bill.debitedAt() != null) payment(null, id, null, "EMPLOYEE_MONTHLY_DEBIT", "AUTOMATIC_DEBIT",
                bill.total(), bill.debitedAt());
    }

    public void pass(TransportPassPayment pass) {
        var month = pass.month().atDay(1);
        sql.transportPassPayments(values("run_id", run, "user_id", databaseId(pass.userId(), accountKeys), "vehicle_id",
                registered.get(pass.plate()), "license_plate", pass.plate(), "billing_month", month,
                "currency_code", currency(), "amount", pass.amount(), "payment_status", "PAID", "paid_at", pass.paidAt()));
        var id = sql.pass(run, pass.plate(), month);
        payment(null, null, id, "TRANSPORT_PASS_PURCHASE", "MONTHLY_PASS", pass.amount(), pass.paidAt());
    }

    private void payment(Object session, Object bill, Object pass, String type, String method, BigDecimal amount, Instant at) {
        if (amount.signum() == 0) return;
        sql.paymentTransactions(values("run_id", run, "session_id", session, "monthly_bill_id", bill,
                "transport_pass_payment_id", pass, "transaction_type", type, "payment_method", method,
                "transaction_status", "APPROVED", "amount", amount, "currency_code", currency(),
                "initiated_at", at, "completed_at", at));
    }

    public void zoneAlert(ZoneOccupancyAlert alert, int threshold) {
        String key = alert.zoneCode() + threshold;
        if (alert.active()) {
            zoneAlerts.put(key, sql.parkingAlerts(alert("ZONE_OCCUPANCY", zones.get(alert.zoneCode()), null, null,
                    null, threshold, alert.occupiedSpaces(), alert.capacity(), alert.detectedAt(),
                    alert.zoneCode() + " occupancy reached " + threshold + "%")));
        } else {
            Object id = zoneAlerts.remove(key);
            if (id != null) sql.resolveAlert(values("id", id, "resolved_at", alert.resolvedAt()));
        }
    }

    public void deviceAlert(DeviceAlert alert) {
        if (run == 0) return;
        if (alert.active()) {
            deviceAlerts.put(alert, sql.parkingAlerts(alert(alert.type().name(), null, spaces.get(alert.spaceId()),
                    databaseId(alert.sessionId(), sessionKeys), alert.component(), null, null, null,
                    alert.detectedAt(), alert.type().name())));
        } else {
            Object id = deviceAlerts.remove(alert);
            if (id != null) sql.resolveAlert(values("id", id, "resolved_at", alert.resolvedAt()));
        }
    }

    public void spaceState(long space, boolean manual, boolean camera, boolean sensor, Instant at) {
        if (run == 0) return;
        sql.parkingSpaceState(values("run_id", run, "space_id", spaces.get(space), "manually_disabled", manual,
                "camera_failed", camera, "sensor_failed", sensor,
                "enabled", !(manual || camera || sensor || isClosed(space)), "changed_at", at));
    }

    public void spaceStates(List<Long> spaceIds, boolean disabled, Instant at) {
        var rows = new com.fasterxml.jackson.databind.ObjectMapper().createArrayNode();
        for (Long space : spaceIds) {
            rows.add(spaces.get(space));
            if (rows.size() == 500) {
                sql.bulkSpaceState(run, at, disabled, rows.toString());
                rows.removeAll();
            }
        }
        if (!rows.isEmpty()) sql.bulkSpaceState(run, at, disabled, rows.toString());
    }

    public void overstay(long session, ParkingPenalty penalty) {
        sql.parkingAlerts(alert("PARKING_OVERSTAY", null, spaces.get(penalty.spaceId()), databaseId(session, sessionKeys),
                null, null, null, null, penalty.issuedAt(), "The declared parking duration has expired"));
    }

    private Map<String, Object> alert(String type, Long zone, Long space, Object session, Object component,
                                      Integer threshold, Integer occupied, Integer capacity, Instant at, String message) {
        return values("run_id", run, "alert_type", type, "zone_id", zone, "space_id", space, "session_id", session,
                "incident_id", null, "device_component", component, "threshold_percent", threshold,
                "occupied_spaces", occupied, "zone_capacity", capacity, "detected_at", at, "alert_message", message);
    }

    private String currency() {
        return currency;
    }

    private static Map.Entry<String, Long> id(ResultSet row) throws SQLException {
        return Map.entry(row.getString("code"), row.getLong("id"));
    }

    private static Map<String, Long> ids(List<Map.Entry<String, Long>> entries) {
        Map<String, Long> result = new HashMap<>();
        entries.forEach(entry -> result.put(entry.getKey(), entry.getValue()));
        return result;
    }

    private static Map<String, Object> values(Object... items) {
        Map<String, Object> result = new HashMap<>();
        for (int index = 0; index < items.length; index += 2) result.put((String) items[index], items[index + 1]);
        return result;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    @Override
    public void close() {
        jdbc.close();
    }
}
