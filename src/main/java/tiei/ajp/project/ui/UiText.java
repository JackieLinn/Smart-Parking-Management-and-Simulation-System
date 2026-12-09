/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.SecurityIncident;

/**
 * Formats parking statuses, incident statuses, and times for the console's Chinese display.
 */
public class UiText {
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZONE);

    private UiText() {
    }

    static String time(Instant at) {
        return at == null ? "—" : TIME.format(at);
    }

    static String percent(long part, long total) {
        return total == 0 ? "—" : String.format(Locale.ROOT, "%.1f%%", 100d * part / total);
    }

    static String phase(ParkingSession.Status status) {
        return switch (status) {
            case RESERVED -> "已预留";
            case ENTERED -> "前往车位";
            case PARKED -> "已停入";
            case LEFT_SPACE -> "已离位";
            case AT_EXIT -> "到达出口";
            case PAID -> "已结算";
            case EXITED -> "已出场";
        };
    }

    static String incident(SecurityIncident.Status status) {
        return switch (status) {
            case QUEUED -> "等待派员";
            case ASSIGNED -> "已派员";
            case NOTIFIED -> "已通知移车";
            case REVIEW_REQUIRED -> "待复核";
            case RESOLVED -> "已纠正";
            case CLOSED_UNCORRECTED -> "未纠正离场";
        };
    }
}
