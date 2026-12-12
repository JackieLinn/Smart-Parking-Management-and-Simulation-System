/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import static tiei.ajp.project.ui.UiText.t;

import tiei.ajp.project.model.PatrolAlert;
import tiei.ajp.project.model.PatrolMessage;
import tiei.ajp.project.model.PatrolOfficer;
import tiei.ajp.project.model.SecurityIncident;
import tiei.ajp.project.service.ParkingService.AccessibleSpaceCheck;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import java.time.Instant;

import static tiei.ajp.project.ui.ConsoleStyle.*;

/**
 * Shows the shared alert queue and the patrol actions available for the selected alert.
 */
public class SecurityPanel extends JPanel {
    private List<ConsoleAlerts.Row> alerts = List.of();
    private List<AccessibleSpaceCheck> accessibleChecks = List.of();
    private long runId;
    private final Dashboard owner;
    private final Incidents model = new Incidents();
    private final JTable table = new JTable(model);
    private final JComboBox<String> filter = new JComboBox<>(new String[]{t("securityPanel.pending"),
            t("securityPanel.processed"), t("securityPanel.allAlerts"), t("securityPanel.patrolQueue")});
    private final JLabel count = label("", 13, TEAL, true);
    private final JLabel empty = label(t("securityPanel.noAlertsInThisQueue"), 13, MUTED, false);
    private final JLabel title = label(t("securityPanel.incidentDetails"), 19, INK, true);
    private final JTextArea summary = new JTextArea(6, 20);
    private final JTextArea report = new JTextArea(2, 20);
    private final JPanel controls = clear(new GridBagLayout());
    private final JButton arrived = button(t("securityPanel.patrolArrived"), false);
    private final JButton notified = button(t("securityPanel.driverAskedToMove"), true);
    private final JButton review = button(t("securityPanel.requestOccupancyReview"), false);
    private final JButton uphold = button(t("securityPanel.confirmViolation"), true);
    private final JButton dismiss = button(t("securityPanel.waiveFine"), false);
    private final JButton followUp = button(t("securityPanel.submitFollowUp"), true);
    private final JButton checkAccessible = button(t("securityPanel.checkAccessible"), false);
    private final Map<Long, String> drafts = new HashMap<>();
    private SecurityIncident selected;
    private boolean rebinding;
    private boolean submittingPatrolAction;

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
        followUp.addActionListener(e -> reportFollowUp());
        checkAccessible.addActionListener(e -> checkAccessibleSpaces());
        refresh();
    }

    private JPanel queue() {
        JPanel panel = card(new BorderLayout(0, 12), 14);
        JPanel head = clear(new BorderLayout());
        JPanel heading = row(4);
        heading.add(label(t("securityPanel.alertQueue"), 18, INK, true));
        heading.add(count);
        head.add(heading, BorderLayout.WEST);
        filter.setName("security-filter");
        filter.getAccessibleContext().setAccessibleName(t("securityPanel.filterAlertsByStatus"));
        head.add(filter, BorderLayout.EAST);
        panel.add(head, BorderLayout.NORTH);
        styleTable(table);
        table.setName("security-events");
        table.getAccessibleContext().setAccessibleName(t("securityPanel.alertQueue"));
        table.setPreferredScrollableViewportSize(new Dimension(390, 245));
        panel.add(scroll(table));
        empty.setHorizontalAlignment(SwingConstants.CENTER);
        JPanel actions = clear(new BorderLayout());
        actions.add(empty, BorderLayout.NORTH);
        actions.add(wrappingRow(checkAccessible), BorderLayout.SOUTH);
        panel.add(actions, BorderLayout.SOUTH);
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
        JPanel actions = clear(new BorderLayout());
        actions.add(controls, BorderLayout.CENTER);
        actions.add(wrappingRow(followUp), BorderLayout.SOUTH);
        panel.add(actions, BorderLayout.SOUTH);
        return panel;
    }

    void refresh() {
        int mode = filter.getSelectedIndex();
        List<ConsoleAlerts.Row> visible = alerts.stream().filter(alert -> switch (mode) {
            case 0 -> alert.active();
            case 1 -> !alert.active();
            case 3 -> alert.patrol() != null && alert.patrol().report() == null;
            default -> true;
        }).toList();
        var previous = selectedRow();
        rebinding = true;
        try {
            if (!visible.equals(model.rows)) {
                model.rows = visible;
                model.fireTableDataChanged();
                if (!visible.isEmpty()) {
                    int index = 0;
                    if (previous != null) {
                        for (int i = 0; i < visible.size(); i++) {
                            if (visible.get(i).key().equals(previous.key())) {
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

    void selectPending() {
        if (filter.getSelectedIndex() == 0) refresh();
        else filter.setSelectedIndex(0);
    }

    void updateSnapshot(ConsoleAlerts snapshot, long runId, List<AccessibleSpaceCheck> accessibleChecks) {
        alerts = snapshot.rows();
        this.runId = runId;
        this.accessibleChecks = accessibleChecks;
    }

    private ConsoleAlerts.Row selectedRow() {
        int row = table.getSelectedRow();
        return row >= 0 && row < model.rows.size() ? model.rows.get(row) : null;
    }

    private void updateInspector() {
        var alert = selectedRow();
        var next = alert == null ? null : alert.incident();
        if (selected == null || next == null || selected.id() != next.id()) {
            if (selected != null && !report.getText().isBlank()) drafts.put(selected.id(), report.getText());
            else if (selected != null) drafts.remove(selected.id());
            report.setText(next == null ? "" : drafts.getOrDefault(next.id(), ""));
        }
        selected = next;
        var incident = selected;
        controls.setVisible(incident != null);
        var patrol = alert == null ? null : alert.patrol();
        boolean canReport = owner.desk.trafficRuns.allowsPatrolActions() && !submittingPatrolAction;
        followUp.setVisible(patrol != null && patrol.report() == null);
        followUp.setEnabled(canReport && !owner.desk.service.patrolOfficers().isEmpty());
        checkAccessible.setEnabled(canReport && !owner.desk.service.patrolOfficers().isEmpty());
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
        title.setText(alert == null ? t("securityPanel.incidentDetails")
                : (incident == null ? alert.type().label() : t("securityPanel.wrongspaceIncident") + incident.id())
                + "   ·   " + alert.status());
        String details = alert == null ? t("securityPanel.selectAlert")
                : incident == null ? alertDetails(alert) : incidentDetails(alert);
        if (!summary.getText().equals(details)) {
            summary.setText(details);
            summary.setCaretPosition(0);
        }
    }

    private String incidentDetails(ConsoleAlerts.Row alert) {
        var incident = alert.incident();
        var assignment = incident.assignment();
        StringBuilder result = new StringBuilder(t("securityPanel.plate")).append(alert.plate())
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

    private String alertDetails(ConsoleAlerts.Row alert) {
        StringBuilder details = new StringBuilder(t("securityPanel.alertLocation", alert.location()));
        details.append(t("securityPanel.detectedAt")).append(UiText.time(alert.detectedAt()));
        if (alert.plate() != null) details.append("\n").append(t("securityPanel.plate")).append(alert.plate());
        if (alert.component() != null) {
            details.append("\n").append(t("securityPanel.alertComponent", UiText.value("device", alert.component())));
        }
        if (alert.threshold() != null) {
            details.append("\n").append(t("securityPanel.alertOccupancy",
                    alert.threshold().occupiedSpaces(), alert.threshold().capacity()));
        }
        if (alert.resolvedAt() != null) {
            details.append("\n").append(t("securityPanel.alertResolvedAt", UiText.time(alert.resolvedAt())));
        }
        if (alert.patrol() != null) appendPatrolDetails(details, alert.patrol());
        return details.toString();
    }

    private void appendPatrolDetails(StringBuilder details, PatrolAlert alert) {
        details.append("\n\n").append(t("securityPanel.patrolNotifiedAt", UiText.time(alert.key().notifiedAt())));
        details.append("\n").append(t("securityPanel.patrolTask." + alert.key().type().name()));
        var followUp = alert.report();
        if (followUp == null) {
            details.append("\n").append(t("securityPanel.awaitingPatrolReport"));
            return;
        }
        String officer = owner.desk.service.patrolOfficers().stream().filter(item -> item.id() == followUp.officerId())
                .findFirst().map(SecurityPanel::officerLabel).orElse("#" + followUp.officerId());
        details.append("\n").append(t("securityPanel.patrolReportedAt", officer, UiText.time(followUp.reportedAt())));
        if (!followUp.notes().isBlank()) details.append("\n").append(followUp.notes());
    }

    private void reportFollowUp() {
        var row = selectedRow();
        if (row == null || row.patrol() == null || row.patrol().report() != null) return;
        long selectedRun = runId;
        var key = row.patrol().key();
        var officers = owner.desk.service.patrolOfficers();
        var officer = officerPicker(officers);
        var notes = new JTextArea(4, 28);
        notes.setLineWrap(true);
        notes.setWrapStyleWord(true);
        Object[] form = {t("securityPanel.patrolTask." + key.type().name()), t("securityPanel.reportingOfficer"),
                officer, t("securityPanel.patrolNotesOptional"), new JScrollPane(notes)};
        if (JOptionPane.showConfirmDialog(this, form, t("securityPanel.submitFollowUp"),
                JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
            long officerId = officers.get(officer.getSelectedIndex()).id();
            String text = notes.getText();
            runPatrolAction(selectedRun, at -> owner.desk.service.reportPatrolFollowUp(key, officerId, text, at),
                    t("securityPanel.patrolReportSubmitted"));
        }
    }

    private void checkAccessibleSpaces() {
        long selectedRun = runId;
        var checks = accessibleChecks;
        if (checks.isEmpty()) {
            JOptionPane.showMessageDialog(this, t("securityPanel.noOccupiedAccessibleSpaces"), t("securityPanel.checkAccessible"),
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        var entries = checks.stream().map(check -> t("securityPanel.accessibleOccupancy", owner.desk.space(check.spaceId()).code(),
                check.plate(), t(check.hasPermit() ? "securityPanel.validPermit"
                        : check.penalty() == null ? "securityPanel.permitMissing" : "securityPanel.violationRecorded"))).toArray(String[]::new);
        var visits = new JComboBox<>(entries);
        var officers = owner.desk.service.patrolOfficers();
        var officer = officerPicker(officers);
        var confirm = button(t("securityPanel.confirmAccessibleViolation"), true);
        var cancel = button(t("securityPanel.cancelCheck"), false);
        var pane = new JOptionPane(new Object[]{t("securityPanel.checkCurrentOccupancy"), visits,
                t("securityPanel.reportingOfficer"), officer}, JOptionPane.QUESTION_MESSAGE,
                JOptionPane.OK_CANCEL_OPTION, null, new Object[]{confirm, cancel}, cancel);
        confirm.addActionListener(e -> pane.setValue(confirm));
        cancel.addActionListener(e -> pane.setValue(cancel));
        confirm.setEnabled(canConfirm(checks.getFirst()));
        visits.addActionListener(e -> confirm.setEnabled(canConfirm(checks.get(visits.getSelectedIndex()))));
        var dialog = pane.createDialog(this, t("securityPanel.checkAccessible"));
        dialog.setVisible(true);
        dialog.dispose();
        if (confirm.equals(pane.getValue())) {
            var check = checks.get(visits.getSelectedIndex());
            long officerId = officers.get(officer.getSelectedIndex()).id();
            runPatrolAction(selectedRun, at -> owner.desk.service.verifyAccessibleSpace(check, officerId, at),
                    t("securityPanel.accessibleViolationSubmitted"));
        }
    }

    private static boolean canConfirm(AccessibleSpaceCheck check) {
        return !check.hasPermit() && check.penalty() == null;
    }

    private static JComboBox<String> officerPicker(List<PatrolOfficer> officers) {
        return new JComboBox<>(officers.stream().map(SecurityPanel::officerLabel).toArray(String[]::new));
    }

    private static String officerLabel(PatrolOfficer officer) {
        return t("securityPanel.officerChoice", officer.code(), officer.name());
    }

    private void runPatrolAction(long selectedRun, Consumer<Instant> action, String confirmation) {
        submittingPatrolAction = true;
        updateInspector();
        owner.desk.trafficRuns.submitPatrolAction(selectedRun, action).whenComplete((ignored, error) ->
                SwingUtilities.invokeLater(() -> {
                    submittingPatrolAction = false;
                    updateInspector();
                    Throwable cause = error instanceof CompletionException ? error.getCause() : error;
                    owner.note(cause == null ? confirmation : t("securityPanel.couldNotProcess") + UiText.error(cause), cause != null);
                    owner.refresh();
                }));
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
     * Displays the current filter?s alert rows.
     */
    public class Incidents extends AbstractTableModel {
        private final String[] HEADERS = {t("securityPanel.id"), t("securityPanel.alertType"), t("securityPanel.plate2"),
                t("securityPanel.locationColumn"), t("securityPanel.status")};
        private List<ConsoleAlerts.Row> rows = List.of();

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
            var alert = rows.get(row);
            return switch (col) {
                case 0 -> alert.incident() == null ? "—" : "#" + alert.incident().id();
                case 1 -> alert.type().label();
                case 2 -> alert.plate() == null ? "—" : alert.plate();
                case 3 -> alert.location();
                default -> alert.status();
            };
        }
    }
}
