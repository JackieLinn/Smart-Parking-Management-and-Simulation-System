/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Path2D;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

import tiei.ajp.project.model.SecurityIncident;
import tiei.ajp.project.model.ParkingSession;

import static tiei.ajp.project.ui.ConsoleStyle.*;

/**
 * Displays and refreshes the control room's pages on the Swing event dispatch thread using a shared parking
 * service.
 */
public class Dashboard extends JFrame {
    private static final String SYSTEM_NAME = "智能停车管理仿真系统";
    private static final String[] PAGES = {SYSTEM_NAME, "安保处置", "历史统计", "现场仿真"};
    final ParkingDesk desk;
    private final CardLayout pages = new CardLayout();
    private final JPanel workspace = clear(pages);
    private final JButton[] links = new JButton[PAGES.length];
    private final JLabel title = label(SYSTEM_NAME, 26, INK, true);
    private final JLabel clock = mono("—", 16, INK);
    private final JLabel clockCaption = label("北京时间", 11, MUTED, false);
    private final JLabel runMode = label("手动仿真 · MySQL", 12, MUTED, false);
    private final JLabel status = label("", 12, MUTED, false);
    private boolean compact;
    private int pending = -1;
    private final Overview overview;
    private final SecurityPanel security;
    private final StatisticsPanel statistics;
    private final SimulationPanel simulation;
    private final Timer refreshTimer;
    private int page;
    private SwingWorker<PageData, Void> refreshWorker;
    private boolean closed;

