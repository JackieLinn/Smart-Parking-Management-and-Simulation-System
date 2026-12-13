/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.awt.*;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.text.ParseException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;

import tiei.ajp.project.application.FinanceReport;
import tiei.ajp.project.application.ParkingReportingService;
import tiei.ajp.project.repository.ReportingStore.ReportPayment;
import tiei.ajp.project.repository.ReportingStore.ReportRun;

import static tiei.ajp.project.ui.ConsoleStyle.*;
import static tiei.ajp.project.ui.UiText.t;

/**
 * Displays run-scoped transaction summaries, revenue charts and vehicle billing history.
 */
public class FinancePanel extends JPanel {
    private static final long PREPARING_RUN = -1;
    private static final List<String> TYPES = List.of("EXIT_PAYMENT", "SUBSCRIPTION_DEBIT",
            "EMPLOYEE_MONTHLY_DEBIT", "TRANSPORT_PASS_PURCHASE");
    private static final List<String> COLORS = List.of("accent", "space.occupied", "warning", "map.compass");
    private final ParkingReportingService reports;
    private final BooleanSupplier trafficRunning;
    private final BooleanSupplier trafficPreparing;
    private final JComboBox<ReportRun> run = new JComboBox<>();
    private final JComboBox<ReportPeriod> period = new JComboBox<>(ReportPeriod.values());
    private final JSpinner date = new JSpinner(new SpinnerDateModel());
    private final JComboBox<String> hour = new JComboBox<>();
    private final JComboBox<String> type = new JComboBox<>();
    private final JLabel received = mono("—", 24, INK);
    private final JLabel count = mono("—", 24, INK);
    private final JLabel pending = mono("—", 24, INK);
    private final JLabel feedback = label("", 12, MUTED, false);
    private final JPanel breakdown = clear(new GridLayout(0, 1, 0, 5));
    private final RevenuePlot plot = new RevenuePlot();
    private final JComboBox<String> chartCurrency = new JComboBox<>();
    private final Ledger rows = new Ledger();
    private final JButton vehicleHistory = button(t("vehicleHistory.title"), false);
    private SwingWorker<Result, Void> worker;
    private VehicleHistoryDialog historyDialog;
    private long currentRun;
    private boolean updating;
    private FinanceReport currentReport;

    FinancePanel(ParkingReportingService reports, BooleanSupplier trafficRunning, BooleanSupplier trafficPreparing,
                 Instant initialReportTime) {
        super(new BorderLayout());
        this.reports = reports;
        this.trafficRunning = trafficRunning;
        this.trafficPreparing = trafficPreparing;
        currentRun = reports.currentRunId();
        setOpaque(false);
        run.setName("finance-run");
        period.setName("finance-period");
        type.setName("finance-type");
        run.setRenderer(ReportControls.runRenderer());
        period.setSelectedItem(ReportPeriod.RUN);
        var editor = new JSpinner.DateEditor(date, "yyyy-MM-dd");
        editor.getFormat().setTimeZone(TimeZone.getTimeZone(UiText.ZONE));
        editor.getFormat().setLenient(false);
        date.setEditor(editor);
        if (initialReportTime != null) date.setValue(Date.from(initialReportTime));
        for (int i = 0; i < 24; i++) hour.addItem("%02d:00".formatted(i));
        type.addItem(t("overview.allTypes"));
        TYPES.forEach(value -> type.addItem(t("finance.type." + value)));
        var dateField = ReportControls.field(t("statisticsPanel.date"), date, date);
        var hourField = ReportControls.field(t("report.hour"), hour, hour);
        dateField.setVisible(false);
        hourField.setVisible(false);
        period.addActionListener(event -> {
            dateField.setVisible(period.getSelectedItem() != ReportPeriod.RUN);
            hourField.setVisible(period.getSelectedItem() == ReportPeriod.HOUR);
        });
        run.addActionListener(event -> {
            if (!updating && run.getSelectedItem() instanceof ReportRun selected) {
                date.setValue(Date.from(selected.start()));
                cancelLoad();
                clearReport();
                load();
            }
        });
        var search = button(t("statisticsPanel.search"), true);
        search.addActionListener(event -> load());
        vehicleHistory.setName("finance-vehicle-history");
        vehicleHistory.setEnabled(false);
        vehicleHistory.addActionListener(event -> {
            if (currentRun != requestedRunId()) {
                load();
                return;
            }
            if (run.getSelectedItem() instanceof ReportRun selected) {
                historyDialog = new VehicleHistoryDialog(this, reports, selected,
                        () -> trafficRunning.getAsBoolean() && reports.currentRunId() == selected.id());
                try {
                    historyDialog.setVisible(true);
                } finally {
                    historyDialog = null;
                }
            }
        });
        JPanel controls = card(new BorderLayout(0, 8), 12);
        controls.add(wrappingRow(ReportControls.field(t("statisticsPanel.simulationRun"), run, run),
                ReportControls.field(t("statisticsPanel.reportingPeriod"), period, period), dateField, hourField,
                ReportControls.field(t("finance.type"), type, type), search, vehicleHistory), BorderLayout.NORTH);
        controls.add(wrappingRow(metric(t("finance.received"), received), metric(t("finance.transactions"), count),
                metric(t("finance.outstanding"), pending)), BorderLayout.CENTER);
        controls.add(feedback, BorderLayout.SOUTH);
        JPanel trend = card(new BorderLayout(0, 10), 12);
        chartCurrency.getAccessibleContext().setAccessibleName(t("finance.currency"));
        chartCurrency.addActionListener(event -> {
            if (!updating) displayCurrency();
        });
        trend.add(wrappingRow(label(t("finance.revenueTrend"), 18, INK, true), chartCurrency), BorderLayout.NORTH);
        trend.add(plot);
        JPanel mix = card(new BorderLayout(0, 10), 12);
        mix.add(label(t("finance.paymentMix"), 18, INK, true), BorderLayout.NORTH);
        mix.add(breakdown, BorderLayout.CENTER);
        JPanel ledger = card(new BorderLayout(0, 8), 12);
        ledger.add(label(t("finance.ledger"), 18, INK, true), BorderLayout.NORTH);
        JTable table = new JTable(rows);
        table.setName("finance-ledger");
        styleTable(table);
        table.setPreferredScrollableViewportSize(new Dimension(740, 230));
        ledger.add(scroll(table));
        JPanel body = scrollBody(new BorderLayout(0, 12));
        body.add(controls, BorderLayout.NORTH);
        body.add(responsiveColumns(trend, mix, 850, .65, 12, true), BorderLayout.CENTER);
        body.add(ledger, BorderLayout.SOUTH);
        add(scroll(body));
    }

