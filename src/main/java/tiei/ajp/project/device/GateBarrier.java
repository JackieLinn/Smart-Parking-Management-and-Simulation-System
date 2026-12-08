/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.device;

/**
 * Commands understood by an entrance or exit barrier driver.
 */
public interface GateBarrier {
    void openFor(String plate);

    void close();
}
