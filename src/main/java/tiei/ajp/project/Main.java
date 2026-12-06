/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project;

import java.awt.GraphicsEnvironment;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.UnsupportedLookAndFeelException;

import tiei.ajp.project.ui.ConsoleStyle;
import tiei.ajp.project.ui.Dashboard;

/**
 * 桌面入口。在图形环境中加载主题和停车场布局，显示 Swing 控制台。
 */
public class Main {
    /**
     * Starts the desktop console on the Swing event dispatch thread.
     *
     * @param args Command-line arguments, currently unused
     */
    public static void main(String... args) {
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println("启动停车控制台需要图形桌面。");
            return;
        }
        SwingUtilities.invokeLater(() -> {
            try {
                ConsoleStyle.install();
                Dashboard.open();
            } catch (RuntimeException | UnsupportedLookAndFeelException error) {
                JOptionPane.showMessageDialog(null, error.getMessage(), "停车控制台启动失败",
                        JOptionPane.ERROR_MESSAGE);
            }
        });
    }
}