    private static JPanel metric(String name, JLabel value) {
        JPanel panel = card(new BorderLayout(0, 5), 10);
        panel.add(label(name, 12, MUTED, false), BorderLayout.NORTH);
        panel.add(value);
        return panel;
    }

    /**
     * Reloads the finance page when the current simulation run changes.
     */
    void refreshRun() {
        if (currentRun != requestedRunId()) load();
    }

    private long requestedRunId() {
        return trafficPreparing.getAsBoolean() ? PREPARING_RUN : reports.currentRunId();
    }

    /**
     * Queries the selected report asynchronously and clears results tied to a previous run during a run transition.
     */
    void load() {
        long requestedRun = requestedRunId();
        if (currentRun != requestedRun) {
            currentRun = requestedRun;
            cancelLoad();
            if (historyDialog != null) historyDialog.dispose();
            updating = true;
            try {
                run.removeAllItems();
            } finally {
                updating = false;
            }
            clearReport();
        }
        if (requestedRun == PREPARING_RUN) {
            feedback.setText(t("statisticsPanel.loadingReport"));
            return;
        }
        if (worker != null) return;
        if (!reports.hasSavedRuns()) {
            feedback.setText(t("statisticsPanel.noSimulationRunsToReport"));
            return;
        }
        var selection = (ReportRun) run.getSelectedItem();
        try {
            if (selection != null && period.getSelectedItem() != ReportPeriod.RUN) date.commitEdit();
        } catch (ParseException error) {
            feedback.setText(t("statisticsPanel.enterTheDateAsYyyymmdd"));
            return;
        }
        var selectedPeriod = (ReportPeriod) period.getSelectedItem();
        var day = ((Date) date.getValue()).toInstant().atZone(UiText.ZONE).toLocalDate();
        int selectedHour = hour.getSelectedIndex();
        int selectedType = type.getSelectedIndex();
        feedback.setText(t("statisticsPanel.loadingReport"));
        worker = new SwingWorker<>() {
            @Override
            protected Result doInBackground() {
                var runs = reports.runs();
                var selected = selection == null && requestedRun > 0
                        ? runs.stream().filter(candidate -> candidate.id() == requestedRun).findFirst().orElse(null)
                        : reports.selectRun(runs, selection);
                if (selected == null) return new Result(runs, null, null, null);
                LocalDate anchor = selection == null ? selected.start().atZone(UiText.ZONE).toLocalDate() : day;
                var window = selectedPeriod.window(anchor, selectedHour, selected.start(), selected.at());
                return new Result(runs, selected, window,
                        reports.finance(selected, window.interval(), selectedType == 0 ? null : TYPES.get(selectedType - 1)));
            }

            @Override
            protected void done() {
                if (worker != this || isCancelled()) return;
                worker = null;
                if (requestedRun != requestedRunId()) {
                    load();
                    return;
                }
                try {
                    Result result = get();
                    updating = true;
                    try {
                        run.setModel(new DefaultComboBoxModel<>(result.runs().toArray(ReportRun[]::new)));
                        run.setSelectedItem(result.run());
                        if (selection == null && result.run() != null) date.setValue(Date.from(result.run().start()));
                    } finally {
                        updating = false;
                    }
                    vehicleHistory.setEnabled(result.run() != null);
                    display(result);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException error) {
                    feedback.setText(t("statisticsPanel.reportFailed") + UiText.error(error.getCause()));
                }
            }
        };
        worker.execute();
    }

