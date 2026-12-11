/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import tiei.ajp.project.repository.ParkingDatabase.ReportRun;

import java.awt.*;
import java.awt.event.*;
import java.text.ParseException;
import java.time.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

import static tiei.ajp.project.ui.ConsoleStyle.*;

/**
 * Shows hourly occupancy, parking starts, and travel times for the selected date, reporting period, and
 * zone.
 */
public class StatisticsPanel extends JPanel {
    private final Dashboard owner;
    private final JComboBox<String> period = new JComboBox<>(new String[]{"按日", "按月"});
    private final JComboBox<String> zone = new JComboBox<>();
    private final JComboBox<ReportRun> run = new JComboBox<>();
    private final JLabel hallVisits = label("", 13, INK, false);
    private final JSpinner date = new JSpinner(new SpinnerDateModel());
    private final JLabel inbound = mono("—", 33, TEAL), outbound = mono("—", 33, TEAL), total = mono("—", 33, TEAL);
    private final JLabel range = label("尚未查询", 17, INK, false), feedback = label("", 12, MUTED, false);
    private final Plot plot = new Plot();
    private final JPanel zoneRows = clear(new GridLayout(0, 1));
    private SwingWorker<StatisticsResult, Void> queryWorker;

    StatisticsPanel(Dashboard owner) {
        super(new BorderLayout());
        this.owner = owner;
        setOpaque(false);
        zone.addItem("全场");
        owner.desk.zoneHalls.keySet().forEach(zone::addItem);
        JPanel trend = card(new BorderLayout(0, 8), 14);
        trend.add(label("分时平均占用率", 18, INK, true), BorderLayout.NORTH);
        trend.add(plot);
        JPanel distribution = card(new BorderLayout(0, 12), 14);
        distribution.add(label("各分区停入次数", 18, INK, true), BorderLayout.NORTH);
        JPanel list = clear(new BorderLayout());
        list.add(zoneRows, BorderLayout.NORTH);
        distribution.add(list);
        distribution.add(hallVisits, BorderLayout.SOUTH);
        JPanel charts = responsiveColumns(trend, distribution, 850, .68, 28, true);
        JPanel page = clear(new BorderLayout(0, 14));
        page.add(summary(), BorderLayout.NORTH);
        page.add(charts, BorderLayout.CENTER);
        JPanel body = scrollBody(new BorderLayout());
        body.add(page, BorderLayout.NORTH);
        JScrollPane viewport = scroll(body);
        viewport.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        add(viewport);
    }

