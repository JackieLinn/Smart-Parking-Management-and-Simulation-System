/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import static tiei.ajp.project.ui.UiText.t;

import tiei.ajp.project.application.TrafficRunService;
import tiei.ajp.project.model.EntryQueueRequest;
import tiei.ajp.project.model.ParkingCharge;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.simulation.TrafficSettings;
import tiei.ajp.project.simulation.TrafficSimulation;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;

import static tiei.ajp.project.ui.ConsoleStyle.*;

/**
 * Starts a configured traffic run and displays its wait list and settled visits.
 */
public class TrafficRunPanel extends JPanel {
    private final ParkingDesk desk;
    private final Runnable refreshConsole;
    private final Supplier<TrafficSettings> loadSettings;
    private final JButton start = button(t("trafficRunPanel.startSimulation"), true);
    private final JButton restart = button(t("trafficRunPanel.startOver"), false);
    private final JButton configure = button(t("trafficConfig.title"), false);
    private final JLabel state = label(t("trafficRunPanel.readyToStart"), 13, MUTED, false);
    private final JLabel time = mono("—", 13, INK);
    private final JLabel nextEvent = label("", 12, MUTED, false);
    private final JLabel waitingCount = label(t("trafficRunPanel.0Vehicles"), 12, MUTED, false);
    private final JLabel settledCount = label(t("trafficRunPanel.0Payments"), 12, MUTED, false);
    private final ReadOnlyTable waitingRows = new ReadOnlyTable(t("securityPanel.plate2"), t("trafficRunPanel.entryGate"), t("trafficRunPanel.destinationHall"), t("trafficRunPanel.arrivalTime"));
    private final ReadOnlyTable settledRows = new ReadOnlyTable(t("securityPanel.plate2"), t("trafficRunPanel.parkingDuration"), t("trafficRunPanel.parkingFee"), t("trafficRunPanel.fines"), t("trafficRunPanel.paidAtExit"),
            t("trafficRunPanel.automaticDebit"), t("trafficRunPanel.monthlyCharge"), t("trafficRunPanel.userType"), t("trafficRunPanel.vehicleType"), t("trafficRunPanel.destinationHall"));
    private final RunState controls;

    public static class RunState {
        private volatile TrafficSimulation traffic;
        private SwingWorker<Boolean, Void> worker;
        private volatile long firstEntryId;
        private volatile boolean closed;
        private TrafficSettings nextSettings;
        private TrafficRunPanel view;
        private String status = "trafficRunPanel.readyToStart";
        private String tone = "muted";
        private Object[] arguments = {};
    }

    TrafficRunPanel(ParkingDesk desk, Runnable refreshConsole) {
        this(desk, refreshConsole, TrafficSettings::loadDefault);
    }