    void close() {
        cancelLoad();
    }

    private void cancelLoad() {
        var previous = worker;
        worker = null;
        if (previous != null) previous.cancel(false);
    }

    private void clearReport() {
        vehicleHistory.setEnabled(false);
        display(new Result(List.of(), null, null, null));
    }

    private record Result(List<ReportRun> runs, ReportRun run, ReportPeriod.Window window,
                          FinanceReport report) {
    }

    private void display(Result result) {
        feedback.setText(result.window() == null ? t("statisticsPanel.noSimulationRunsToReport")
                : result.window().description());
        var report = result.report();
        var totals = report == null ? Map.<String, BigDecimal>of() : report.collected();
        var payments = report == null ? List.<ReportPayment>of() : report.payments();
        received.setText(amounts(totals));
        count.setText(NumberFormat.getIntegerInstance(ConsolePreferences.language()).format(payments.size()));
        pending.setText(report == null ? "\u2014" : amounts(report.outstanding()));
        rows.update(payments);
        var timeline = report == null ? Map.<String, Map<Integer, BigDecimal>>of() : report.timeline();
        currentReport = report;
        updating = true;
        try {
            chartCurrency.setModel(new DefaultComboBoxModel<>(timeline.keySet().toArray(String[]::new)));
            chartCurrency.setVisible(timeline.size() > 1);
        } finally {
            updating = false;
        }
        plot.update(result.window(), timeline);
        displayCurrency();
    }

    private void displayCurrency() {
        String currency = (String) chartCurrency.getSelectedItem();
        plot.currency(currency);
        updateBreakdown(currentReport == null ? Map.of() : currentReport.collected(),
                currentReport == null ? Map.of() : currentReport.byType(), currency);
    }

    private void updateBreakdown(Map<String, BigDecimal> totals, Map<String, Map<String, BigDecimal>> byType,
                                 String currency) {
        breakdown.removeAll();
        for (int i = 0; i < TYPES.size(); i++) {
            String key = TYPES.get(i);
            var amounts = byType.getOrDefault(key, Map.of());
            JPanel line = clear(new BorderLayout(0, 2));
            line.add(label(t("finance.type." + key), 13, color(COLORS.get(i)), true), BorderLayout.NORTH);
            String shares = amounts.entrySet().stream().map(entry -> money(entry.getKey(), entry.getValue())
                            + " · " + UiText.percent(entry.getValue().movePointRight(2).longValue(),
                            totals.get(entry.getKey()).movePointRight(2).longValue()))
                    .collect(java.util.stream.Collectors.joining(" / "));
            line.add(label(shares.isEmpty() ? "—" : shares, 12, INK, false));
            if (currency != null) {
                double ratio = amounts.getOrDefault(currency, BigDecimal.ZERO).doubleValue() / totals.get(currency).doubleValue();
                Color segment = color(COLORS.get(i));
                JPanel bar = new JPanel() {
                    @Override
                    protected void paintComponent(Graphics g) {
                        g.setColor(FIELD);
                        g.fillRoundRect(0, 0, getWidth(), getHeight(), 5, 5);
                        g.setColor(segment);
                        g.fillRoundRect(0, 0, (int) Math.round(getWidth() * ratio), getHeight(), 5, 5);
                    }
                };
                bar.setPreferredSize(new Dimension(1, 5));
                line.add(bar, BorderLayout.SOUTH);
            }
            breakdown.add(line);
        }
        breakdown.revalidate();
        breakdown.repaint();
    }

    public static class Ledger extends AbstractTableModel {
        private final String[] headings = {t("finance.transaction"), t("finance.time"), t("finance.type"),
                t("finance.method"), t("securityPanel.plate2"), t("finance.amount")};
        private List<ReportPayment> payments = List.of();

        void update(List<ReportPayment> rows) {
            payments = rows;
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return payments.size();
        }

