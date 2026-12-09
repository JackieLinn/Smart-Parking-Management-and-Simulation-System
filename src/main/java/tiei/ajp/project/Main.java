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

public class Main {
    public static void main(String[] args) {
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println("The parking console requires a graphical desktop.");
            return;
        }
        SwingUtilities.invokeLater(() -> {
            try {
                ConsoleStyle.install();
                Dashboard.open();
            } catch (RuntimeException | UnsupportedLookAndFeelException error) {
                JOptionPane.showMessageDialog(null, error.getMessage(), "Unable to start the parking console",
                        JOptionPane.ERROR_MESSAGE);
            }
        });
    }
}
