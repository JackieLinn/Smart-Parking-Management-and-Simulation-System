/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.List;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.table.AbstractTableModel;
import tiei.ajp.project.model.ParkingSession;

import static tiei.ajp.project.ui.ConsoleStyle.*;
import static tiei.ajp.project.ui.UiText.t;

public class SimulationPanel extends JPanel {
    private final TrafficRunPanel traffic;
    private final Visits visits;
    private final JLabel count = label("", 12, MUTED, false);

    SimulationPanel(Dashboard owner) {
        super(new BorderLayout());
        setOpaque(false);
        visits = new Visits(owner.desk);
        traffic = new TrafficRunPanel(owner.desk, owner::refresh);
        JPanel body = scrollBody(new BorderLayout(0, 12));
        body.add(traffic, BorderLayout.NORTH);
        body.add(activeVisits(), BorderLayout.CENTER);
        add(scroll(body));
    }

    private JPanel activeVisits() {
        JPanel panel = card(new BorderLayout(0, 12), 14);
        JPanel header = clear(new BorderLayout());
        header.add(label(t("simulationPanel.activeVisits"), 18, INK, true), BorderLayout.WEST);
        header.add(count, BorderLayout.EAST);
        panel.add(header, BorderLayout.NORTH);
        JTable table = new JTable(visits);
        styleTable(table);
        table.setName("simulation-visits");
        table.getAccessibleContext().setAccessibleName(t("simulationPanel.activeParkingVisits"));
        table.setPreferredScrollableViewportSize(new Dimension(430, 252));
        panel.add(scroll(table));
        return panel;
    }

    TrafficRunPanel.Rows readTrafficRows() {
        return traffic.readRows();
    }

    void refreshClock() {
        traffic.refreshClock();
    }

    void showSnapshot(TrafficRunPanel.Rows rows, List<ParkingSession> active) {
        traffic.showRows(rows);
        visits.rows = active;
        visits.fireTableDataChanged();
        count.setText(active.size() + t("simulationPanel.vehicles"));
    }

    void close() {
        traffic.close();
    }

    public static class Visits extends AbstractTableModel {
        private final ParkingDesk desk;
        private final String[] headers = {t("securityPanel.plate2"), t("simulationPanel.visitStage"),
                t("report.assignedSpace"), t("simulationPanel.occupied")};
        private List<ParkingSession> rows = List.of();

        Visits(ParkingDesk desk) {
            this.desk = desk;
        }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return headers.length; }
        @Override public String getColumnName(int column) { return headers[column]; }

        @Override
        public Object getValueAt(int row, int column) {
            ParkingSession visit = rows.get(row);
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
