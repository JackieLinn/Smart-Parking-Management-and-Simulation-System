/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import static tiei.ajp.project.ui.UiText.t;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Path2D;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.service.ParkingService.AccessibleSpaceCheck;

import static tiei.ajp.project.ui.ConsoleStyle.*;

/**
 * Displays and refreshes the control room's pages on the Swing event dispatch thread using a shared parking
 * service.
 */
public class Dashboard extends JFrame {
    private static final String[] PAGE_KEYS = {"dashboard.smartParkingSimulation", "dashboard.security",
            "dashboard.history", "dashboard.simulation", "finance.title"};
    final ParkingDesk desk;
    private final CardLayout pages = new CardLayout();
    private final JPanel workspace = clear(pages);
    private final JButton[] links = new JButton[PAGE_KEYS.length];
    private final JLabel title = label(t("dashboard.smartParkingSimulation"), 26, INK, true);
    private final JLabel clock = mono("—", 16, INK);
    private final JLabel clockCaption = label(t("dashboard.beijingTime"), 11, MUTED, false);
    private final JLabel runMode = label(t("dashboard.standbyMysql"), 12, MUTED, false);
    private final JLabel status = label("", 12, MUTED, false);
    private boolean compact;
    private int pending = -1;
    private final Overview overview;
    private final SecurityPanel security;
    private final StatisticsPanel statistics;
    private final SimulationPanel simulation;
    private final FinancePanel finance;
    private final Timer refreshTimer;
    private final Timer themeTimer;
    private int page;
    private SwingWorker<PageData, Void> refreshWorker;
    private boolean closed;
    private boolean replacing;
    private boolean detectingTheme;

