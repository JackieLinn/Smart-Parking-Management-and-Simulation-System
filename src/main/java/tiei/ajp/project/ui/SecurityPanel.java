/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import static tiei.ajp.project.ui.UiText.t;

import tiei.ajp.project.model.PatrolMessage;
import tiei.ajp.project.model.SecurityIncident;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static tiei.ajp.project.ui.ConsoleStyle.*;

/**
 * Shows wrong-parking incidents, patrol reports, and review results. Actions are submitted through the
 * parking service.
 */
public class SecurityPanel extends JPanel {
    private List<SecurityIncident> incidents = List.of();
    private java.util.Map<Long, String> plates = java.util.Map.of();
    private final Dashboard owner;
    private final Incidents model = new Incidents();
    private final JTable table = new JTable(model);
    private final JComboBox<String> filter = new JComboBox<>(new String[]{t("securityPanel.pending"), t("securityPanel.processed"), t("securityPanel.allAlerts")});
    private final JLabel count = label("", 13, TEAL, true);
    private final JLabel empty = label(t("securityPanel.noAlertsInThisQueue"), 13, MUTED, false);
    private final JLabel title = label(t("securityPanel.incidentDetails"), 19, INK, true);
    private final JTextArea summary = new JTextArea(6, 20);
    private final JTextArea report = new JTextArea(2, 20);
    private final JButton arrived = button(t("securityPanel.patrolArrived"), false);
    private final JButton notified = button(t("securityPanel.driverAskedToMove"), true);
    private final JButton review = button(t("securityPanel.requestOccupancyReview"), false);
    private final JButton uphold = button(t("securityPanel.confirmViolation"), true);
    private final JButton dismiss = button(t("securityPanel.waiveFine"), false);
    private final Map<Long, String> drafts = new HashMap<>();
    private SecurityIncident selected;
    private boolean rebinding;

