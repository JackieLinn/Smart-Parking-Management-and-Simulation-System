/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.device;

/**
 * Command sent by the control center to a parking space's camera and sensor.
 */
public interface SpaceDevice {
    enum Component {CAMERA, SENSOR}

    void setEnabled(boolean enabled);

    default void restore(boolean manuallyDisabled, java.util.Set<Component> failed) {
        setEnabled(!manuallyDisabled && failed.isEmpty());
    }
}
