/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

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
    private final JButton start = button("开始仿真", true);
    private final JLabel state = label("尚未开始", 13, MUTED, false);
    private final JLabel time = mono("—", 13, INK);
    private final JLabel nextEvent = label("", 12, MUTED, false);
    private final JLabel waitingCount = label("0 辆", 12, MUTED, false);
    private final JLabel settledCount = label("0 笔", 12, MUTED, false);
    private final ReadOnlyTable waitingRows = new ReadOnlyTable("车牌", "入口", "目的 Hall", "到达时间");
    private final ReadOnlyTable settledRows = new ReadOnlyTable("车牌", "停车时长", "停车费", "罚款", "出口实付",
            "自动扣款", "月结", "用户类别", "车型", "目的 Hall");
    private TrafficSimulation traffic;
    private SwingWorker<Boolean, Void> worker;
    private long firstEntryId;
    private boolean closed;

    TrafficRunPanel(ParkingDesk desk, Runnable refreshConsole) {
        this(desk, refreshConsole, TrafficSettings::loadDefault);
    }

    TrafficRunPanel(ParkingDesk desk, Runnable refreshConsole, Supplier<TrafficSettings> loadSettings) {
        super(new BorderLayout(0, 10));
        this.desk = desk;
        this.refreshConsole = refreshConsole;
        this.loadSettings = loadSettings;
        setOpaque(false);

        JPanel header = card(new BorderLayout(12, 0), 12);
        start.setName("traffic-start");
        if (desk.savedRun() != null) start.setText("继续上次仿真");
        start.addActionListener(event -> startTraffic());
        state.setName("traffic-status");
        time.setName("traffic-clock");
        JPanel summary = row(8);
        summary.add(state);
        JLabel timeLabel = label("仿真时间", 12, MUTED, false);
        timeLabel.setLabelFor(time);
        summary.add(timeLabel);
        summary.add(time);
        nextEvent.setVisible(false);
        JPanel timing = new JPanel(new BorderLayout());
        timing.setOpaque(false);
        timing.add(summary, BorderLayout.NORTH);
        timing.add(nextEvent, BorderLayout.SOUTH);
        header.add(label("自动车流", 18, INK, true), BorderLayout.WEST);
        header.add(timing, BorderLayout.CENTER);
        header.add(start, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);
        JPanel waiting = tablePanel("入口等待", waitingCount, "traffic-waiting", waitingRows, 360);
        JPanel settled = tablePanel("已结算行程", settledCount, "traffic-settled", settledRows, 540);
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

    private void startTraffic() {
        if (worker != null || closed) {
            return;
        }
        try {
            boolean active = desk.service.parkingSessions().stream()
                    .anyMatch(session -> session.status() != ParkingSession.Status.EXITED);
            List<EntryQueueRequest> priorEntries = desk.service.entryQueueRequests();
            var saved = desk.savedRun();
            if (saved == null && (active || priorEntries.stream().anyMatch(EntryQueueRequest::waiting))) {
                showState("请先完成现有行程，再开始自动仿真。", AMBER);
                return;
            }
            TrafficSettings settings = saved == null ? loadSettings.get() : TrafficSettings.fromSnapshot(saved.config());
            desk.prepareTrafficClock(settings);
            traffic = new TrafficSimulation(desk.service.parkingLayout(), desk.service, desk.nextTrafficStart(), settings,
                    desk.simulationClock, desk.devices, saved);
            firstEntryId = desk.service.database() != null || priorEntries.isEmpty() ? 1 : priorEntries.getLast().id() + 1;
            desk.clearSavedRun();
        } catch (RuntimeException error) {
            showState("无法开始仿真：" + error.getMessage(), CORAL);
            return;
        }

        TrafficSimulation run = traffic;
        desk.startTraffic(run);
        start.setEnabled(false);
        showState("运行中（" + traffic.timeScale() + " 倍）", TEAL);
        worker = new SwingWorker<>() {
            @Override
            protected Boolean doInBackground() throws InterruptedException {
                return run.runAtConfiguredSpeed();
            }

            @Override
            protected void done() {
                if (!closed) {
                    finishTraffic(this);
                } else {
                    desk.close();
                }
            }
        };
        worker.execute();
        refreshConsole.run();
    }

    private void finishTraffic(SwingWorker<Boolean, Void> completed) {
        desk.finishTraffic();
        worker = null;
        start.setEnabled(true);
        start.setText("开始新一轮");
        try {
            if (completed.get()) {
                showState("本轮仿真已完成", GREEN);
            } else {
                showState("仿真结束，仍有车辆等待空位", AMBER);
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            showState("仿真已中断", CORAL);
        } catch (ExecutionException error) {
            showState("仿真停止：" + error.getCause().getMessage(), CORAL);
        }
        refreshConsole.run();
    }

    void close() {
        closed = true;
        if (worker != null) {
            traffic.requestStop();
        } else {
            desk.close();
        }
    }

    void refresh() {
        if (traffic == null) {
            return;
        }
        time.setText(UiText.time(traffic.playbackTime()));
        Instant nextAt = traffic.nextEventTime();
        nextEvent.setText(nextAt == null ? "" : "下一事件预计 " + UiText.time(nextAt));
        nextEvent.setVisible(nextAt != null);
        Map<Long, ParkingSession> byId = new HashMap<>();
        desk.service.parkingSessions().forEach(session -> byId.put(session.id(), session));
        List<EntryQueueRequest> entries = desk.service.entryQueueRequests().stream()
                .filter(entry -> entry.id() >= firstEntryId).toList();
        waitingRows.update(entries.stream().filter(EntryQueueRequest::waiting)
                .map(entry -> List.of(entry.request().licensePlate(), entry.gateCode(),
                        entry.request().destinationHallCode(), UiText.time(entry.requestedAt()))).toList());
        settledRows.update(entries.reversed().stream().filter(entry -> entry.sessionId() != null)
                .map(entry -> byId.get(entry.sessionId()))
                .filter(session -> session != null && session.settledCharge() != null)
                .map(TrafficRunPanel::settledVisit).toList());
        waitingCount.setText(waitingRows.getRowCount() + " 辆");
        settledCount.setText(settledRows.getRowCount() + " 笔");
    }

    private static List<String> settledVisit(ParkingSession session) {
        ParkingCharge charge = session.settledCharge();
        long minutes = charge.duration().toMinutes();
        return List.of(session.plate(), (minutes / 60) + " 小时 " + (minutes % 60) + " 分钟",
                amount(charge.parkingFee()), amount(charge.penaltyTotal()), amount(charge.electronicPaymentAtExit()),
                amount(charge.automaticDebitAtExit()), amount(charge.monthlyParkingFee()),
                session.userType().name(), session.request().vehicleType().name(),
                session.request().destinationHallCode());
    }

    private static String amount(BigDecimal value) {
        return "¥" + value.setScale(2).toPlainString();
    }

    private void showState(String message, Color color) {
        state.setText(message);
        state.setForeground(color);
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
