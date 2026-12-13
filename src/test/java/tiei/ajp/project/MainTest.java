/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project;

import org.junit.jupiter.api.Test;
import tiei.ajp.project.ui.UiText;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies application startup behavior when a graphical desktop is unavailable.
 */
public class MainTest {
    /**
     * Verifies that startup explains the desktop requirement and exits successfully in headless mode.
     *
     * @throws Exception if the test process cannot be started or read
     */
    @Test
    void headlessLaunchExplainsTheDesktopRequirement() throws Exception {
        var java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        var classes = Path.of(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var process = new ProcessBuilder(java, "-Djava.awt.headless=true", "-Dstderr.encoding=UTF-8",
                "-Duser.home=" + System.getProperty("user.home"), "-cp",
                classes.toString(), Main.class.getName()).redirectErrorStream(true).start();
        assertEquals(0, process.waitFor());
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(output.contains(UiText.t("application.desktopRequired")),
                () -> "Unexpected startup output: " + output);
    }
}
