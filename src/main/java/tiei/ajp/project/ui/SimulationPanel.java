/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import static tiei.ajp.project.ui.UiText.t;

import tiei.ajp.project.model.ParkingRequest;
import tiei.ajp.project.model.ParkingCharge;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingUser;
import tiei.ajp.project.model.UserType;
import tiei.ajp.project.model.VehicleType;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.text.ParseException;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;

import static tiei.ajp.project.ui.ConsoleStyle.*;

/**
 * Sends operator-entered vehicle and device events to the parking service and presents the next action for
 * each visit.
 */
public class SimulationPanel extends JPanel {
    private Long pendingSelection;
    private final Dashboard owner;
    private final TrafficRunPanel traffic;
    private final Sessions model = new Sessions();
    private final JTable table = new JTable(model);
    private final JLabel count = label("", 13, TEAL, true);
    private final JLabel selection = label(t("simulationPanel.noActiveVisits"), 14, INK, true);
    private final JButton advance = button(t("simulationPanel.confirmEntry"), true);
    private final JButton returnToSpace = button(t("simulationPanel.returnToAssignedSpace"), false);
    private final JButton otherSpace = button(t("simulationPanel.parkInAnotherSpace"), false);
    private final JButton reserve = button(t("simulationPanel.assignSpace"), true);
    private final JTextField plate = new JTextField(12);
    private final JComboBox<String> vehicle = new JComboBox<>(new String[]{t("simulationPanel.car"), t("overviewData.motorcycle"), t("simulationPanel.largeVehicle")});
    private final JComboBox<String> account = new JComboBox<>(new String[]{t("simulationPanel.occasionalUser"), t("simulationPanel.subscriber"), t("overviewData.airportEmployee"), t("simulationPanel.airlineStaff"), t("simulationPanel.transportOperator")});
    private final JSpinner accountId = new JSpinner(new SpinnerNumberModel(1, 1, Integer.MAX_VALUE, 1));
    private final JSpinner stay = new JSpinner(new SpinnerNumberModel(60, 1, Integer.MAX_VALUE, 1));
    private final JCheckBox charging = new JCheckBox(t("simulationPanel.chargingRequired"));
    private final JCheckBox accessible = new JCheckBox(t("simulationPanel.accessibleSpaceRequired"));
    private final JCheckBox permit = new JCheckBox(t("simulationPanel.accessibilityPermitVerified"));