    /**
     * Loads the parking layout and opens the four-page console.
     */
    public static void open() {
        Thread.ofPlatform().name("parking-console-startup").start(() -> {
            try {
                var desk = ParkingDesk.load();
                SwingUtilities.invokeLater(() -> new Dashboard(desk).setVisible(true));
            } catch (RuntimeException error) {
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(null, UiText.error(error),
                        t("dashboard.unableToStartTheParkingConsole"), JOptionPane.ERROR_MESSAGE));
            }
        });
    }

    Dashboard(ParkingDesk desk) {
        this(desk, 0);
    }

    private Dashboard(ParkingDesk desk, int initialPage) {
        super(t("dashboard.smartParkingSimulation"));
        this.desk = desk;
        overview = new Overview(desk, () -> showPage(1));
        security = new SecurityPanel(this);
        statistics = new StatisticsPanel(this);
        simulation = new SimulationPanel(this);
        finance = new FinancePanel(desk.reports, desk::isTrafficRunning, desk.trafficRuns::preparing,
                desk.initialReportTime());
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(BG);
        JPanel header = clear(new BorderLayout());
        header.add(masthead(), BorderLayout.NORTH);
        header.add(navigation(), BorderLayout.SOUTH);
        root.add(header, BorderLayout.NORTH);
        workspace.add(scroll(overview), PAGE_KEYS[0]);
        workspace.add(security, PAGE_KEYS[1]);
        workspace.add(statistics, PAGE_KEYS[2]);
        workspace.add(simulation, PAGE_KEYS[3]);
        workspace.add(finance, PAGE_KEYS[4]);
        root.add(workspace);
        status.setBorder(new EmptyBorder(5, 24, 7, 24));
        status.setVisible(false);
        root.add(status, BorderLayout.SOUTH);
        setContentPane(root);
        root.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                boolean next = root.getWidth() < 950;
                if (compact != next) {
                    compact = next;
                    title.setFont(BASE.deriveFont(Font.BOLD, compact ? 22f : 26f));
                    clock.setFont(MONO.deriveFont(Font.BOLD, compact ? 14f : 16f));
                    pageInsets();
                }
            }
        });
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setMinimumSize(new Dimension(Math.min(860, screen.width), Math.min(600, screen.height)));
        setSize(Math.min(1260, screen.width), Math.min(820, screen.height));
        setLocationRelativeTo(null);
        refreshTimer = new Timer(1200, event -> refresh());
        themeTimer = new Timer(3000, event -> checkSystemTheme());
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent event) {
                refreshTimer.stop();
                themeTimer.stop();
                closed = true;
                if (refreshWorker != null) refreshWorker.cancel(false);
                statistics.close();
                finance.close();
                if (!replacing) simulation.close();
            }
        });
        showPage(initialPage);
        refreshTimer.start();
        if (ConsolePreferences.theme() == ConsolePreferences.Theme.SYSTEM) themeTimer.start();
    }

    /**
     * Creates the gradient header with the airport branding, centered title, and clock.
     *
     * @return the header panel
     */
    private JPanel masthead() {
        JPanel header = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                Color edge = color("header.gradientEdge"), center = color("header.gradientCenter");
                g.setPaint(new LinearGradientPaint(0, 0, Math.max(1, getWidth()), 0, new float[]{0, .5f, 1}, new Color[]{edge, center, edge}));
                g.fillRect(0, 0, getWidth(), getHeight());
                g.dispose();
            }
        };
        header.setOpaque(false);
        header.setPreferredSize(new Dimension(0, 61));
        header.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, LINE), new EmptyBorder(0, 24, 0, 24)));
        JPanel brand = clear(new FlowLayout(FlowLayout.LEFT, 0, 0));
        brand.add(new JLabel(new HeaderMark(true, false)));
        brand.add(Box.createHorizontalStrut(8));
        var layout = desk.service.parkingLayout();
        JLabel airport = label(layout.airportName(), 13, INK, true);
        airport.setToolTipText(layout.airportCode());
        brand.add(airport);
        JPanel left = clear(new GridBagLayout());
        GridBagConstraints align = new GridBagConstraints();
        align.weightx = 1;
        align.anchor = GridBagConstraints.WEST;
        left.add(brand, align);
        header.add(left, BorderLayout.WEST);
        JPanel headline = clear(new GridBagLayout());
        JPanel line = clear(new FlowLayout(FlowLayout.CENTER, 12, 0));
        line.add(new JLabel(new HeaderMark(false, false)));
        line.add(title);
        line.add(new JLabel(new HeaderMark(false, true)));
        headline.add(line);
        header.add(headline);
        JPanel time = clear(new GridLayout(2, 1));
        clockCaption.setHorizontalAlignment(SwingConstants.RIGHT);
        clock.setHorizontalAlignment(SwingConstants.RIGHT);
        clock.setBorder(new EmptyBorder(0, 4, 0, 4));
        time.add(clockCaption);
        time.add(clock);
        JPanel right = clear(new GridBagLayout());
        align.anchor = GridBagConstraints.EAST;
        right.add(time, align);
        header.add(right, BorderLayout.EAST);
        return header;
    }

    private JPanel navigation() {
        JPanel strip = new JPanel(new BorderLayout());
        strip.setBackground(NAV);
        strip.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, LINE), new EmptyBorder(0, 24, 0, 24)));
        for (int i = 0; i < links.length; i++) {
            int target = i;
            JButton button = new JButton(t(PAGE_KEYS[i])) {
                @Override
                public Dimension getPreferredSize() {
                    Dimension size = super.getPreferredSize();
                    int width = size.width;
                    if (target == 1) {
                        // Reserve the usual three digits, then grow with larger counts.
                        Icon icon = getIcon();
                        int reserved = AlertBadge.width(getFontMetrics(AlertBadge.FONT), "000");
                        width += icon == null ? reserved + getIconTextGap()
                                : Math.max(0, reserved - icon.getIconWidth());
                    }
                    return new Dimension(width, Math.max(40, size.height));
                }

                @Override
                protected void paintComponent(Graphics graphics) {
                    Graphics2D g = (Graphics2D) graphics.create();
                    if (isSelected() || getModel().isRollover()) {
                        g.setColor(isSelected() ? PALE : HOVER);
                        g.fillRect(0, 0, getWidth(), getHeight());
                    }
                    if (isSelected()) {
                        g.setColor(TEAL);
                        g.fillRect(0, getHeight() - 2, getWidth(), 2);
                    }
                    if (isFocusOwner()) {
                        g.setColor(TEAL);
                        g.drawRect(1, 1, getWidth() - 3, getHeight() - 3);
                    }
                    g.dispose();
                    super.paintComponent(graphics);
                }
            };
            button.setName("nav-" + i);
            button.setFocusable(true);
            button.setContentAreaFilled(false);
            button.setFocusPainted(false);
            button.setBorderPainted(false);
            button.setOpaque(false);
            button.setBorder(new EmptyBorder(0, 12, 0, 12));
            button.setFont(BASE);
            button.setHorizontalTextPosition(SwingConstants.LEADING);
            button.setIconTextGap(5);
            button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            button.addActionListener(e -> showPage(target));
            links[i] = button;
        }
        JPanel settings = row(8);
        var languageOptions = new JComboBox<>(ConsolePreferences.Language.values());
        languageOptions.setName("console-language");
        languageOptions.getAccessibleContext().setAccessibleName(t("settings.language"));
        languageOptions.setSelectedItem(ConsolePreferences.selectedLanguage());
        languageOptions.addActionListener(event -> {
            var language = (ConsolePreferences.Language) languageOptions.getSelectedItem();
            if (language == ConsolePreferences.selectedLanguage()) return;
            ConsolePreferences.language(language);
            rebuildAppearance();
        });
        var themeOptions = new JComboBox<>(new String[]{t("settings.system"), t("settings.dark"), t("settings.light")});
        themeOptions.setName("console-theme");
        themeOptions.getAccessibleContext().setAccessibleName(t("settings.theme"));
        themeOptions.setSelectedIndex(ConsolePreferences.theme().ordinal());
        themeOptions.addActionListener(event -> {
            var theme = ConsolePreferences.Theme.values()[themeOptions.getSelectedIndex()];
            if (ConsolePreferences.theme() == theme) return;
            ConsolePreferences.theme(theme);
            rebuildAppearance();
        });
        wrapText(runMode, desk.isTrafficRunning() ? t("dashboard.automaticTrafficRunning") : t("dashboard.standbyMysql"));
        settings.add(runMode);
        settings.add(languageOptions);
        settings.add(themeOptions);
        strip.add(wrappingRowWithTrailing(settings, links[0], links[1], links[2], links[4], links[3]),
                BorderLayout.CENTER);
        return strip;
    }

    private void checkSystemTheme() {
        if (closed || replacing || detectingTheme || ConsolePreferences.theme() != ConsolePreferences.Theme.SYSTEM)
            return;
        detectingTheme = true;
        new SwingWorker<Boolean, Void>() {
            @Override
            protected Boolean doInBackground() {
                return ConsolePreferences.detectSystemLight();
            }

            @Override
            protected void done() {
                detectingTheme = false;
                if (closed || replacing || ConsolePreferences.theme() != ConsolePreferences.Theme.SYSTEM) return;
                try {
                    if (ConsolePreferences.updateSystemTheme(get())) rebuildAppearance();
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException error) {
                    if (ConsolePreferences.updateSystemTheme(false)) rebuildAppearance();
                }
            }
        }.execute();
    }

    private void rebuildAppearance() {
        if (replacing || closed) return;
        try {
            ConsoleStyle.install();
        } catch (UnsupportedLookAndFeelException error) {
            note(t("settings.applyFailed"), true);
            return;
        }
        var replacement = new Dashboard(desk, page);
        replacement.setBounds(getBounds());
        replacement.setExtendedState(getExtendedState());
        replacing = true;
        replacement.setVisible(true);
        dispose();
        replacement.checkSystemTheme();
    }

    private void pageInsets() {
        int pad = compact ? 16 : 24;
        workspace.setBorder(new EmptyBorder(page == 0 ? 0 : 12, pad, 12, pad));
        workspace.revalidate();
    }

    void showPage(int index) {
        page = index;
        pageInsets();
        for (int i = 0; i < links.length; i++) {
            links[i].setSelected(i == index);
            links[i].setForeground(i == index ? TEAL : MUTED);
        }
        if (index == 1) security.selectPending();
        pages.show(workspace, PAGE_KEYS[index]);
        if (index == 2) statistics.load();
        if (index == 4) finance.load();
        refresh();
    }

    /**
     * Checks patrol deadlines using the parking clock, then refreshes the current page and the security badge.
     */
    void refresh() {
        if (closed) return;
        clockCaption.setText(desk.usesSimulationTime() ? t("dashboard.simulationTime") : t("dashboard.beijingTime"));
        clock.setText(UiText.time(desk.now()));
        wrapText(runMode, desk.isTrafficRunning() ? t("dashboard.automaticTrafficRunning") : t("dashboard.standbyMysql"));
        if (page == 3) simulation.refreshClock();
        if (page == 4) finance.refreshRun();
        if (refreshWorker != null) return;
        int requestedPage = page;
        refreshWorker = new SwingWorker<>() {
            @Override
            protected PageData doInBackground() {
                return readPage(requestedPage);
            }

            @Override
            protected void done() {
                refreshWorker = null;
                if (closed) return;
                try {
                    PageData data = get();
                    if (page != requestedPage) {
                        refresh();
                        return;
                    }
                    if (data.runId != desk.service.runId()) {
                        refresh();
                        return;
                    }
                    security.updateSnapshot(data.alerts, data.runId, data.accessibleChecks);
                    showAlertCount(data.alerts.pending());
                    if (requestedPage != 0) overview.updateAlerts(data.alerts);
                    switch (requestedPage) {
                        case 0 -> overview.update(data.overview);
                        case 1 -> security.refresh();
                        case 3 -> simulation.showSnapshot(data.simulation);
                    }
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException error) {
                    note(t("dashboard.refreshFailed") + UiText.error(error.getCause()), true);
                }
            }
        };
        refreshWorker.execute();
    }

    /**
     * Captures a consistent view of alerts and page-specific data under the parking service lock.
     *
     * @param requestedPage the page index for which to read data
     * @return the alerts and page data for the captured run
     */
    private PageData readPage(int requestedPage) {
        var now = desk.now();
        if (desk.allowsManualActions()) desk.devices.checkDeadlines(now);
        synchronized (desk.service) {
            var data = new PageData();
            data.runId = desk.service.runId();
            data.alerts = ConsoleAlerts.read(desk);
            if (requestedPage == 0) {
                var sessions = desk.service.parkingSessions().stream()
                        .map(visit -> visit.status() == ParkingSession.Status.EXITED ? visit : visit.snapshot()).toList();
                data.overview = OverviewData.from(desk, sessions, desk.service.unavailableSpaceIds(),
                        desk.service.zoneOccupancy(), data.alerts, now);
            } else if (requestedPage == 1) {
                data.accessibleChecks = desk.service.accessibleSpaceChecks();
            } else if (requestedPage == 3) {
                data.simulation = simulation.readSnapshot(data.runId);
            }
            return data;
        }
    }

    private void showAlertCount(int count) {
        if (count == pending) return;
        pending = count;
        var securityLink = links[1];
        securityLink.setIcon(count == 0 ? null : new AlertBadge(count, securityLink.getFontMetrics(AlertBadge.FONT)));
        securityLink.getAccessibleContext().setAccessibleName(t("dashboard.security2") + count + t("dashboard.pending"));
    }

    private static class PageData {
        private long runId;
        private ConsoleAlerts alerts;
        private List<AccessibleSpaceCheck> accessibleChecks = List.of();
        private OverviewData overview;
        private SimulationPanel.Snapshot simulation;
    }

    void note(String value, boolean error) {
        wrapText(status, value);
        status.setVisible(!value.isBlank());
        status.setForeground(error ? CORAL : MUTED);
        status.setToolTipText(value);
    }

    /**
     * Draws the exact pending incident count.
     */
    public static class AlertBadge implements Icon {
        private static final Font FONT = MONO.deriveFont(11f);
        private final String text;
        private final int width;

        private AlertBadge(int count, FontMetrics metrics) {
            text = Integer.toString(count);
            width = width(metrics, text);
        }

        private static int width(FontMetrics metrics, String text) {
            return Math.max(16, metrics.stringWidth(text) + 6);
        }

        public int getIconWidth() {
            return width;
        }

        public int getIconHeight() {
            return 16;
        }

        public void paintIcon(Component c, Graphics graphics, int x, int y) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(color("badge.background"));
            g.fillRoundRect(x, y, getIconWidth(), 16, 4, 4);
            g.setFont(FONT);
            g.setColor(color("badge.text"));
            g.drawString(text, x + (getIconWidth() - g.getFontMetrics().stringWidth(text)) / 2, y + 12);
            g.dispose();
        }
    }

    /**
     * Draws the airport logo and the title's wing ornaments as vectors so they stay sharp when scaled.
     */
    public static class HeaderMark implements Icon {
        private final boolean logo;
        private final boolean mirror;

        private HeaderMark(boolean logo, boolean mirror) {
            this.logo = logo;
            this.mirror = mirror;
        }

        public int getIconWidth() {
            return logo ? 25 : 48;
        }

        public int getIconHeight() {
            return logo ? 25 : 12;
        }

        public void paintIcon(Component c, Graphics graphics, int x, int y) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.translate(x, y);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (logo) {
                g.setColor(TEAL);
                g.fillPolygon(new int[]{1, 12, 18, 7}, new int[]{23, 3, 3, 23}, 4);
                g.fillPolygon(new int[]{13, 19, 25, 20, 18, 16}, new int[]{23, 12, 23, 23, 19, 23}, 6);
            } else {
                if (mirror) {
                    g.translate(48, 0);
                    g.scale(-1, 1);
                }
                g.setColor(color("header.ornament"));
                g.setStroke(new BasicStroke(1.2f));
                Path2D wing = new Path2D.Float();
                wing.moveTo(0, 10);
                wing.lineTo(32, 10);
                wing.lineTo(40, 2);
                wing.lineTo(47, 2);
                wing.moveTo(30, 10);
                wing.lineTo(38, 2);
                wing.moveTo(23, 10);
                wing.lineTo(31, 2);
                g.draw(wing);
            }
            g.dispose();
        }
    }
}
