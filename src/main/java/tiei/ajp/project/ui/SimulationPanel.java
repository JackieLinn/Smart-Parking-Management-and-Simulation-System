/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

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
    private final JLabel selection = label("尚无进行中的行程", 14, INK, true);
    private final JButton advance = button("确认入场", true);
    private final JButton returnToSpace = button("返回分配车位", false);
    private final JButton otherSpace = button("停到其他车位…", false);
    private final JButton reserve = button("分配车位", true);
    private final JTextField plate = new JTextField(12);
    private final JComboBox<String> vehicle = new JComboBox<>(new String[]{"汽车", "摩托车", "大型车辆"});
    private final JComboBox<String> account = new JComboBox<>(new String[]{"临时用户", "订阅用户", "机场员工", "航司员工", "运输运营商"});
    private final JSpinner accountId = new JSpinner(new SpinnerNumberModel(1, 1, Integer.MAX_VALUE, 1));
    private final JSpinner stay = new JSpinner(new SpinnerNumberModel(60, 1, Integer.MAX_VALUE, 1));
    private final JCheckBox charging = new JCheckBox("需要充电");
    private final JCheckBox accessible = new JCheckBox("需要无障碍车位");
    private final JCheckBox permit = new JCheckBox("已核验无障碍许可");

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
        refresh();
    }

    private JPanel records() {
        JPanel panel = card(new BorderLayout(0, 12), 14);
        JPanel header = clear(new BorderLayout());
        header.add(label("在办行程", 18, INK, true), BorderLayout.WEST);
        header.add(count, BorderLayout.EAST);
        panel.add(header, BorderLayout.NORTH);
        styleTable(table);
        table.setName("simulation-visits");
        table.getAccessibleContext().setAccessibleName("在办停车行程");
        table.setPreferredScrollableViewportSize(new Dimension(430, 252));
        panel.add(scroll(table));
        JPanel footer = clear(new BorderLayout(0, 6));
        footer.add(selection, BorderLayout.NORTH);
        JPanel actions = row(4);
        actions.add(advance);
        actions.add(returnToSpace);
        actions.add(otherSpace);
        footer.add(actions);
        panel.add(footer, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel reservation() {
        JPanel panel = card(new BorderLayout(0, 8), 14);
        panel.add(label("车辆预约", 18, INK, true), BorderLayout.NORTH);
        JPanel fields = clear(new GridBagLayout());
        field(fields, "车牌号码", plate, 0);
        field(fields, "车辆类型", vehicle, 1);
        field(fields, "用户类型", account, 2);
        field(fields, "仿真账户编号", accountId, 3);
        field(fields, "预计停留（分钟）", stay, 4);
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
        field(fields, "车位设施", needs, 5);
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
        count.setText(active.size() + " 辆");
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
        boolean manual = !owner.desk.isTrafficRunning() && owner.desk.savedRun() == null;
        reserve.setEnabled(manual);
        advance.setEnabled(manual && session != null);
        returnToSpace.setEnabled(manual);
        otherSpace.setEnabled(manual);
        returnToSpace.setVisible(session != null && session.status() == ParkingSession.Status.LEFT_SPACE);
        otherSpace.setVisible(session != null && (session.status() == ParkingSession.Status.ENTERED
                || session.status() == ParkingSession.Status.LEFT_SPACE));
        selection.setText(session == null ? "尚无进行中的行程" : session.plate() + "   ·   " + UiText.phase(session.status()));
        advance.setText(session == null ? "确认入场" : switch (session.status()) {
            case RESERVED -> "确认入场";
            case ENTERED -> "停入分配车位";
            case PARKED -> "确认离开车位";
            case LEFT_SPACE -> "抵达出口";
            case AT_EXIT -> "确认结算";
            case PAID, EXITED -> "确认离场";
        });
    }

    private void reserve() {
        if (owner.desk.isTrafficRunning() || owner.desk.savedRun() != null) return;
        if (plate.getText().isBlank()) {
            owner.note("请填写车牌号码。", true);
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
            ParkingUser user = userType == UserType.OCCASIONAL ? null : new ParkingUser(id, "仿真账户 " + id, userType);
            ParkingRequest request = new ParkingRequest(plate.getText(), type, Duration.ofMinutes((Integer) stay.getValue()),
                    charging.isSelected(), accessible.isSelected(), permit.isSelected());
            pendingSelection = owner.desk.service.reserveSpaceForRequest(request, user, owner.desk.now());
            plate.setText("");
            owner.refresh();
            owner.note(request.licensePlate() + " 已分配车位。", false);
        } catch (ParseException ex) {
            owner.note("请检查输入的账户编号或停留时长。", true);
        } catch (IllegalStateException | IllegalArgumentException ex) {
            owner.note("分配失败 · " + ex.getMessage(), true);
        }
    }

    private void advance() {
        if (owner.desk.isTrafficRunning() || owner.desk.savedRun() != null) return;
        var s = selected();
        if (s == null) return;
        if (s.status() == ParkingSession.Status.AT_EXIT) {
            ParkingCharge charge = owner.desk.service.exitCharge(s.id());
            StringBuilder bill = new StringBuilder(s.plate())
                    .append("\n停车时长 ").append(charge.duration().toMinutes()).append(" 分钟")
                    .append("\n基础停车费 ¥").append(charge.baseParkingFee().toPlainString())
                    .append("\n优惠后停车费 ¥").append(charge.parkingFee().toPlainString());
            charge.penalties().forEach(penalty -> bill.append("\n").append(penalty.type())
                    .append(" ¥").append(penalty.amount().toPlainString()));
            bill.append("\n出口实付 ¥").append(charge.electronicPaymentAtExit().toPlainString())
                    .append("\n自动扣款 ¥").append(charge.automaticDebitAtExit().toPlainString())
                    .append("\n月结停车费 ¥").append(charge.monthlyParkingFee().toPlainString())
                    .append("\n\n确认本次结算？");
            if (JOptionPane.showConfirmDialog(this, bill, "出口结算", JOptionPane.OK_CANCEL_OPTION)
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
            owner.note("操作失败 · " + ex.getMessage(), true);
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
            owner.note("当前布局只有一个车位。", true);
            return;
        }
        String code = (String) JOptionPane.showInputDialog(this, "输入实际停入的车位编号",
                "车辆停入", JOptionPane.PLAIN_MESSAGE, null, null, example.get().code());
        if (code == null) return;
        owner.desk.spaces.stream().filter(space -> space.code().equalsIgnoreCase(code.strip())).findFirst()
                .ifPresentOrElse(space -> park(s, space.id()), () -> owner.note("配置中找不到车位 " + code.strip(), true));
    }

    private void park(ParkingSession session, long spaceId) {
        if (owner.desk.isTrafficRunning() || owner.desk.savedRun() != null) return;
        try {
            owner.desk.service.confirmParking(session.id(), spaceId, owner.desk.now());
            owner.refresh();
            owner.note(session.plate() + " 已停入 " + owner.desk.space(spaceId).code(), false);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            owner.note("停入失败 · " + ex.getMessage(), true);
        }
    }

    /**
     * Displays ongoing parking visits in a read-only table with separate columns for assigned and occupied
     * spaces.
     */
    public class Sessions extends AbstractTableModel {
        private static final String[] HEADERS = {"车牌", "行程阶段", "分配车位", "实际占用"};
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
