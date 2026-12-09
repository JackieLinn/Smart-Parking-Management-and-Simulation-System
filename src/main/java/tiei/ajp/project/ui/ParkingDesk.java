/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.PatrolOfficer;
import tiei.ajp.project.model.SpaceCategory;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.repository.InMemoryParkingSessionRepository;
import tiei.ajp.project.repository.InMemorySecurityIncidentRepository;
import tiei.ajp.project.repository.ParkingSessionRepository;
import tiei.ajp.project.service.ParkingService;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Expands the layout into parking spaces and shares the inventory and sessions between Swing and the
 * parking service.
 */
public class ParkingDesk {
    final ParkingService service;
    final ParkingSessionRepository sessions;
    final List<ParkingSpace> spaces;
    final Map<String, List<String>> zoneHalls;
    private final List<Lane> locations;

    public static class Zone {
        private final int lanes;
        private final List<String> halls;

        private Zone(int lanes, List<String> halls) {
            this.lanes = lanes;
            this.halls = halls;
        }

        int lanes() {
            return lanes;
        }

        List<String> halls() {
            return halls;
        }
    }

    public static class Lane {
        private final String zone;
        private final String number;

        private Lane(String zone, String number) {
            this.zone = zone;
            this.number = number;
        }

        String zone() {
            return zone;
        }

        String number() {
            return number;
        }
    }

    /**
     * Maps the six layout categories to the space categories and vehicle types used by the parking service.
     */
    private enum Kind {
        CAR(SpaceCategory.GENERAL_USE, VehicleType.CAR),
        MOTORCYCLE(SpaceCategory.GENERAL_USE, VehicleType.MOTORCYCLE),
        EMPLOYEE(SpaceCategory.AIRPORT_EMPLOYEE, VehicleType.CAR),
        AIRLINE(SpaceCategory.AIRLINE_STAFF, VehicleType.CAR),
        UTILITY(SpaceCategory.COMMERCIAL, VehicleType.LARGE_VEHICLE),
        LONG_STAY(SpaceCategory.LONG_TERM, VehicleType.CAR);

        final SpaceCategory category;
        final VehicleType vehicle;

        Kind(SpaceCategory category, VehicleType vehicle) {
            this.category = category;
            this.vehicle = vehicle;
        }
    }

    /**
     * Defines a space-number range reused in every lane. Features are assigned at intervals starting with the
     * first space.
     */
    public static class Range {
        private final int first;
        private final int last;
        private final Kind kind;
        private final int chargingEvery;
        private final int accessibleEvery;

        private Range(int first, int last, Kind kind, int chargingEvery, int accessibleEvery) {
            this.first = first;
            this.last = last;
            this.kind = kind;
            this.chargingEvery = chargingEvery;
            this.accessibleEvery = accessibleEvery;
        }

        int first() {
            return first;
        }

        int last() {
            return last;
        }

        Kind kind() {
            return kind;
        }

        int chargingEvery() {
            return chargingEvery;
        }

        int accessibleEvery() {
            return accessibleEvery;
        }

        boolean hasFeature(int number, int interval) {
            return interval > 0 && (number - first) % interval == 0;
        }
    }

    private ParkingDesk(Map<String, Zone> zones, List<Range> ranges) {
        Map<String, List<String>> halls = new LinkedHashMap<>();
        List<ParkingSpace> inventory = new ArrayList<>();
        List<Lane> positions = new ArrayList<>();
        for (var entry : zones.entrySet()) {
            String zone = entry.getKey();
            halls.put(zone, entry.getValue().halls());
            for (int lane = 1; lane <= entry.getValue().lanes(); lane++) {
                Lane location = new Lane(zone, String.format(Locale.ROOT, "%02d", lane));
                for (Range range : ranges) {
                    for (int number = range.first(); number <= range.last(); number++) {
                        String code = String.format(Locale.ROOT, "%s-%s-%03d", zone, location.number(), number);
                        inventory.add(new ParkingSpace(inventory.size() + 1L, code, range.kind().category,
                                range.kind().vehicle, range.hasFeature(number, range.chargingEvery()),
                                range.hasFeature(number, range.accessibleEvery())));
                        positions.add(location);
                    }
                }
            }
        }
        zoneHalls = Collections.unmodifiableMap(halls);
        spaces = List.copyOf(inventory);
        locations = List.copyOf(positions);
        sessions = new InMemoryParkingSessionRepository();
        service = new ParkingService(spaces, sessions, new InMemorySecurityIncidentRepository(),
                List.of(new PatrolOfficer(1, "P01", "巡逻员 01")), Duration.ofMinutes(3));
    }

