/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Loads and saves the console language and theme, and resolves the effective palette in system mode.
 */
public class ConsolePreferences {
    public enum Theme {SYSTEM, DARK, LIGHT}
    public enum Language {
        CHINESE(Locale.SIMPLIFIED_CHINESE, "settings.chinese"),
        ENGLISH(Locale.ENGLISH, "settings.english"),
        FRENCH(Locale.FRENCH, "settings.french");

        private final Locale locale;
        private final String label;

        Language(Locale locale, String label) {
            this.locale = locale;
            this.label = label;
        }

        @Override
        public String toString() {
            return UiText.t(label);
        }
    }

    private static final String LANGUAGE = "language";
    private static final String THEME = "theme";
    private static final Path FILE = Path.of(System.getProperty("user.home"), ".smart-parking", "appearance.properties");
    private static final Properties SETTINGS = read();
    private static final Pattern LIGHT_APPS = Pattern.compile("(?im)^\\s*AppsUseLightTheme\\s+REG_DWORD\\s+0x1\\s*$");
    private static volatile Language language = initialLanguage();
    private static Theme theme = initialTheme();
    private static boolean systemLight;

    private static Language initialLanguage() {
        String saved = SETTINGS.getProperty(LANGUAGE);
        for (Language choice : Language.values()) {
            if (choice.locale.getLanguage().equals(saved)) return choice;
        }
        return Language.ENGLISH;
    }

    private static Theme initialTheme() {
        try {
            return Theme.valueOf(SETTINGS.getProperty(THEME, Theme.DARK.name()));
        } catch (IllegalArgumentException error) {
            return Theme.DARK;
        }
    }

    private static Properties read() {
        var settings = new Properties();
        if (Files.isRegularFile(FILE)) {
            try (var input = Files.newInputStream(FILE)) {
                settings.load(input);
            } catch (IOException error) {
                System.getLogger(ConsolePreferences.class.getName()).log(System.Logger.Level.WARNING, error.toString());
            }
        }
        return settings;
    }

    private static void save(String key, String value) {
        SETTINGS.setProperty(key, value);
        try {
            Files.createDirectories(FILE.getParent());
            try (var output = Files.newOutputStream(FILE)) {
                SETTINGS.store(output, null);
            }
        } catch (IOException error) {
            System.getLogger(ConsolePreferences.class.getName()).log(System.Logger.Level.WARNING, error.toString());
        }
    }

    public static Locale language() {
        return language.locale;
    }

    static Language selectedLanguage() {
        return language;
    }

    static void language(Language selection) {
        language = selection;
        save(LANGUAGE, selection.locale.getLanguage());
    }

    static Theme theme() {
        return theme;
    }

    static void theme(Theme selection) {
        theme = selection;
        save(THEME, selection.name());
    }

    public static boolean light() {
        return theme == Theme.LIGHT || theme == Theme.SYSTEM && systemLight;
    }

    static boolean updateSystemTheme(boolean light) {
        boolean previous = light();
        systemLight = light;
        return previous != light();
    }

    public static void loadSystemTheme() {
        if (theme == Theme.SYSTEM) updateSystemTheme(detectSystemLight());
    }

    /**
     * Reads the Windows application theme and uses the dark palette when the preference is unavailable.
     *
     * @return {@code true} if Windows reports the light application theme
     */
    static boolean detectSystemLight() {
        if (!System.getProperty("os.name").startsWith("Windows")) return false;
        Process query = null;
        try {
            query = new ProcessBuilder("reg.exe", "query",
                    "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
                    "/v", "AppsUseLightTheme").redirectErrorStream(true).start();
            if (!query.waitFor(2, TimeUnit.SECONDS) || query.exitValue() != 0) return false;
            try (var input = query.getInputStream()) {
                return LIGHT_APPS.matcher(new String(input.readAllBytes(), StandardCharsets.UTF_8)).find();
            }
        } catch (IOException error) {
            return false;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            if (query != null && query.isAlive()) query.destroyForcibly();
        }
    }
}
