/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.application;

import java.time.Instant;

/**
 * Defines a half-open reporting interval and the width of its chart buckets in milliseconds.
 *
 * @param from the inclusive start of the report interval
 * @param until the exclusive end of the report interval
 * @param stepMillis the width of a time bucket in milliseconds
 */
public record ReportWindow(Instant from, Instant until, long stepMillis) {
    /**
     * Counts the chart buckets, including a final partial bucket.
     *
     * @return the number of chart buckets, rounded up to include a partial bucket
     */
    public int count() {
        long duration = until.toEpochMilli() - from.toEpochMilli();
        return Math.toIntExact((duration + stepMillis - 1) / stepMillis);
    }

    /**
     * Finds the zero-based bucket offset from the start of the report.
     *
     * @param at the instant to map to a chart bucket
     * @return the zero-based bucket index relative to the interval start
     */
    public int index(Instant at) {
        return Math.toIntExact(Math.floorDiv(at.toEpochMilli() - from.toEpochMilli(), stepMillis));
    }

    /**
     * Returns the instant at the start of the given bucket.
     *
     * @param index the zero-based chart bucket index
     * @return the instant at the given bucket boundary
     */
    public Instant boundary(int index) {
        return from.plusMillis(index * stepMillis);
    }
}
