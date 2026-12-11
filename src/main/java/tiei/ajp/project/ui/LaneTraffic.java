/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import static tiei.ajp.project.ui.UiText.t;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static tiei.ajp.project.ui.OverviewData.Space;
import static tiei.ajp.project.ui.OverviewData.Status;

/**
 * Summarizes available spaces and inbound vehicles by lane to estimate traffic pressure.
 */
public class LaneTraffic {
    static final Duration LONG_APPROACH = Duration.ofMinutes(5);
    private final String lane;
    private final int total;
    private final int free;
    private final int inbound;
    private final int delayed;

    LaneTraffic(String lane, int total, int free, int inbound, int delayed) {
        this.lane = lane;
        this.total = total;
        this.free = free;
        this.inbound = inbound;
        this.delayed = delayed;
    }

    String lane() {
        return lane;
    }

    int total() {
        return total;
    }

    int free() {
        return free;
    }

    int inbound() {
        return inbound;
    }

    int delayed() {
        return delayed;
    }

    public static class Counts {
        int total, free, inbound, delayed;
    }

    public enum Pressure {
        CONGESTED("laneTraffic.possibleCongestion"),
        BUSY("laneTraffic.heavyArrivals"),
        NORMAL("laneTraffic.normal");

        private final String key;

        Pressure(String key) {
            this.key = key;
        }

        String label() {
            return t(key);
        }
    }

    static List<LaneTraffic> summarize(List<Space> spaces, Instant at) {
        Map<String, Counts> lanes = new HashMap<>();
        Instant cutoff = at.minus(LONG_APPROACH);
        for (Space space : spaces) {
            Counts counts = lanes.computeIfAbsent(space.lane(), ignored -> new Counts());
            counts.total++;
            if (space.status() == Status.FREE) counts.free++;
            if (space.inbound()) {
                counts.inbound++;
                if (!space.assigned().enteredAt().isAfter(cutoff)) counts.delayed++;
            }
        }
        return lanes.entrySet().stream().map(entry -> {
            Counts n = entry.getValue();
            return new LaneTraffic(entry.getKey(), n.total, n.free, n.inbound, n.delayed);
        }).sorted(Comparator.comparingLong((LaneTraffic row) -> numericOrder(row.lane()))
                .thenComparing(LaneTraffic::lane)).toList();
    }

    private static long numericOrder(String lane) {
        try {
            return Long.parseLong(lane);
        } catch (NumberFormatException namedLane) {
            return Long.MAX_VALUE;
        }
    }

    Pressure pressure() {
        if (inbound >= 2 && delayed >= 1) return Pressure.CONGESTED;
        return inbound >= 3 ? Pressure.BUSY : Pressure.NORMAL;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof LaneTraffic that)) return false;
        return total == that.total && free == that.free && inbound == that.inbound && delayed == that.delayed
                && Objects.equals(lane, that.lane);
    }

    @Override
    public int hashCode() {
        return Objects.hash(lane, total, free, inbound, delayed);
    }

    @Override
    public String toString() {
        return "LaneTraffic[lane=" + lane + ", total=" + total + ", free=" + free
                + ", inbound=" + inbound + ", delayed=" + delayed + "]";
    }
}
