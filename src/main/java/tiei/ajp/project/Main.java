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
import tiei.ajp.project.ui.ConsolePreferences;
import tiei.ajp.project.ui.UiText;

import static tiei.ajp.project.ui.UiText.t;

/**
 * Starts the Swing parking console when a graphical environment is available.
 */
public class Main {
    public static void main(String[] args) {
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println(t("application.desktopRequired"));
            return;
        }
        ConsolePreferences.loadSystemTheme();
        SwingUtilities.invokeLater(() -> {
            try {
                ConsoleStyle.install();
                Dashboard.open();
            } catch (RuntimeException | UnsupportedLookAndFeelException error) {
                JOptionPane.showMessageDialog(null, UiText.error(error), t("dashboard.unableToStartTheParkingConsole"),
                        JOptionPane.ERROR_MESSAGE);
            }
        });
    }
}
