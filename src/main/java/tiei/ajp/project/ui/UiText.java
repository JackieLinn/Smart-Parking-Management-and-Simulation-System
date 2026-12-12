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
import java.util.ResourceBundle;
import java.text.MessageFormat;

import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.SecurityIncident;

/**
 * Supplies translated console text and formats parking data.
 */
public class UiText {
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZONE);
    private static final ResourceBundle.Control LANGUAGES =
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

    private UiText() {
    }

    public static String t(String key, Object... values) {
        Locale locale = ConsolePreferences.language();
        String message = ResourceBundle.getBundle("i18n.messages", locale, LANGUAGES).getString(key);
        return values.length == 0 ? message : new MessageFormat(message, locale).format(values);
    }

    static String value(String category, Enum<?> value) {
        return value == null ? "—" : t(category + "." + value.name());
    }

    public static String error(Throwable error) {
        System.getLogger(UiText.class.getName()).log(System.Logger.Level.WARNING, error.toString(), error);
        String message = error.getMessage();
        if (message == null) return t("error.logged");
        return switch (message) {
            case "Vehicle already has an active parking session",
                 "Vehicle already has an active parking session or entry request" -> t("error.activeVisit");
            case "No available parking space matches the request" -> t("error.noSpace");
            case "An accessible space requires a verified permit" -> t("error.permit");
            case "Space already has a confirmed occupant" -> t("error.occupied");
            case "Wrong parking requires review before settlement" -> t("error.reviewRequired");
            case "Another parking console is already connected to this airport" -> t("error.consoleConnected");
            case "Import flights and patrol officers before starting the console" -> t("error.seedData");
            case "The patrol notification is no longer available for a report",
                 "The selected alert or vehicle belongs to a different run",
                 "The simulation state has changed; refresh the selection",
                 "The simulation has stopped; refresh the selection" -> t("error.patrolSelection");
            case "The vehicle no longer occupies the selected space",
                 "Report does not match a current occupancy at the verification time",
                 "Occupancy is not an unauthorized use of an accessible space" -> t("error.accessibleOccupancyChanged");
            case "Patrol notes must have at most 1000 characters" -> t("error.patrolNotesLength");
            default -> {
                if (message.startsWith("MySQL connect failed")) yield t("error.databaseConnection");
                if (message.startsWith("Airport layout is missing in MySQL")) yield t("error.layout");
                yield t("error.logged");
            }
        };
    }

    static String time(Instant at) {
        return at == null ? "—" : TIME.format(at);
    }

    static String percent(long part, long total) {
        return total == 0 ? "—" : String.format(Locale.ROOT, "%.1f%%", 100d * part / total);
    }

    static String phase(ParkingSession.Status status) {
        return switch (status) {
            case RESERVED -> t("overviewData.reserved");
            case ENTERED -> t("uiText.drivingToSpace");
            case PARKED -> t("overviewData.parked");
            case LEFT_SPACE -> t("uiText.leftSpace");
            case AT_EXIT -> t("uiText.atExit");
            case PAID -> t("uiText.settled");
            case EXITED -> t("uiText.exited");
        };
    }

    static String incident(SecurityIncident.Status status) {
        return switch (status) {
            case QUEUED -> t("uiText.awaitingPatrol");
            case ASSIGNED -> t("uiText.patrolAssigned");
            case NOTIFIED -> t("uiText.driverAskedToMove");
            case REVIEW_REQUIRED -> t("uiText.awaitingReview");
            case RESOLVED -> t("uiText.corrected");
            case CLOSED_UNCORRECTED -> t("uiText.exitedWithoutCorrection");
        };
    }
}
