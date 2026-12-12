/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.device;

import java.time.Instant;
import tiei.ajp.project.model.PatrolAlert;

/**
 * A device fault or overdue vehicle reported to the control center.
 */
public class DeviceAlert {
    public enum Type {DEVICE_FAULT, ENTRY_TRAVEL_TIMEOUT, EXIT_TRAVEL_TIMEOUT}

    private final Type type;
    private final long spaceId;
    private final Long sessionId;
    private final SpaceDevice.Component component;
    private final Instant detectedAt;
    private volatile Instant resolvedAt;

    public DeviceAlert(Type type, long spaceId, Long sessionId, SpaceDevice.Component component, Instant detectedAt) {
        this.type = type;
        this.spaceId = spaceId;
        this.sessionId = sessionId;
        this.component = component;
        this.detectedAt = detectedAt;
    }

    public Type type() {
        return type;
    }

    public long spaceId() {
        return spaceId;
    }

    public Long sessionId() {
        return sessionId;
    }

    public SpaceDevice.Component component() {
        return component;
    }

    public Instant detectedAt() {
        return detectedAt;
    }

    public PatrolAlert.Key patrolKey() {
        PatrolAlert.Type notification = switch (type) {
            case ENTRY_TRAVEL_TIMEOUT -> PatrolAlert.Type.ENTRY_TRAVEL_TIMEOUT;
            case EXIT_TRAVEL_TIMEOUT -> PatrolAlert.Type.EXIT_TRAVEL_TIMEOUT;
            case DEVICE_FAULT -> null;
        };
        return notification == null ? null : new PatrolAlert.Key(notification, null, spaceId, sessionId, detectedAt);
    }

    public Instant resolvedAt() {
        return resolvedAt;
    }

    public boolean active() {
        return resolvedAt == null;
    }

    public void resolve(Instant at) {
        if (resolvedAt == null) {
            resolvedAt = at;
        }
    }
}