    SimulationPanel(Dashboard owner) {
        super(new BorderLayout());
        this.owner = owner;
        traffic = new TrafficRunPanel(owner.desk, owner::refresh);
        setOpaque(false);
        JPanel body = scrollBody(new BorderLayout(0, 12));
        body.add(traffic, BorderLayout.NORTH);
        body.add(responsiveColumns(records(), reservation(), 850, .61, 18), BorderLayout.CENTER);
        add(scroll(body));
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) updateActions();
        });
        advance.addActionListener(e -> advance());
        returnToSpace.addActionListener(e -> {
            var session = selected();
            if (session != null) park(session, session.spaceId());
        });
        otherSpace.addActionListener(e -> chooseObservedSpace());
        updateActions();
    }

    private JPanel records() {
        JPanel panel = card(new BorderLayout(0, 12), 14);
        JPanel header = clear(new BorderLayout());
        header.add(label(t("simulationPanel.activeVisits"), 18, INK, true), BorderLayout.WEST);
        header.add(count, BorderLayout.EAST);
        panel.add(header, BorderLayout.NORTH);
        styleTable(table);
        table.setName("simulation-visits");
        table.getAccessibleContext().setAccessibleName(t("simulationPanel.activeParkingVisits"));
        table.setPreferredScrollableViewportSize(new Dimension(430, 252));
        panel.add(scroll(table));
        JPanel footer = clear(new BorderLayout(0, 6));
        footer.add(selection, BorderLayout.NORTH);
        footer.add(wrappingRow(advance, returnToSpace, otherSpace));
        panel.add(footer, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel reservation() {
        JPanel panel = card(new BorderLayout(0, 8), 14);
        panel.add(label(t("simulationPanel.vehicleReservation"), 18, INK, true), BorderLayout.NORTH);
        JPanel fields = clear(new GridBagLayout());
        field(fields, t("simulationPanel.licensePlate"), plate, 0);
        field(fields, t("simulationPanel.vehicleType"), vehicle, 1);
        field(fields, t("simulationPanel.userType"), account, 2);
        field(fields, t("simulationPanel.simulationAccountId"), accountId, 3);
        field(fields, t("simulationPanel.expectedStayMinutes"), stay, 4);
        accountId.setEnabled(false);
        account.addActionListener(e -> accountId.setEnabled(account.getSelectedIndex() != 0));
        permit.setEnabled(false);
        accessible.addActionListener(e -> {
            permit.setEnabled(accessible.isSelected());
            if (!accessible.isSelected()) permit.setSelected(false);
        });
        JPanel needs = clear(new GridLayout(0, 1));
        needs.add(charging);
        needs.add(accessible);
        needs.add(permit);
        field(fields, t("simulationPanel.spaceFeatures"), needs, 5);
        reserve.addActionListener(e -> reserve());
        plate.addActionListener(e -> reserve());
        field(fields, "", reserve, 6);
        panel.add(fields);
        return panel;
    }

    private static void field(JPanel fields, String title, JComponent input, int row) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = row;
        c.anchor = GridBagConstraints.LINE_START;
        c.insets = new Insets(4, 0, 4, 8);
        JLabel caption = label(title, 13, MUTED, false);
        caption.setLabelFor(input);
        fields.add(caption, c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        fields.add(input, c);
    }

    void refresh() {
        traffic.refresh();
        showSessions(owner.desk.service.parkingSessions().stream()
                .filter(s -> s.status() != ParkingSession.Status.EXITED)
                .sorted(Comparator.comparingLong(ParkingSession::id).reversed()).toList());
    }

    TrafficRunPanel.Rows readTrafficRows() {
        return traffic.readRows();
    }

    void refreshClock() {
        traffic.refreshClock();
        updateActions();
    }

    void showSnapshot(TrafficRunPanel.Rows rows, List<ParkingSession> active) {
        traffic.showRows(rows);
        showSessions(active);
    }

    private void showSessions(List<ParkingSession> active) {
        var previous = selected();
        Long selectedId = pendingSelection != null ? pendingSelection : previous == null ? null : previous.id();
        if (!model.rows.equals(active)) {
            model.rows = active;
            model.fireTableDataChanged();
            if (!active.isEmpty()) {
                int index = 0;
                if (selectedId != null) {
                    for (int i = 0; i < active.size(); i++) {
                        if (active.get(i).id() == selectedId) {
                            index = i;
                            pendingSelection = null;
                            break;
                        }
                    }
                }
                table.setRowSelectionInterval(index, index);
            }
        } else if (!active.isEmpty()) {
            model.fireTableRowsUpdated(0, active.size() - 1);
        }
        count.setText(active.size() + t("simulationPanel.vehicles"));
        updateActions();
    }

    void close() {
        traffic.close();
    }

    private ParkingSession selected() {
        int index = table.getSelectedRow();
        return index < 0 || index >= model.rows.size() ? null : model.rows.get(index);
    }

    private void updateActions() {
        var session = selected();
        boolean manual = owner.desk.allowsManualActions();
        reserve.setEnabled(manual);
        advance.setEnabled(manual && session != null);
        returnToSpace.setEnabled(manual);
        otherSpace.setEnabled(manual);
        returnToSpace.setVisible(session != null && session.status() == ParkingSession.Status.LEFT_SPACE);
        otherSpace.setVisible(session != null && (session.status() == ParkingSession.Status.ENTERED
                || session.status() == ParkingSession.Status.LEFT_SPACE));
        selection.setText(session == null ? t("simulationPanel.noActiveVisits") : session.plate() + "   ·   " + UiText.phase(session.status()));
        advance.setText(session == null ? t("simulationPanel.confirmEntry") : switch (session.status()) {
            case RESERVED -> t("simulationPanel.confirmEntry");
            case ENTERED -> t("simulationPanel.parkInAssignedSpace");
            case PARKED -> t("simulationPanel.confirmSpaceDeparture");
            case LEFT_SPACE -> t("simulationPanel.reachExit");
            case AT_EXIT -> t("simulationPanel.confirmSettlement");
            case PAID, EXITED -> t("simulationPanel.confirmExit");
        });
    }

    private void reserve() {
        if (!owner.desk.allowsManualActions()) return;
        if (plate.getText().isBlank()) {
            owner.note(t("simulationPanel.enterALicensePlate"), true);
            plate.requestFocusInWindow();
            return;
        }
        try {
            stay.commitEdit();
            if (accountId.isEnabled()) accountId.commitEdit();
            VehicleType type = switch (vehicle.getSelectedIndex()) {
                case 1 -> VehicleType.MOTORCYCLE;
                case 2 -> VehicleType.LARGE_VEHICLE;
                default -> VehicleType.CAR;
            };
            UserType userType = switch (account.getSelectedIndex()) {
                case 1 -> UserType.SUBSCRIBER;
                case 2 -> UserType.AIRPORT_EMPLOYEE;
                case 3 -> UserType.AIRLINE_STAFF;
                case 4 -> UserType.TRANSPORT_OPERATOR;
                default -> UserType.OCCASIONAL;
            };
            long id = ((Number) accountId.getValue()).longValue();
            ParkingUser user = userType == UserType.OCCASIONAL ? null : new ParkingUser(id, t("simulationPanel.simulationAccount") + id, userType);
            ParkingRequest request = new ParkingRequest(plate.getText(), type, Duration.ofMinutes((Integer) stay.getValue()),
                    charging.isSelected(), accessible.isSelected(), permit.isSelected());
            pendingSelection = owner.desk.service.reserveSpaceForRequest(request, user, owner.desk.now());
            plate.setText("");
            owner.refresh();
            owner.note(request.licensePlate() + t("simulationPanel.allocatedASpace"), false);
        } catch (ParseException ex) {
            owner.note(t("simulationPanel.checkTheAccountIdAndExpectedStay"), true);
        } catch (IllegalStateException | IllegalArgumentException ex) {
            owner.note(t("simulationPanel.couldNotAllocateASpace") + UiText.error(ex), true);
        }
    }

    private void advance() {
        if (!owner.desk.allowsManualActions()) return;
        var s = selected();
        if (s == null) return;
        if (s.status() == ParkingSession.Status.AT_EXIT) {
            ParkingCharge charge = owner.desk.service.exitCharge(s.id());
            StringBuilder bill = new StringBuilder(s.plate())
                    .append(t("simulationPanel.parkingDuration")).append(charge.duration().toMinutes()).append(t("overview.min"))
                    .append(t("simulationPanel.baseFee")).append(charge.baseParkingFee().toPlainString())
                    .append(t("simulationPanel.discountedFee")).append(charge.parkingFee().toPlainString());
            charge.penalties().forEach(penalty -> bill.append("\n").append(UiText.value("penalty", penalty.type()))
                    .append(" ¥").append(penalty.amount().toPlainString()));
            bill.append(t("simulationPanel.paidAtExit")).append(charge.electronicPaymentAtExit().toPlainString())
                    .append(t("simulationPanel.automaticDebit")).append(charge.automaticDebitAtExit().toPlainString())
                    .append(t("simulationPanel.monthlyCharge")).append(charge.monthlyParkingFee().toPlainString())
                    .append(t("simulationPanel.confirmThisSettlement"));
            if (JOptionPane.showConfirmDialog(this, bill, t("simulationPanel.exitSettlement"), JOptionPane.OK_CANCEL_OPTION)
                    != JOptionPane.OK_OPTION) return;
        }
        var at = owner.desk.now();
        try {
            switch (s.status()) {
                case RESERVED -> owner.desk.service.confirmEntry(s.id(), at);
                case ENTERED -> owner.desk.service.confirmParking(s.id(), s.spaceId(), at);
                case PARKED -> owner.desk.service.confirmSpaceDeparture(s.id(), at);
                case LEFT_SPACE -> owner.desk.service.confirmExitArrival(s.id(), at);
                case AT_EXIT -> owner.desk.service.confirmPayment(s.id(), at);
                case PAID -> owner.desk.service.confirmExit(s.id(), at);
                case EXITED -> {
                    return;
                }
            }
            owner.refresh();
            owner.note(s.plate() + " · " + UiText.phase(owner.desk.service.findSession(s.id()).status()), false);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            owner.note(t("simulationPanel.actionFailed") + UiText.error(ex), true);
        }
    }

    /**
     * Prompts for the actual space code from the layout. The parking service checks whether that space is
     * already occupied.
     */
    private void chooseObservedSpace() {
        var s = selected();
        if (s == null) return;
        var example = owner.desk.spaces.stream().filter(space -> space.id() != s.spaceId()).findFirst();
        if (example.isEmpty()) {
            owner.note(t("simulationPanel.theCurrentLayoutHasOnlyOneSpace"), true);
            return;
        }
        String code = (String) JOptionPane.showInputDialog(this, t("simulationPanel.enterTheActualParkingSpaceCode"),
                t("overview.vehicleParked"), JOptionPane.PLAIN_MESSAGE, null, null, example.get().code());
        if (code == null) return;
        owner.desk.spaces.stream().filter(space -> space.code().equalsIgnoreCase(code.strip())).findFirst()
                .ifPresentOrElse(space -> park(s, space.id()), () -> owner.note(t("simulationPanel.noSpaceWithCode") + code.strip(), true));
    }

    private void park(ParkingSession session, long spaceId) {
        if (!owner.desk.allowsManualActions()) return;
        try {
            owner.desk.service.confirmParking(session.id(), spaceId, owner.desk.now());
            owner.refresh();
            owner.note(session.plate() + t("simulationPanel.parkedIn") + owner.desk.space(spaceId).code(), false);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            owner.note(t("simulationPanel.couldNotConfirmParking") + UiText.error(ex), true);
        }
    }

    /**
     * Displays ongoing parking visits in a read-only table with separate columns for assigned and occupied
     * spaces.
     */
    public class Sessions extends AbstractTableModel {
        private final String[] HEADERS = {t("securityPanel.plate2"), t("simulationPanel.visitStage"), t("simulationPanel.assignSpace"), t("simulationPanel.occupied")};
        private List<ParkingSession> rows = List.of();

        public int getRowCount() {
            return rows.size();
        }

        public int getColumnCount() {
            return HEADERS.length;
        }

        public String getColumnName(int column) {
            return HEADERS[column];
        }

        public Object getValueAt(int row, int col) {
            var s = rows.get(row);
            return switch (col) {
                case 0 -> s.plate();
                case 1 -> UiText.phase(s.status());
                case 2 -> owner.desk.space(s.spaceId()).code();
                default ->
                        s.status() == ParkingSession.Status.PARKED ? owner.desk.space(s.lastOccupancy().spaceId()).code() : "—";
            };
        }
    }
}
