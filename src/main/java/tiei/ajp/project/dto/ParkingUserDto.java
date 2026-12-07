/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.dto;

/**
 * Account information transferred with an entry request.
 *
 * @param id          account identifier
 * @param displayName account name for presentation
 * @param type        parking-account category
 */
public record ParkingUserDto(long id, String displayName, AccountCategory type) {
    public enum AccountCategory {OCCASIONAL, SUBSCRIBER, AIRPORT_EMPLOYEE, AIRLINE_STAFF, TRANSPORT_OPERATOR}
}
