/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.table.AbstractTableModel;
import tiei.ajp.project.model.ParkingSession;

import static tiei.ajp.project.ui.ConsoleStyle.*;
import static tiei.ajp.project.ui.UiText.t;

/**
 * Displays traffic controls, active visits, entry queues, settlements and routes for the selected visit.
 */
public class SimulationPanel extends JPanel {
    private final ParkingDesk desk;
    private final TrafficRunPanel traffic;
    private final Visits visits;
    private final JTable table;
    private final JButton route = button(t("route.view"), false);
    private final JLabel count = label("", 12, MUTED, false);
    private long shownRun;

    SimulationPanel(Dashboard owner) {
        super(new BorderLayout());
        setOpaque(false);
        desk = owner.desk;
        visits = new Visits(desk);
        table = new JTable(visits);
        traffic = new TrafficRunPanel(desk, owner::refresh);
        JPanel body = scrollBody(new BorderLayout(0, 12));
        body.add(traffic, BorderLayout.NORTH);
        body.add(activeVisits(), BorderLayout.CENTER);
        add(scroll(body));
    }

    private JPanel activeVisits() {
        JPanel panel = card(new BorderLayout(0, 12), 14);
        route.setName("simulation-view-route");
        route.setEnabled(false);
        route.addActionListener(event -> openRoute());
        panel.add(wrappingRow(label(t("simulationPanel.activeVisits"), 18, INK, true), count, route), BorderLayout.NORTH);
        styleTable(table);
        table.setName("simulation-visits");
        table.getAccessibleContext().setAccessibleName(t("simulationPanel.activeParkingVisits"));
        table.setPreferredScrollableViewportSize(new Dimension(430, 252));
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) updateRouteButton();
        });
        panel.add(scroll(table));
        return panel;
    }

    /**
     * Captures the run's current traffic rows and the data required to show active visits.
     *
     * @param runId the simulation run identifier
     * @return the active visits and traffic rows for the run view
     */
    Snapshot readSnapshot(long runId) {
        var requests = desk.service.entryQueueRequests();
        var active = desk.service.activeParkingSessions().stream()
                .sorted(Comparator.comparingLong(ParkingSession::id).reversed()).map(ParkingSession::snapshot).toList();
        var bySession = new HashMap<Long, String>();
        for (var visit : active) bySession.put(visit.id(), null);
        for (var request : requests) {
            if (request.sessionId() != null) bySession.replace(request.sessionId(), request.gateCode());
        }
        var rows = active.stream().map(visit -> new VisitRow(visit, bySession.get(visit.id()))).toList();
        return new Snapshot(runId, traffic.readRows(requests), rows);
    }

    void refreshClock() {
        traffic.refreshClock();
    }

    void showSnapshot(Snapshot snapshot) {
        traffic.showRows(snapshot.traffic());
        var selected = shownRun == snapshot.runId() ? selectedVisit() : null;
        shownRun = snapshot.runId();
        visits.rows = snapshot.visits();
        visits.fireTableDataChanged();
        if (selected != null) {
            for (int row = 0; row < visits.rows.size(); row++) {
                if (visits.rows.get(row).session().id() == selected.session().id()) {
                    table.setRowSelectionInterval(row, row);
                    break;
                }
            }
        }
        updateRouteButton();
        count.setText(visits.rows.size() + t("simulationPanel.vehicles"));
    }

    private VisitRow selectedVisit() {
        int index = table.getSelectedRow();
        return index < 0 || index >= visits.rows.size() ? null : visits.rows.get(index);
    }

    private void updateRouteButton() {
        var selected = selectedVisit();
        route.setEnabled(selected != null && selected.entryGate() != null
                && desk.service.parkingLayout().drivingRoute(selected.entryGate(), selected.session().spaceId()) != null);
    }

    private void openRoute() {
        var selected = selectedVisit();
        if (selected == null || shownRun != desk.service.runId()) return;
        var layout = desk.service.parkingLayout();
        var session = selected.session();
        var directions = layout.drivingRoute(selected.entryGate(), session.spaceId());
        if (directions != null) {
            ParkingRouteDialog.open(this, layout, directions, session.plate(),
                    desk.lane(session.spaceId()), desk.space(session.spaceId()).code());
        }
    }

    void close() {
        traffic.close();
    }

    public record VisitRow(ParkingSession session, String entryGate) {}

    public record Snapshot(long runId, TrafficRunPanel.Rows traffic, List<VisitRow> visits) {}

    public static class Visits extends AbstractTableModel {
        private final ParkingDesk desk;
        private final String[] headers = {t("securityPanel.plate2"), t("simulationPanel.visitStage"),
                t("report.assignedSpace"), t("simulationPanel.occupied")};
        private List<VisitRow> rows = List.of();

        Visits(ParkingDesk desk) {
            this.desk = desk;
        }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return headers.length; }
        @Override public String getColumnName(int column) { return headers[column]; }

        @Override
        public Object getValueAt(int row, int column) {
            ParkingSession visit = rows.get(row).session();
            return switch (column) {
                case 0 -> visit.plate();
                case 1 -> UiText.phase(visit.status());
                case 2 -> desk.space(visit.spaceId()).code();
                case 3 -> visit.status() == ParkingSession.Status.PARKED
                        ? desk.space(visit.lastOccupancy().spaceId()).code() : "—";
                default -> "";
            };
        }
    }
}