    /**
     * Loads the parking layout and opens the four-page console.
     */
    public static void open() {
        Thread.ofPlatform().name("parking-console-startup").start(() -> {
            try {
                var desk = ParkingDesk.load();
                SwingUtilities.invokeLater(() -> new Dashboard(desk).setVisible(true));
            } catch (RuntimeException error) {
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(null, error.getMessage(),
                        "无法启动停车控制台", JOptionPane.ERROR_MESSAGE));
            }
        });
    }

    Dashboard(ParkingDesk desk) {
        super(SYSTEM_NAME);
        this.desk = desk;
        overview = new Overview(desk, () -> showPage(1));
        security = new SecurityPanel(this);
        statistics = new StatisticsPanel(this);
        simulation = new SimulationPanel(this);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(BG);
        JPanel header = clear(new BorderLayout());
        header.add(masthead(), BorderLayout.NORTH);
        header.add(navigation(), BorderLayout.SOUTH);
        root.add(header, BorderLayout.NORTH);
        workspace.add(scroll(overview), PAGES[0]);
        workspace.add(security, PAGES[1]);
        workspace.add(statistics, PAGES[2]);
        workspace.add(simulation, PAGES[3]);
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
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent event) {
                refreshTimer.stop();
                closed = true;
                if (refreshWorker != null) refreshWorker.cancel(false);
                statistics.close();
                simulation.close();
            }
        });
        showPage(0);
        refreshTimer.start();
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
                Color edge = new Color(0x0c1b2b), center = new Color(0x16384d);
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
        left.setPreferredSize(new Dimension(185, 0));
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
        time.add(clockCaption);
        time.add(clock);
        JPanel right = clear(new GridBagLayout());
        align.anchor = GridBagConstraints.EAST;
        right.add(time, align);
        right.setPreferredSize(new Dimension(185, 0));
        header.add(right, BorderLayout.EAST);
        return header;
    }

    private JPanel navigation() {
        JPanel strip = new JPanel(new BorderLayout());
        strip.setBackground(NAV);
        strip.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, LINE), new EmptyBorder(0, 24, 0, 24)));
        JPanel tabs = clear(new FlowLayout(FlowLayout.LEFT, 3, 0));
        for (int i = 0; i < links.length; i++) {
            int target = i;
            JButton button = new JButton(PAGES[i]) {
                @Override
                public Dimension getPreferredSize() {
                    Dimension size = super.getPreferredSize();
                    int width = size.width;
                    if (target == 1) {
                        // Keep room for the widest badge, including its gap from the label.
                        Icon icon = getIcon();
                        width += icon == null ? AlertBadge.MAX_WIDTH + getIconTextGap()
                                : Math.max(0, AlertBadge.MAX_WIDTH - icon.getIconWidth());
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
            tabs.add(button);
        }
        strip.add(tabs, BorderLayout.WEST);
        JPanel right = clear(new GridBagLayout());
        right.add(runMode);
        strip.add(right, BorderLayout.EAST);
        return strip;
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
        pages.show(workspace, PAGES[index]);
        if (index == 2) statistics.load();
        refresh();
    }

    /**
     * Checks patrol deadlines using the parking clock, then refreshes the current page and the security badge.
     */
    void refresh() {
        if (closed) return;
        clockCaption.setText(desk.usesSimulationTime() ? "仿真时间" : "北京时间");
        clock.setText(UiText.time(desk.now()));
        runMode.setText(desk.isTrafficRunning() ? "自动车流运行中" : "手动仿真 · MySQL");
        if (page == 3) simulation.refreshClock();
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
                    var database = desk.service.database();
                    if (database != null && data.runId != database.runId()) {
                        refresh();
                        return;
                    }
                    showAlertCount(data.alertCount);
                    switch (requestedPage) {
                        case 0 -> overview.update(data.overview);
                        case 1 -> security.showIncidents(data.incidents, data.plates);
                        case 3 -> simulation.showSnapshot(data.traffic, data.active);
                    }
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException error) {
                    note("刷新失败 · " + error.getCause().getMessage(), true);
                }
            }
        };
        refreshWorker.execute();
    }

    private PageData readPage(int requestedPage) {
        var now = desk.now();
        if (desk.allowsManualActions()) desk.devices.checkDeadlines(now);
        synchronized (desk.service) {
            var incidents = desk.service.securityIncidents();
            var warnings = desk.service.zoneOccupancyAlerts();
            var pauses = desk.service.zoneAllocationPauses();
            var deviceAlerts = desk.devices.alerts();
            var data = new PageData();
            var database = desk.service.database();
            data.runId = database == null ? 0 : database.runId();
            data.alertCount = (int) (incidents.stream()
                    .filter(incident -> incident.isOpen() || incident.status() == SecurityIncident.Status.REVIEW_REQUIRED)
                    .count() + warnings.stream().filter(alert -> alert.active()).count()
                    + deviceAlerts.stream().filter(alert -> alert.active()).count());
            if (requestedPage == 0) {
                var sessions = desk.service.parkingSessions().stream()
                        .map(visit -> visit.status() == ParkingSession.Status.EXITED ? visit : visit.snapshot()).toList();
                data.overview = OverviewData.from(desk, sessions, desk.service.unavailableSpaceIds(),
                        incidents.stream().map(SecurityIncident::snapshot).toList(),
                        desk.service.zoneOccupancy(), warnings, pauses, deviceAlerts, now);
            } else if (requestedPage == 1) {
                data.incidents = incidents.stream().map(SecurityIncident::snapshot).toList();
                data.plates = new HashMap<>();
                for (var incident : data.incidents) {
                    data.plates.put(incident.sessionId(), desk.service.findSession(incident.sessionId()).plate());
                }
            } else if (requestedPage == 3) {
                data.active = desk.service.activeParkingSessions().stream()
                        .sorted(Comparator.comparingLong(ParkingSession::id).reversed())
                        .map(ParkingSession::snapshot).toList();
                data.traffic = simulation.readTrafficRows();
            }
            return data;
        }
    }

    private void showAlertCount(int count) {
        if (count == pending) return;
        pending = count;
        links[1].setIcon(count == 0 ? null : new AlertBadge(count));
        links[1].getAccessibleContext().setAccessibleName("安保处置，" + count + " 条待处理");
    }

    private static class PageData {
        private long runId;
        private int alertCount;
        private OverviewData overview;
        private List<SecurityIncident> incidents;
        private Map<Long, String> plates;
        private TrafficRunPanel.Rows traffic;
        private List<ParkingSession> active;
    }

    void note(String value, boolean error) {
        status.setText(value);
        status.setVisible(!value.isBlank());
        status.setForeground(error ? CORAL : MUTED);
        status.setToolTipText(value);
    }

    /**
     * Draws the navigation alert count, capped visually at {@code 99+}.
     */
    public static class AlertBadge implements Icon {
        private static final int MAX_WIDTH = 27;
        private final int count;

        private AlertBadge(int count) {
            this.count = count;
        }

        public int getIconWidth() {
            return count > 99 ? MAX_WIDTH : count > 9 ? 21 : 16;
        }

        public int getIconHeight() {
            return 16;
        }

        public void paintIcon(Component c, Graphics graphics, int x, int y) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(new Color(0x513923));
            g.fillRoundRect(x, y, getIconWidth(), 16, 4, 4);
            g.setFont(MONO.deriveFont(11f));
            g.setColor(new Color(0xffd1a0));
            String text = count > 99 ? "99+" : String.valueOf(count);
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
                g.setColor(new Color(0x58a5bb));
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