    SecurityPanel(Dashboard owner) {
        super(new BorderLayout());
        this.owner = owner;
        setOpaque(false);
        JPanel body = scrollBody(new BorderLayout());
        body.add(responsiveColumns(queue(), inspector(), 850, .54, 18), BorderLayout.NORTH);
        add(scroll(body));
        filter.addActionListener(e -> refresh());
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !rebinding) updateInspector();
        });
        arrived.addActionListener(e -> submitPatrol(PatrolMessage.Type.ARRIVED));
        notified.addActionListener(e -> submitPatrol(PatrolMessage.Type.DRIVER_NOTIFIED));
        review.addActionListener(e -> {
            if (selected != null)
                execute(() -> owner.desk.service.reportOccupancyUncertain(selected.id()), t("securityPanel.reviewRequested"));
        });
        uphold.addActionListener(e -> resolve(true));
        dismiss.addActionListener(e -> resolve(false));
        refresh();
    }

    private JPanel queue() {
        JPanel panel = card(new BorderLayout(0, 12), 14);
        JPanel head = clear(new BorderLayout());
        JPanel heading = row(4);
        heading.add(label(t("securityPanel.wrongspaceAlerts"), 18, INK, true));
        heading.add(count);
        head.add(heading, BorderLayout.WEST);
        filter.setName("security-filter");
        filter.getAccessibleContext().setAccessibleName(t("securityPanel.filterAlertsByStatus"));
        head.add(filter, BorderLayout.EAST);
        panel.add(head, BorderLayout.NORTH);
        styleTable(table);
        table.setName("security-events");
        table.getAccessibleContext().setAccessibleName(t("securityPanel.wrongspaceAlertQueue"));
        table.setPreferredScrollableViewportSize(new Dimension(390, 245));
        panel.add(scroll(table));
        empty.setHorizontalAlignment(SwingConstants.CENTER);
        panel.add(empty, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel inspector() {
        JPanel panel = card(new BorderLayout(0, 10), 14);
        panel.add(title, BorderLayout.NORTH);
        summary.setEditable(false);
        summary.setFont(BASE);
        summary.setForeground(INK);
        summary.setBackground(PAPER);
        summary.setLineWrap(true);
        summary.setWrapStyleWord(true);
        summary.getAccessibleContext().setAccessibleName(t("securityPanel.incidentAndPatrolDetails"));
        panel.add(scroll(summary));
        JPanel controls = clear(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(3, 0, 3, 0);
        JLabel caption = label(t("securityPanel.patrolNotesOptional"), 13, MUTED, false);
        caption.setLabelFor(report);
        controls.add(caption, c);
        report.setName("patrol-report");
        report.setFont(BASE);
        report.setLineWrap(true);
        report.setWrapStyleWord(true);
        c.gridy++;
        controls.add(new JScrollPane(report), c);
        JPanel patrol = wrappingRow(arrived, notified);
        c.gridy++;
        controls.add(patrol, c);
        JPanel reviews = wrappingRow(review, uphold, dismiss);
        c.gridy++;
        controls.add(reviews, c);
        panel.add(controls, BorderLayout.SOUTH);
        return panel;
    }

    void refresh() {
        showIncidents(incidents, plates);
    }

    void showIncidents(List<SecurityIncident> incidents, java.util.Map<Long, String> plates) {
        this.incidents = incidents;
        this.plates = plates;
        int mode = filter.getSelectedIndex();
        List<SecurityIncident> visible = incidents.stream()
                .filter(i -> mode == 2 || pending(i) == (mode == 0))
                .sorted(Comparator.comparingLong(SecurityIncident::id).reversed()).toList();
        rebinding = true;
        try {
            if (!visible.equals(model.rows)) {
                model.rows = visible;
                model.fireTableDataChanged();
                if (!visible.isEmpty()) {
                    int index = 0;
                    if (selected != null) {
                        for (int i = 0; i < visible.size(); i++) {
                            if (visible.get(i).id() == selected.id()) {
                                index = i;
                                break;
                            }
                        }
                    }
                    table.setRowSelectionInterval(index, index);
                }
            } else if (!visible.isEmpty()) {
                model.fireTableRowsUpdated(0, visible.size() - 1);
            }
        } finally {
            rebinding = false;
        }
        count.setText(visible.size() + t("securityPanel.alerts"));
        empty.setVisible(visible.isEmpty());
        updateInspector();
    }

    private static boolean pending(SecurityIncident incident) {
        // A vehicle may already have exited. Once a review is requested, settlement must wait for the outcome.
        return incident.isOpen() || incident.status() == SecurityIncident.Status.REVIEW_REQUIRED;
    }

    private void updateInspector() {
        int row = table.getSelectedRow();
        var next = row >= 0 && row < model.rows.size() ? model.rows.get(row) : null;
        if (selected == null || next == null || selected.id() != next.id()) {
            if (selected != null && !report.getText().isBlank()) drafts.put(selected.id(), report.getText());
            else if (selected != null) drafts.remove(selected.id());
            report.setText(next == null ? "" : drafts.getOrDefault(next.id(), ""));
        }
        selected = next;
        var incident = selected;
        boolean manual = owner.desk.allowsManualActions();
        boolean inReview = incident != null && incident.status() == SecurityIncident.Status.REVIEW_REQUIRED;
        boolean onDuty = manual && incident != null && incident.isOpen() && incident.assignment() != null
                && incident.assignment().completedAt() == null;
        arrived.setEnabled(onDuty && incident.messages().stream().noneMatch(m -> m.type() == PatrolMessage.Type.ARRIVED));
        notified.setEnabled(onDuty);
        report.setEnabled(onDuty);
        review.setVisible(!inReview);
        review.setEnabled(manual && incident != null && incident.isOpen());
        uphold.setVisible(inReview);
        uphold.setEnabled(manual);
        dismiss.setVisible(inReview);
        dismiss.setEnabled(manual);
        title.setText(incident == null ? t("securityPanel.incidentDetails") : t("securityPanel.wrongspaceIncident") + incident.id() + "   ·   " + UiText.incident(incident.status()));
        String details = incident == null ? t("securityPanel.aWrongspaceIncidentAppearsHereWhenA") : details(incident);
        if (!summary.getText().equals(details)) {
            summary.setText(details);
            summary.setCaretPosition(0);
        }
    }

    private String details(SecurityIncident incident) {
        var assignment = incident.assignment();
        StringBuilder result = new StringBuilder(t("securityPanel.plate")).append(plate(incident))
                .append(t("securityPanel.assignedSpace")).append(owner.desk.space(incident.assignedSpaceId()).code())
                .append(t("securityPanel.actualSpace")).append(owner.desk.space(incident.lastWrongSpaceId()).code())
                .append(t("securityPanel.detectedAt")).append(UiText.time(incident.detectedAt()))
                .append(t("securityPanel.patrolOfficer")).append(assignment == null ? t("securityPanel.awaitingDispatch") : "#" + assignment.officerId());
        if (incident.moveDeadline() != null) result.append(t("securityPanel.moveDeadline")).append(UiText.time(incident.moveDeadline()));
        if (incident.fine() != null) result.append(t("securityPanel.wrongspaceFine")).append(incident.fine().amount().toPlainString());
        for (var message : incident.messages()) {
            result.append("\n").append(UiText.time(message.sentAt())).append(t("format.detailSeparator"))
                    .append(message.type() == PatrolMessage.Type.ARRIVED ? t("securityPanel.patrolArrived") : t("securityPanel.driverNotified"));
            if (!message.text().isBlank()) {
                String text = switch (message.text()) {
                    case "Simulated patrol arrived" -> t("patrol.simulatedArrival");
                    case "Simulated driver notified" -> t("patrol.simulatedNotice");
                    default -> message.text();
                };
                result.append(t("format.detailSeparator")).append(text);
            }
        }
        if (incident.closedAt() != null) result.append(t("securityPanel.closedAt")).append(UiText.time(incident.closedAt()));
        return result.toString();
    }

    private String plate(SecurityIncident i) {
        return plates.getOrDefault(i.sessionId(), "—");
    }

    private void submitPatrol(PatrolMessage.Type type) {
        if (selected == null || selected.assignment() == null) return;
        long id = selected.id();
        var message = new PatrolMessage(selected.assignment().officerId(), type, report.getText().strip(), owner.desk.now());
        execute(() -> {
            owner.desk.service.reportPatrolMessage(id, message);
            drafts.remove(id);
            report.setText("");
        }, t("securityPanel.patrolReportSubmitted"));
    }

    private void resolve(boolean upholdFine) {
        if (selected == null) return;
        long id = selected.id();
        String decision = upholdFine ? t("securityPanel.confirmViolationAndApplyFine") : t("securityPanel.waiveFine");
        if (JOptionPane.showConfirmDialog(this, t("securityPanel.confirmReview", Long.toString(id), decision), t("securityPanel.occupancyReview"),
                JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
            execute(() -> owner.desk.service.completeOccupancyReview(id, upholdFine, owner.desk.now()), t("securityPanel.reviewComplete") + decision);
        }
    }

    private void execute(Runnable command, String confirmation) {
        if (!owner.desk.allowsManualActions()) return;
        try {
            command.run();
            owner.refresh();
            owner.note(confirmation, false);
        } catch (IllegalStateException | IllegalArgumentException e) {
            owner.note(t("securityPanel.couldNotProcess") + UiText.error(e), true);
        }
    }

    /**
     * Presents visible incidents in a read-only table and resolves plate and space details from the current
     * repository and layout.
     */
    public class Incidents extends AbstractTableModel {
        private final String[] HEADERS = {t("securityPanel.id"), t("securityPanel.plate2"), t("securityPanel.actualSpace2"), t("securityPanel.status")};
        private List<SecurityIncident> rows = List.of();

        public int getRowCount() {
            return rows.size();
        }

        public int getColumnCount() {
            return HEADERS.length;
        }

        public String getColumnName(int col) {
            return HEADERS[col];
        }

        public Object getValueAt(int row, int col) {
            var incident = rows.get(row);
            return switch (col) {
                case 0 -> "#" + incident.id();
                case 1 -> plate(incident);
                case 2 -> owner.desk.space(incident.lastWrongSpaceId()).code();
                default -> UiText.incident(incident.status());
            };
        }
    }
}
