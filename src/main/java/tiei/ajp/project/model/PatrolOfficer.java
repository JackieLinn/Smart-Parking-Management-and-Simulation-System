/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

/**
 * Represents a patrol officer who is available when they have no active assignment.
 */
public class PatrolOfficer {
    private final long id;
    private final String code;
    private final String name;

    public PatrolOfficer(long id, String code, String name) {
        this.id = id;
        this.code = code;
        this.name = name;
    }

    /**
     * Identifies the officer for dispatch and reporting.
     *
     * @return the officer ID
     */
    public long id() {
        return id;
    }

    /**
     * Provides the officer's operational code.
     *
     * @return the officer code
     */
    public String code() {
        return code;
    }

    /**
     * Provides the officer's display name.
     *
     * @return the officer name
     */
    public String name() {
        return name;
    }
}
