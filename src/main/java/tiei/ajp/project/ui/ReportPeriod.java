/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.time.*;
import tiei.ajp.project.application.ReportWindow;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;

/**
 * Defines the supported report periods, their chart resolution and time labels.
 */
public enum ReportPeriod {
    HOUR("report.hour", Duration.ofMinutes(1), "HH:mm"),
    DAY("report.day", Duration.ofHours(1), "HH:mm"),
    WEEK("report.week", Duration.ofDays(1), "MM-dd"),
    MONTH("report.month", Duration.ofDays(1), "MM-dd"),
    RUN("report.wholeRun", Duration.ofDays(1), "MM-dd");

    private final String label;
    private final Duration step;
    private final String tick;

    ReportPeriod(String label, Duration step, String tick) {
        this.label = label;
        this.step = step;
        this.tick = tick;
    }

    @Override
    public String toString() {
        return UiText.t(label);
    }

    /**
     * Builds the reporting interval from the selected date and the saved run's time range.
     *
     * @param day the selected local calendar date
     * @param hour the local hour used by the hourly report
     * @param runStart the first instant of the selected run
     * @param runEnd the latest instant of the selected run
     * @return the report interval and its localized time-label formatter
     */
    Window window(LocalDate day, int hour, Instant runStart, Instant runEnd) {
        LocalDate first = switch (this) {
            case WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case MONTH -> day.withDayOfMonth(1);
            case RUN -> runStart.atZone(UiText.ZONE).toLocalDate();
            default -> day;
        };
        var midnight = first.atStartOfDay(UiText.ZONE);
        Instant from = this == HOUR ? midnight.plusHours(hour).toInstant() : midnight.toInstant();
        Instant until = switch (this) {
            case HOUR -> from.plus(Duration.ofHours(1));
            case DAY -> midnight.plusDays(1).toInstant();
            case WEEK -> midnight.plusWeeks(1).toInstant();
            case MONTH -> midnight.plusMonths(1).toInstant();
            case RUN -> runEnd.atZone(UiText.ZONE).toLocalDate().plusDays(1).atStartOfDay(UiText.ZONE).toInstant();
        };
        return new Window(new ReportWindow(from, until, step.toMillis()),
                DateTimeFormatter.ofPattern(tick).withZone(UiText.ZONE));
    }

    public record Window(ReportWindow interval, DateTimeFormatter format) {
        int count() {
            return interval.count();
        }

        String label(int index) {
            return format.format(interval.boundary(index));
        }

        String description() {
            boolean hourly = interval.stepMillis() == Duration.ofMinutes(1).toMillis();
            var dates = DateTimeFormatter.ofPattern(hourly ? "yyyy-MM-dd HH:mm" : "yyyy-MM-dd").withZone(UiText.ZONE);
            return dates.format(interval.from()) + " \u2013 "
                    + dates.format(hourly ? interval.until() : interval.until().minusSeconds(1));
        }
    }
}
