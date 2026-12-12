/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.application;

import java.time.Instant;

public record ReportWindow(Instant from, Instant until, long stepMillis) {
    public int count() {
        long duration = until.toEpochMilli() - from.toEpochMilli();
        return Math.toIntExact((duration + stepMillis - 1) / stepMillis);
    }

    public int index(Instant at) {
        return Math.toIntExact(Math.floorDiv(at.toEpochMilli() - from.toEpochMilli(), stepMillis));
    }

    public Instant boundary(int index) {
        return from.plusMillis(index * stepMillis);
    }
}
