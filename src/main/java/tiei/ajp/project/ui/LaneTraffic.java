package tiei.ajp.project.ui;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static tiei.ajp.project.ui.OverviewData.Space;
import static tiei.ajp.project.ui.OverviewData.Status;

/** 汇总当前分区的可用车位和进场后尚未停入的车辆，供通道地图估算压力。 */
record LaneTraffic(String lane, int total, int free, int inbound, int delayed) {
    static final Duration LONG_APPROACH = Duration.ofMinutes(5);

    private static final class Counts {
        int total, free, inbound, delayed;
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
        try { return Long.parseLong(lane); }
        catch (NumberFormatException namedLane) { return Long.MAX_VALUE; }
    }

    String pressure() {
        if (inbound >= 2 && delayed >= 1) return "可能拥堵";
        return inbound >= 3 ? "集中到达" : "正常";
    }
}