    private JPanel summary() {
        period.setName("statistics-period");
        zone.setName("statistics-zone");
        date.setName("statistics-date");
        JSpinner.DateEditor editor = new JSpinner.DateEditor(date, "yyyy-MM-dd");
        editor.getFormat().setTimeZone(TimeZone.getTimeZone(UiText.ZONE));
        editor.getFormat().setLenient(false);
        date.setEditor(editor);
        if (owner.desk.initialReportTime() != null) {
            date.setValue(Date.from(owner.desk.initialReportTime()));
        }
        JButton calendar = button("", false);
        calendar.setIcon(new CalendarIcon());
        calendar.setBorder(new EmptyBorder(0, 2, 0, 2));
        calendar.setPreferredSize(new Dimension(28, 28));
        calendar.setToolTipText("打开日历");
        calendar.getAccessibleContext().setAccessibleName("打开日历");
        calendar.addActionListener(e -> openCalendar(calendar));
        JPanel dayField = clear(new BorderLayout());
        dayField.add(date);
        dayField.add(calendar, BorderLayout.EAST);
        period.setPreferredSize(new Dimension(82, 28));
        zone.setPreferredSize(new Dimension(105, 28));
        dayField.setPreferredSize(new Dimension(160, 28));
        JButton search = button("查询", true);
        search.setName("statistics-query");
        search.addActionListener(e -> load());
        JPanel filters = clear(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.anchor = GridBagConstraints.SOUTHWEST;
        c.insets = new Insets(0, 0, 0, 14);
        if (owner.desk.service.database() != null) {
            run.setPreferredSize(new Dimension(188, 28));
            filters.add(field("仿真轮次", run, run), c);
        }
        for (Component part : List.of(field("统计周期", period, period), field("日期", dayField, date), field("停车分区", zone, zone), search)) {
            filters.add(part, c);
        }
        c.weightx = 1;
        filters.add(Box.createHorizontalGlue(), c);
        range.setFont(MONO.deriveFont(16f));
        range.setName("statistics-range");
        JPanel metrics = clear(new GridBagLayout());
        metrics.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, LINE), new EmptyBorder(10, 0, 0, 0)));
        JPanel queryRange = clear(new BorderLayout(0, 4));
        queryRange.add(label("查询范围", 12, MUTED, false), BorderLayout.NORTH);
        queryRange.add(range);
        queryRange.setBorder(new EmptyBorder(0, 0, 0, 14));
        GridBagConstraints m = new GridBagConstraints();
        m.gridy = 0;
        m.fill = GridBagConstraints.BOTH;
        m.anchor = GridBagConstraints.NORTHWEST;
        metrics.add(queryRange, m);
        m.weightx = 1;
        metrics.add(metric("实际停入", total, "次"), m);
        metrics.add(metric("入口至停入 · 平均", inbound, "分钟"), m);
        metrics.add(metric("离位至出口 · 平均", outbound, "分钟"), m);
        JPanel top = card(new BorderLayout(0, 12), 14);
        top.add(filters, BorderLayout.NORTH);
        top.add(metrics);
        feedback.setVisible(false);
        top.add(feedback, BorderLayout.SOUTH);
        return top;
    }

    private static JPanel field(String name, JComponent control, JComponent labelled) {
        JLabel caption = label(name, 12, MUTED, false);
        caption.setLabelFor(labelled);
        labelled.getAccessibleContext().setAccessibleName(name);
        JPanel box = clear(new BorderLayout(0, 3));
        box.add(caption, BorderLayout.NORTH);
        box.add(control);
        return box;
    }

    private static JPanel metric(String name, JLabel value, String unit) {
        JPanel numbers = clear(new FlowLayout(FlowLayout.LEFT, 0, 0));
        numbers.add(value);
        numbers.add(Box.createHorizontalStrut(7));
        numbers.add(label(unit, 12, MUTED, false));
        ((FlowLayout) numbers.getLayout()).setAlignOnBaseline(true);
        JPanel box = clear(new BorderLayout(0, 2));
        box.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, LINE), new EmptyBorder(0, 12, 0, 4)));
        box.add(label(name, 12, MUTED, false), BorderLayout.NORTH);
        box.add(numbers);
        return box;
    }

    private LocalDate selectedDay() {
        return ((Date) date.getValue()).toInstant().atZone(UiText.ZONE).toLocalDate();
    }

    /**
     * Draws a calendar icon in the button's foreground color that fits the narrow date field.
     */
    public static class CalendarIcon implements Icon {
        public int getIconWidth() {
            return 14;
        }

        public int getIconHeight() {
            return 14;
        }

        public void paintIcon(Component c, Graphics g, int x, int y) {
            g.setColor(c.getForeground());
            g.drawRect(x + 1, y + 3, 11, 9);
            g.drawLine(x + 2, y + 6, x + 11, y + 6);
            g.drawLine(x + 4, y + 1, x + 4, y + 4);
            g.drawLine(x + 9, y + 1, x + 9, y + 4);
            g.fillRect(x + 4, y + 8, 2, 2);
            g.fillRect(x + 8, y + 8, 2, 2);
        }
    }

    /**
     * Opens a calendar that shares its date model with the editable filter field. Selecting a day updates the
     * filter.
     *
     * @param anchor the button used to position the calendar popup
     */
    private void openCalendar(JButton anchor) {
        JPopupMenu popup = new JPopupMenu();
        LocalDate selected = selectedDay();
        class MonthGrid extends JPanel {
            private YearMonth month = YearMonth.from(selected);

            MonthGrid() {
                super(new BorderLayout(0, 6));
                setBackground(PAPER);
                setBorder(new EmptyBorder(6, 6, 6, 6));
                render();
            }

            void render() {
                removeAll();
                JButton prev = button("‹", false), next = button("›", false);
                prev.getAccessibleContext().setAccessibleName("上个月");
                next.getAccessibleContext().setAccessibleName("下个月");
                prev.addActionListener(e -> {
                    month = month.minusMonths(1);
                    render();
                });
                next.addActionListener(e -> {
                    month = month.plusMonths(1);
                    render();
                });
                JPanel header = clear(new BorderLayout());
                header.add(prev, BorderLayout.WEST);
                header.add(next, BorderLayout.EAST);
                JLabel monthTitle = label(month.getYear() + " 年 " + month.getMonthValue() + " 月", 14, INK, true);
                monthTitle.setHorizontalAlignment(SwingConstants.CENTER);
                header.add(monthTitle);
                JPanel days = clear(new GridLayout(7, 7, 2, 2));
                for (String day : List.of("一", "二", "三", "四", "五", "六", "日")) {
                    JLabel name = label(day, 12, MUTED, false);
                    name.setHorizontalAlignment(SwingConstants.CENTER);
                    days.add(name);
                }
                int offset = month.atDay(1).getDayOfWeek().getValue() - 1;
                for (int cell = 0; cell < 42; cell++) {
                    int n = cell - offset + 1;
                    if (n < 1 || n > month.lengthOfMonth()) {
                        days.add(Box.createGlue());
                        continue;
                    }
                    LocalDate day = month.atDay(n);
                    JButton pick = button(Integer.toString(n), day.equals(selected));
                    pick.setBorder(new EmptyBorder(3, 4, 3, 4));
                    pick.setPreferredSize(new Dimension(30, 25));
                    pick.getAccessibleContext().setAccessibleName(day.toString());
                    pick.addActionListener(e -> {
                        date.setValue(Date.from(day.atStartOfDay(UiText.ZONE).toInstant()));
                        popup.setVisible(false);
                    });
                    days.add(pick);
                }
                add(header, BorderLayout.NORTH);
                add(days);
                revalidate();
                repaint();
            }
        }
        popup.add(new MonthGrid());
        popup.show(anchor, 0, anchor.getHeight());
    }

    void load() {
        try {
            date.commitEdit();
        } catch (ParseException invalid) {
            owner.note("日期格式应为 yyyy-MM-dd", true);
            return;
        }
        LocalDate day = selectedDay();
        boolean monthly = period.getSelectedIndex() == 1;
        LocalDate start = monthly ? day.withDayOfMonth(1) : day;
        LocalDate end = monthly ? start.plusMonths(1) : start.plusDays(1);
        String selection = (String) zone.getSelectedItem(), area = zone.getSelectedIndex() == 0 ? "" : selection;
        var selected = (ReportRun) run.getSelectedItem();
        if (queryWorker != null) return;
        feedback.setText("正在查询…");
        feedback.setVisible(true);
        queryWorker = new SwingWorker<>() {
            @Override
            protected StatisticsResult doInBackground() {
                var desk = owner.desk;
                var database = desk.service.database();
                if (database == null) {
                    synchronized (desk.service) {
                        return new StatisticsResult(List.of(), null, OccupancyReport.calculate(desk, start, end, area));
                    }
                }
                var runs = database.reportRuns();
                if (runs.isEmpty()) return new StatisticsResult(runs, null, null);
                var chosen = selected == null ? runs.getFirst()
                        : runs.stream().filter(item -> item.id() == selected.id()).findFirst().orElse(runs.getFirst());
                List<tiei.ajp.project.model.ParkingSession> visits = null;
                Instant reportTime = chosen.at();
                synchronized (desk.service) {
                    if (chosen.id() == database.runId()) {
                        reportTime = desk.now();
                        visits = database.history(chosen.id()).stream()
                                .map(visit -> visit.exitedAt() == null ? visit.snapshot() : visit).toList();
                    }
                }
                if (visits == null) visits = database.history(chosen.id());
                return new StatisticsResult(runs, chosen, OccupancyReport.calculate(desk, start, end, area, visits, reportTime));
            }

            @Override
            protected void done() {
                if (queryWorker != this || isCancelled()) return;
                queryWorker = null;
                try {
                    var result = get();
                    run.setModel(new DefaultComboBoxModel<>(result.runs.toArray(ReportRun[]::new)));
                    run.setSelectedItem(result.chosen);
                    if (result.report == null) feedback.setText("暂无可查询的仿真轮次");
                    else showReport(result.report, (monthly ? YearMonth.from(start) : start) + "  /  " + selection);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                } catch (java.util.concurrent.ExecutionException error) {
                    feedback.setText("查询失败 · " + error.getCause().getMessage());
                }
            }
        };
        queryWorker.execute();
    }

    void close() {
        if (queryWorker != null) queryWorker.cancel(false);
    }

    private static class StatisticsResult {
        final List<ReportRun> runs;
        final ReportRun chosen;
        final OccupancyReport report;

        StatisticsResult(List<ReportRun> runs, ReportRun chosen, OccupancyReport report) {
            this.runs = runs;
            this.chosen = chosen;
            this.report = report;
        }
    }

    private void showReport(OccupancyReport stats, String queryRange) {
        range.setText(queryRange);
        feedback.setText("按实际停入的车位归区");
        feedback.setVisible(true);
        inbound.setText(minutes(stats.averageInMinutes()));
        outbound.setText(minutes(stats.averageOutMinutes()));
        long visits = stats.parkingStarts().values().stream().mapToLong(Long::longValue).sum();
        total.setText(String.format(Locale.ROOT, "%,d", visits));
        plot.update(stats.hourlyOccupancy());
        zoneRows.removeAll();
        hallVisits.setText("<html>航站楼到访（全场）<br>" + stats.hallVisits().entrySet().stream()
                .map(entry -> entry.getKey() + " " + entry.getValue()).collect(java.util.stream.Collectors.joining(" · "))
                + "</html>");
        for (var entry : stats.parkingStarts().entrySet()) {
            String zoneCode = entry.getKey();
            long count = entry.getValue();
            double share = visits == 0 ? 0 : (double) count / visits;
            JPanel line = clear(new BorderLayout(8, 0));
            line.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, LINE), new EmptyBorder(5, 0, 5, 0)));
            JLabel code = mono(zoneCode, 13, INK);
            code.setPreferredSize(new Dimension(25, 18));
            line.add(code, BorderLayout.WEST);
            JProgressBar bar = new JProgressBar(0, 10000) {
                @Override
                protected void paintComponent(Graphics g) {
                    int y = (getHeight() - 5) / 2;
                    g.setColor(LINE);
                    g.fillRoundRect(0, y, getWidth(), 5, 3, 3);
                    g.setColor(TEAL);
                    g.fillRoundRect(0, y, (int) Math.round(getWidth() * share), 5, 3, 3);
                }
            };
            bar.setBorderPainted(false);
            bar.setOpaque(false);
            bar.setValue((int) Math.round(10000 * share));
            String percent = String.format(Locale.ROOT, "%.1f%%", share * 100);
            bar.getAccessibleContext().setAccessibleName(zoneCode + " 区停入 " + count + " 次，占 " + percent);
            line.add(bar);
            JPanel amount = clear(new GridLayout(1, 2, 6, 0));
            JLabel n = mono(count + " 次", 12, INK), p = label(percent, 12, MUTED, false);
            p.setFont(MONO.deriveFont(12f));
            n.setHorizontalAlignment(SwingConstants.RIGHT);
            p.setHorizontalAlignment(SwingConstants.RIGHT);
            amount.setPreferredSize(new Dimension(Math.max(101, n.getPreferredSize().width * 2 + 8), 18));
            amount.add(n);
            amount.add(p);
            line.add(amount, BorderLayout.EAST);
            zoneRows.add(line);
        }
        revalidate();
        repaint();
    }

    private static String minutes(double value) {
        return value < 0 || !Double.isFinite(value) ? "—" : String.format(Locale.ROOT, "%.1f", value);
    }

    /**
     * Plots occupancy percentage by hour. Grid lines, bar heights, and hover values use the same scale.
     */
    public static class Plot extends JPanel {
        private static final int LEFT = 49, RIGHT = 7;
        private Map<Integer, Double> values = Map.of();
        private double ceiling = 1;

        Plot() {
            setName("hourly-occupancy");
            setOpaque(false);
            setToolTipText("");
            setPreferredSize(new Dimension(1, 295));
            getAccessibleContext().setAccessibleName("24 小时停车场平均占用率");
        }

        void update(Map<Integer, Double> data) {
            values = Map.copyOf(data);
            double max = values.values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
            for (double step : new double[]{1, 2, 5, 10, 25, 50, 100}) {
                ceiling = step;
                if (step >= max) break;
            }
            repaint();
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            int left = e.getX() - LEFT, width = getWidth() - LEFT - RIGHT;
            if (left < 0 || left >= width || e.getY() < 9 || e.getY() > getHeight() - 43) return null;
            int hour = left * 24 / width;
            return String.format(Locale.ROOT, "%02d:00　%s", hour, values.containsKey(hour) ?
                    String.format(Locale.ROOT, "%.2f%%", values.get(hour)) : "无数据");
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int width = getWidth() - LEFT - RIGHT, bottom = getHeight() - 43, top = 10;
                if (width <= 0 || bottom <= top) return;
                g.setFont(BASE.deriveFont(11f));
                java.text.DecimalFormat format = new java.text.DecimalFormat("0.##");
                Stroke solid = g.getStroke();
                Stroke dotted = new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{3, 4}, 0);
                for (int i = 0; i <= 4; i++) {
                    int y = bottom - (bottom - top) * i / 4;
                    g.setColor(LINE);
                    g.setStroke(i == 0 ? solid : dotted);
                    g.drawLine(LEFT, y, LEFT + width, y);
                    String text = format.format(ceiling * i / 4) + "%";
                    g.setColor(MUTED);
                    g.drawString(text, LEFT - 7 - g.getFontMetrics().stringWidth(text), y + 4);
                }
                g.setStroke(solid);
                for (int hour = 0; hour < 24; hour++) {
                    int x = LEFT + width * hour / 24, next = LEFT + width * (hour + 1) / 24;
                    double value = values.getOrDefault(hour, 0d);
                    int height = (int) Math.round((bottom - top) * Math.min(ceiling, Math.max(0, value)) / ceiling);
                    if (height > 0) {
                        g.setColor(TEAL);
                        g.fillRect(x + 2, bottom - height, Math.max(1, next - x - 4), height);
                    }
                    if (width >= 460 || hour % 2 == 0) {
                        String tick = String.format(Locale.ROOT, "%02d", hour);
                        int center = (x + next) / 2;
                        g.setColor(LINE);
                        g.drawLine(center, bottom, center, bottom + 4);
                        g.setColor(MUTED);
                        g.drawString(tick, center - g.getFontMetrics().stringWidth(tick) / 2, bottom + 17);
                    }
                }
                g.setColor(MUTED);
                g.drawString("小时", LEFT + width / 2 - g.getFontMetrics().stringWidth("小时") / 2, bottom + 35);
                if (values.isEmpty()) {
                    String empty = "所选时段暂无占用记录";
                    g.setFont(BASE.deriveFont(13f));
                    int w = g.getFontMetrics().stringWidth(empty), x = LEFT + (width - w) / 2, y = (top + bottom) / 2;
                    g.setColor(BG);
                    g.fillRoundRect(x - 9, y - 15, w + 18, 22, 5, 5);
                    g.setColor(MUTED);
                    g.drawString(empty, x, y);
                }
            } finally {
                g.dispose();
            }
        }
    }
}
