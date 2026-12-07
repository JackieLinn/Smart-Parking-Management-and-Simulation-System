/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.dto;

import java.time.Instant;

/**
 * Patrol update submitted through the application boundary.
 */
public record PatrolMessageRequestDto(long officerId, Type type, String text, Instant sentAt) {
    public enum Type {ARRIVED, DRIVER_NOTIFIED}
}