        @Override
        public int getColumnCount() {
            return headings.length;
        }

        @Override
        public String getColumnName(int column) {
            return headings[column];
        }

        @Override
        public Object getValueAt(int row, int column) {
            var payment = payments.get(row);
            return switch (column) {
                case 0 -> payment.id();
                case 1 -> UiText.time(payment.at());
                case 2 -> t("finance.type." + payment.type());
                case 3 -> t("finance.method." + payment.method());
                case 4 -> Objects.toString(payment.plate(), "—");
                case 5 -> money(payment.currency(), payment.amount());
                default -> "";
            };
        }
    }

    private static String amounts(Map<String, BigDecimal> totals) {
        return totals.isEmpty() ? "—" : totals.entrySet().stream().map(entry -> money(entry.getKey(), entry.getValue()))
                .collect(java.util.stream.Collectors.joining(" / "));
    }

    static String money(String currency, BigDecimal amount) {
        var format = NumberFormat.getCurrencyInstance(ConsolePreferences.language());
        format.setCurrency(Currency.getInstance(currency));
        return format.format(amount);
    }

    public static class RevenuePlot extends JPanel {
        private static final int LEFT = 75, RIGHT = 15;
        private ReportPeriod.Window window;
        private Map<String, Map<Integer, BigDecimal>> values = Map.of();
        private String currency;

        RevenuePlot() {
            setOpaque(false);
            setPreferredSize(new Dimension(1, 200));
            setToolTipText("");
            getAccessibleContext().setAccessibleName(t("finance.revenueTrend"));
        }

        void update(ReportPeriod.Window window, Map<String, Map<Integer, BigDecimal>> values) {
            this.window = window;
            this.values = values;
            currency(values.keySet().stream().findFirst().orElse(null));
        }

        void currency(String currency) {
            this.currency = currency;
            repaint();
        }

        @Override
        public String getToolTipText(MouseEvent event) {
            int width = getWidth() - LEFT - RIGHT;
            int x = event.getX() - LEFT;
            if (window == null || width <= 0 || x < 0 || x >= width) return null;
            int bucket = x * window.count() / width;
            var totals = new TreeMap<String, BigDecimal>();
            values.forEach((currency, series) -> totals.put(currency, series.getOrDefault(bucket, BigDecimal.ZERO)));
            return window.label(bucket) + " · " + amounts(totals);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            var g = (Graphics2D) graphics.create();
            try {
                int width = getWidth() - LEFT - RIGHT, bottom = getHeight() - 25;
                if (width < 1 || bottom < 30) return;
                g.setFont(BASE.deriveFont(11f));
                if (window == null || currency == null) {
                    g.setColor(MUTED);
                    g.drawString(t("finance.noPayments"), 8, getHeight() / 2);
                    return;
                }
                var series = values.get(currency);
                double maximum = series.values().stream().mapToDouble(BigDecimal::doubleValue).max().orElse(0);
                double magnitude = maximum == 0 ? 1 : Math.pow(10, Math.floor(Math.log10(maximum / 4)));
                double unit = Math.max(1, Math.ceil(maximum / (4 * magnitude)));
                double ceiling = 4 * unit * magnitude;
                var axisFormat = NumberFormat.getCompactNumberInstance(ConsolePreferences.language(), NumberFormat.Style.SHORT);
                axisFormat.setMaximumFractionDigits(2);
                for (int i = 0; i <= 4; i++) {
                    int y = bottom - (bottom - 18) * i / 4;
                    g.setColor(LINE);
                    g.drawLine(LEFT, y, LEFT + width, y);
                    g.setColor(MUTED);
                    String axis = axisFormat.format(ceiling * i / 4);
                    g.drawString(axis, LEFT - 8 - g.getFontMetrics().stringWidth(axis), y + 4);
                }
                int buckets = window.count();
                int stride = Math.max(1, (buckets * 52 + width - 1) / width);
                for (int index = 0; index < buckets; index++) {
                    int x = LEFT + width * index / buckets, next = LEFT + width * (index + 1) / buckets;
                    double value = series.getOrDefault(index, BigDecimal.ZERO).doubleValue();
                    int height = (int) Math.round((bottom - 18) * value / ceiling);
                    g.setColor(TEAL);
                    g.fillRect(x + 1, bottom - height, Math.max(1, next - x - 2), height);
                    if (index % stride == 0) {
                        g.setColor(MUTED);
                        g.drawString(window.label(index), x, bottom + 17);
                    }
                }
                g.setColor(MUTED);
                g.drawString(currency, 4, 12);
            } finally {
                g.dispose();
            }
        }
    }
}