    TrafficRunPanel(ParkingDesk desk, Runnable refreshConsole, Supplier<TrafficSettings> loadSettings) {
        super(new BorderLayout(0, 10));
        this.desk = desk;
        this.refreshConsole = refreshConsole;
        this.loadSettings = loadSettings;
        controls = desk.trafficState;
        controls.view = this;
        setOpaque(false);

        JPanel header = card(new BorderLayout(12, 0), 12);
        start.setName("traffic-start");
        updateStartButtons();
        renderState();
        start.addActionListener(event -> startTraffic(false));
        restart.setName("traffic-restart");
        configure.setName("traffic-config");
        configure.addActionListener(event -> configureTraffic());
        restart.addActionListener(event -> {
            if (JOptionPane.showConfirmDialog(this, t("trafficRunPanel.endThePreviousSimulationAndStartWith"),
                    t("trafficRunPanel.startOver"), JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                startTraffic(true);
            }
        });
        state.setName("traffic-status");
        time.setName("traffic-clock");

        JLabel timeLabel = label(t("dashboard.simulationTime"), 12, MUTED, false);
        timeLabel.setLabelFor(time);
        JPanel summary = wrappingRow(state, timeLabel, time);
        nextEvent.setVisible(false);
        JPanel timing = new JPanel(new BorderLayout());
        timing.setOpaque(false);
        timing.add(summary, BorderLayout.NORTH);
        timing.add(nextEvent, BorderLayout.SOUTH);
        header.add(timing, BorderLayout.CENTER);
        header.add(wrappingRow(label(t("trafficRunPanel.automaticTraffic"), 18, INK, true),
                restart, start, configure), BorderLayout.NORTH);
        add(header, BorderLayout.NORTH);
        JPanel waiting = tablePanel(t("trafficRunPanel.entryQueue"), waitingCount, "traffic-waiting", waitingRows, 360);
        JPanel settled = tablePanel(t("trafficRunPanel.settledVisits"), settledCount, "traffic-settled", settledRows, 540);
        add(responsiveColumns(waiting, settled, 850, .34, 12), BorderLayout.CENTER);
    }

    private JPanel tablePanel(String title, JLabel count, String name, ReadOnlyTable rows, int width) {
        JPanel panel = card(new BorderLayout(0, 8), 12);
        JPanel heading = clear(new BorderLayout());
        heading.add(label(title, 15, INK, true), BorderLayout.WEST);
        heading.add(count, BorderLayout.EAST);
        panel.add(heading, BorderLayout.NORTH);
        JTable table = new JTable(rows);
        table.setName(name);
        table.getAccessibleContext().setAccessibleName(title);
        styleTable(table);
        table.setPreferredScrollableViewportSize(new Dimension(width, 104));
        panel.add(scroll(table), BorderLayout.CENTER);
        return panel;
    }

    void startTraffic(boolean startOver) {
        if (controls.worker != null || controls.closed || desk.recoveryRequired()) {
            return;
        }
        desk.trafficRuns.startPreparing();
        start.setEnabled(false);
        restart.setEnabled(false);
        configure.setEnabled(false);
        var nextSettings = controls.nextSettings;
        showState("trafficRunPanel.preparingSimulation", "accent");
        controls.worker = new SwingWorker<>() {
            @Override
            protected Boolean doInBackground() throws InterruptedException {
                var prepared = desk.trafficRuns.prepare(startOver, nextSettings == null ? loadSettings : () -> nextSettings);
                var run = prepared.simulation();
                controls.firstEntryId = prepared.firstEntryId();
                controls.traffic = run;
                desk.trafficRuns.start(prepared);
                if (controls.closed) {
                    run.requestStop();
                    return false;
                }
                SwingUtilities.invokeLater(() -> {
                    if (!controls.closed && controls.worker == this) {
                        var view = controls.view;
                        view.updateStartButtons();
                        if (startOver) view.showRows(new Rows(run, List.of(), List.of()));
                        view.showState("trafficRunPanel.running", "accent", Integer.toString(run.timeScale()));
                    }
                });
                return desk.trafficRuns.play(prepared);
            }

            @Override
            protected void done() {
                if (!controls.closed) {
                    controls.view.finishTraffic(this);
                } else {
                    desk.close();
                }
            }
        };
        controls.worker.execute();
        refreshConsole.run();
    }

    private void configureTraffic() {
        try {
            var defaults = loadSettings.get();
            var selection = TrafficConfigurationPanel.edit(this, defaults,
                    controls.nextSettings == null ? defaults : controls.nextSettings,
                    desk.service.parkingLayout(), desk.service.transportStayLimit());
            if (selection != null) {
                controls.nextSettings = selection == defaults ? null : selection;
                configure.setToolTipText(t(controls.nextSettings == null ? "trafficConfig.usingDefaults" : "trafficConfig.usingCustom"));
            }
        } catch (RuntimeException error) {
            JOptionPane.showMessageDialog(this, UiText.error(error), t("trafficConfig.title"), JOptionPane.ERROR_MESSAGE);
        }
    }

    private void finishTraffic(SwingWorker<Boolean, Void> completed) {
        desk.trafficRuns.finish();
        controls.worker = null;
        updateStartButtons();
        try {
            if (completed.get()) {
                showState("trafficRunPanel.simulationComplete", "success");
            } else {
                showState("trafficRunPanel.simulationEndedWithVehiclesStillWaitingFor", "warning");
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            showState("trafficRunPanel.simulationInterrupted", "danger");
        } catch (ExecutionException error) {
            if (error.getCause() instanceof TrafficRunService.StartFailure failure) {
                String key = switch (failure.problem()) {
                    case NO_SAVED_RUN -> "trafficRunPanel.thereIsNoUnfinishedSimulationToRestart";
                    case ACTIVE_VISITS -> "trafficRunPanel.completeTheActiveVisitsBeforeStartingAutomatic";
                };
                showState(key, "danger");
            } else if (desk.recoveryRequired()) {
                showState("trafficRunPanel.simulationStoppedReopenTheConsoleAndResume", "danger");
            } else {
                showState("trafficRunPanel.stopReason", "danger", UiText.error(error.getCause()));
            }
        }
        refreshConsole.run();
    }

    private void updateStartButtons() {
        boolean enabled = controls.worker == null && !desk.recoveryRequired();
        boolean saved = desk.savedRun() != null;
        start.setEnabled(enabled);
        restart.setEnabled(enabled);
        configure.setEnabled(enabled);
        configure.setToolTipText(t(controls.nextSettings == null ? "trafficConfig.usingDefaults" : "trafficConfig.usingCustom"));
        restart.setVisible(saved);
        start.setText(saved ? t("trafficRunPanel.resumeLastRun") : controls.traffic == null
                ? t("trafficRunPanel.startSimulation") : t("trafficRunPanel.startNewRun"));
    }

    void close() {
        controls.closed = true;
        if (controls.worker != null) {
            var run = controls.traffic;
            if (run != null) run.requestStop();
        } else {
            desk.close();
        }
    }

    void refresh() {
        showRows(readRows());
    }

    void refreshClock() {
        var run = controls.traffic;
        if (run == null) return;
        if (run.isSaving()) showState("trafficRunPanel.savingRemainingSimulationData", "accent");
        time.setText(UiText.time(run.playbackTime()));
        Instant nextAt = run.nextEventTime();
        nextEvent.setText(nextAt == null ? "" : t("trafficRunPanel.nextEventAt") + UiText.time(nextAt));
        nextEvent.setVisible(nextAt != null);
    }

    static class Rows {
        final TrafficSimulation run;
        final List<List<String>> waiting;
        final List<List<String>> settled;

        Rows(TrafficSimulation run, List<List<String>> waiting, List<List<String>> settled) {
            this.run = run;
            this.waiting = waiting;
            this.settled = settled;
        }
    }

    Rows readRows() {
        return readRows(desk.service.entryQueueRequests());
    }

    Rows readRows(List<EntryQueueRequest> requests) {
        var run = controls.traffic;
        if (run == null) return new Rows(null, List.of(), List.of());
        Map<Long, ParkingSession> byId = new HashMap<>();
        desk.service.parkingSessions().forEach(session -> byId.put(session.id(), session));
        var entries = requests.stream()
                .filter(entry -> entry.id() >= controls.firstEntryId).toList();
        var waiting = entries.stream().filter(entry -> entry.waiting() || run.limitsOnSiteTraffic()
                        && entry.sessionId() != null && byId.get(entry.sessionId()) != null
                        && byId.get(entry.sessionId()).status() == ParkingSession.Status.RESERVED)
                .map(entry -> List.of(entry.request().licensePlate(), entry.gateCode(),
                        java.util.Objects.toString(entry.request().destinationHallCode(), "—"), UiText.time(entry.requestedAt()))).toList();
        var settled = entries.reversed().stream().filter(entry -> entry.sessionId() != null)
                .map(entry -> byId.get(entry.sessionId()))
                .filter(session -> session != null && session.settledCharge() != null)
                .map(TrafficRunPanel::settledVisit).toList();
        return new Rows(run, waiting, settled);
    }

    void showRows(Rows data) {
        refreshClock();
        if (data.run != controls.traffic) return;
        waitingRows.update(data.waiting);
        settledRows.update(data.settled);
        waitingCount.setText(waitingRows.getRowCount() + t("simulationPanel.vehicles"));
        settledCount.setText(settledRows.getRowCount() + t("trafficRunPanel.payments"));
    }

    private static List<String> settledVisit(ParkingSession session) {
        ParkingCharge charge = session.settledCharge();
        long minutes = charge.duration().toMinutes();
        return List.of(session.plate(), (minutes / 60) + t("trafficRunPanel.h") + (minutes % 60) + t("overview.min"),
                amount(charge.parkingFee()), amount(charge.penaltyTotal()), amount(charge.electronicPaymentAtExit()),
                amount(charge.automaticDebitAtExit()), amount(charge.monthlyParkingFee()),
                UiText.value("user", session.userType()), UiText.value("vehicle", session.request().vehicleType()),
                java.util.Objects.toString(session.request().destinationHallCode(), "—"));
    }

    private static String amount(BigDecimal value) {
        return "¥" + value.setScale(2).toPlainString();
    }

    private void showState(String key, String tone, Object... arguments) {
        controls.status = key;
        controls.tone = tone;
        controls.arguments = arguments;
        renderState();
    }

    private void renderState() {
        String message = t(controls.status, controls.arguments);
        state.setText(message);
        state.setForeground(color(controls.tone));
        state.setToolTipText(message);
    }

    public static class ReadOnlyTable extends AbstractTableModel {
        private final List<String> headers;
        private List<List<String>> rows = List.of();

        ReadOnlyTable(String... headers) {
            this.headers = List.of(headers);
        }

        void update(List<List<String>> next) {
            if (!rows.equals(next)) {
                rows = next;
                fireTableDataChanged();
            }
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return headers.size();
        }

        @Override
        public String getColumnName(int column) {
            return headers.get(column);
        }

        @Override
        public Object getValueAt(int row, int column) {
            return rows.get(row).get(column);
        }
    }
}
