/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.util.Objects;

/**
 * A parking account for a person or a transport company.
 */
public class ParkingUser {
    private final long id;
    private final String displayName;
    private final UserType type;
    private final String credential;

    public ParkingUser(long id, String displayName, UserType type) {
        this(id, displayName, type, null);
    }

    public ParkingUser(long id, String displayName, UserType type, String credential) {
        this.id = id;
        this.displayName = Objects.requireNonNull(displayName, "Display name is required").strip();
        if (this.displayName.isEmpty()) {
            throw new IllegalArgumentException("Display name is required");
        }
        this.type = Objects.requireNonNull(type, "User type is required");
        this.credential = credential;
    }

    /**
     * Identifies the registered parking account.
     *
     * @return the account ID
     */
    public long id() {
        return id;
    }

    /**
     * Provides the name shown for the person or company.
     *
     * @return the account display name
     */
    public String displayName() {
        return displayName;
    }

    /**
     * Provides the category used to determine parking privileges.
     *
     * @return the account's user type
     */
    public UserType type() {
        return type;
    }

    public String credential() {
        return credential;
    }
}
