/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import java.time.Duration;

/**
 * Answers and optional credentials entered at the simulated entrance terminal.
 */
public class EntryTerminalInput {
    private final String hall;
    private final String departingFlight;
    private final String arrivingFlight;
    private final String airline;
    private final String badge;
    private final Duration intendedStay;
    private final boolean needsCharging;
    private final boolean needsAccessibleSpace;
    private final boolean verifiedAccessiblePermit;

    public EntryTerminalInput(String hall, String departingFlight, String arrivingFlight, String airline,
                              String badge, Duration intendedStay, boolean needsCharging, boolean needsAccessibleSpace,
                              boolean verifiedAccessiblePermit) {
        this.hall = hall;
        this.departingFlight = departingFlight;
        this.arrivingFlight = arrivingFlight;
        this.airline = airline;
        this.badge = badge;
        this.intendedStay = intendedStay;
        this.needsCharging = needsCharging;
        this.needsAccessibleSpace = needsAccessibleSpace;
        this.verifiedAccessiblePermit = verifiedAccessiblePermit;
    }

    public EntryTerminalInput(String hall) {
        this(hall, null, null, null, null, null, false, false, false);
    }

    public String hall() {
        return hall;
    }

    public String departingFlight() {
        return departingFlight;
    }

    public String arrivingFlight() {
        return arrivingFlight;
    }

    public String airline() {
        return airline;
    }

    public String badge() {
        return badge;
    }

    public Duration intendedStay() {
        return intendedStay;
    }

    public boolean needsCharging() {
        return needsCharging;
    }

    public boolean needsAccessibleSpace() {
        return needsAccessibleSpace;
    }

    public boolean verifiedAccessiblePermit() {
        return verifiedAccessiblePermit;
    }
}