    /**
     * Loads the bundled layout or the UTF-8 CSV selected by the {@code parking.layout} system property.
     *
     * @return the parking desk for the configured layout
     * @throws UncheckedIOException if the layout cannot be loaded
     */
    static ParkingDesk load() {
        String override = System.getProperty("parking.layout");
        String source = override == null ? "/layout.csv" : override;
        try {
            if (override != null) {
                try (var reader = Files.newBufferedReader(Path.of(override))) {
                    return read(reader, source);
                }
            }
            var resource = ParkingDesk.class.getResourceAsStream(source);
            if (resource == null) throw new IOException("找不到内置布局 " + source);
            try (var reader = new BufferedReader(new InputStreamReader(resource, StandardCharsets.UTF_8))) {
                return read(reader, source);
            }
        } catch (IOException error) {
            throw new UncheckedIOException("无法加载停车布局 " + source + "：" + error.getMessage(), error);
        }
    }

    /**
     * Reads zones and lane templates. Invalid rows are reported with the configuration source and line number.
     *
     * @param reader the reader supplying the CSV
     * @param source the source name included in error messages
     * @return the parking desk for the parsed layout
     * @throws IOException if the input cannot be read or contains invalid configuration
     */
    static ParkingDesk read(BufferedReader reader, String source) throws IOException {
        Map<String, Zone> zones = new LinkedHashMap<>();
        List<Range> ranges = new ArrayList<>();
        BitSet usedNumbers = new BitSet();
        int lineNumber = 0;
        for (String raw; (raw = reader.readLine()) != null; ) {
            lineNumber++;
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] fields = line.split(",", -1);
            Arrays.setAll(fields, i -> fields[i].strip());
            try {
                if ("ZONE".equals(fields[0]) && fields.length == 10) {
                    Zone zone = parseZone(fields);
                    if (zones.putIfAbsent(fields[1], zone) != null)
                        throw new IllegalArgumentException("分区重复：" + fields[1]);
                } else if ("RANGE".equals(fields[0]) && fields.length == 6) {
                    ranges.add(parseRange(fields, usedNumbers));
                } else {
                    throw new IllegalArgumentException("ZONE 需要 10 列，RANGE 需要 6 列");
                }
            } catch (IllegalArgumentException error) {
                throw new IOException(source + " 第 " + lineNumber + " 行：" + error.getMessage(), error);
            }
        }
        if (zones.isEmpty() || ranges.isEmpty()) throw new IOException(source + " 需要包含 ZONE 和 RANGE");
        return new ParkingDesk(zones, ranges);
    }

    private static Zone parseZone(String[] fields) {
        String code = fields[1];
        if (code.isEmpty() || code.codePointCount(0, code.length()) > 12)
            throw new IllegalArgumentException("分区名称须为 1 至 12 个字符");
        int lanes = Integer.parseInt(fields[2]);
        List<String> halls = Arrays.stream(fields[3].split("/", -1)).map(String::strip).toList();
        if (lanes < 1 || lanes > 999 || !Set.of("H1", "H2", "H3", "H4", "H5", "H6").containsAll(halls)
                || new HashSet<>(halls).size() != halls.size())
            throw new IllegalArgumentException("通道数或服务大厅无效");
        for (int i = 4; i < fields.length; i++) {
            if (Integer.parseInt(fields[i]) < 0) throw new IllegalArgumentException("距离必须为非负数");
        }
        return new Zone(lanes, halls);
    }

    private static Range parseRange(String[] fields, BitSet usedNumbers) {
        Range range = new Range(Integer.parseInt(fields[1]), Integer.parseInt(fields[2]), Kind.valueOf(fields[3]),
                Integer.parseInt(fields[4]), Integer.parseInt(fields[5]));
        if (range.first() < 1 || range.last() > 999 || range.last() < range.first()
                || range.chargingEvery() < 0 || range.accessibleEvery() < 0)
            throw new IllegalArgumentException("车位编号区间或设施间隔无效");
        if (range.accessibleEvery() > 0 && range.kind().category != SpaceCategory.GENERAL_USE
                && range.kind().category != SpaceCategory.AIRPORT_EMPLOYEE)
            throw new IllegalArgumentException("此类别不能设置无障碍车位：" + range.kind());
        int overlap = usedNumbers.nextSetBit(range.first());
        if (overlap >= 0 && overlap <= range.last()) throw new IllegalArgumentException("车位编号重复：" + overlap);
        usedNumbers.set(range.first(), range.last() + 1);
        return range;
    }

    ParkingSpace space(long spaceId) {
        return spaces.get(index(spaceId));
    }

    String zone(long spaceId) {
        return locations.get(index(spaceId)).zone();
    }

    String lane(long spaceId) {
        return locations.get(index(spaceId)).number();
    }

    private int index(long spaceId) {
        if (spaceId < 1 || spaceId > spaces.size()) throw new IllegalArgumentException("未知车位：" + spaceId);
        return (int) (spaceId - 1);
    }

    Instant now() {
        return Instant.now();
    }
}
