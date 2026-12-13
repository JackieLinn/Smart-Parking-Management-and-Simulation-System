/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

import tiei.ajp.project.application.ParkingReportingService;
import tiei.ajp.project.repository.ReportingStore.ReportRun;
import tiei.ajp.project.repository.ReportingStore.VehicleHistory;

import static tiei.ajp.project.ui.ConsoleStyle.*;
import static tiei.ajp.project.ui.UiText.t;

/**
 * Looks up the visits and monthly financial records for one plate in a selected run.
 */
public class VehicleHistoryDialog extends JDialog {
    private final JComboBox<String> plate = new JComboBox<>();
    private final JButton search = button(t("statisticsPanel.search"), true);
    private final JLabel status = label("", 12, MUTED, false);
    private final DefaultTableModel visits = readOnly("vehicleHistory.visit", "vehicleHistory.account",
            "vehicleHistory.userType", "vehicleHistory.entered", "vehicleHistory.exited",
            "vehicleHistory.parkingFee", "vehicleHistory.bill");
    private final DefaultTableModel payments = readOnly("vehicleHistory.record", "finance.type",
            "vehicleHistory.month", "finance.amount", "vehicleHistory.paidAt");
    private final ParkingReportingService reports;
    private final ReportRun run;
    private SwingWorker<Result, Void> worker;
    private Result displayed = new Result(List.of(), "", new VehicleHistory(List.of(), List.of()));
    private boolean refreshAfterRun;

    VehicleHistoryDialog(JPanel owner, ParkingReportingService reports, ReportRun run, BooleanSupplier runIsLive) {
        super(SwingUtilities.getWindowAncestor(owner), t("vehicleHistory.title") + " · #" + run.id(),
                ModalityType.APPLICATION_MODAL);
        this.reports = reports;
        this.run = run;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        plate.setEditable(true);
        if (plate.getEditor().getEditorComponent() instanceof JTextField input) input.setColumns(16);
        plate.setName("vehicle-history-plate");
        search.setName("vehicle-history-search");
        search.addActionListener(event -> load(plateInput().strip(), true));
        refreshAfterRun = runIsLive.getAsBoolean();
        var refresh = new Timer(3000, event -> {
            boolean running = runIsLive.getAsBoolean();
            refreshAfterRun |= running;
            if (refreshAfterRun && worker == null && !plate.isPopupVisible()) {
                refreshAfterRun = running;
                load(displayed.plate(), false);
            }
        });
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent event) {
                refresh.start();
            }

            @Override
            public void windowClosed(WindowEvent event) {
                refresh.stop();
                if (worker != null) worker.cancel(false);
            }
        });

        JPanel body = card(new BorderLayout(0, 10), 12);
        body.add(wrappingRow(ReportControls.field(t("vehicleHistory.plate"), plate, plate), search), BorderLayout.NORTH);
        var tables = clear(new GridLayout(2, 1, 0, 10));
        tables.add(tableCard("vehicleHistory.visits", "vehicle-history-visits", visits, 80, 95, 122, 108, 108, 108, 95));
        tables.add(tableCard("vehicleHistory.monthly", "vehicle-history-payments", payments, 90, 185, 107, 110, 134));
        body.add(tables, BorderLayout.CENTER);
        body.add(status, BorderLayout.SOUTH);
        setContentPane(body);
        pack();
        setLocationRelativeTo(owner);
        load("", true);
    }

    private static DefaultTableModel readOnly(String... labels) {
        Object[] headers = java.util.Arrays.stream(labels).map(UiText::t).toArray();
        return new DefaultTableModel(headers, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
    }

    private static JPanel tableCard(String title, String name, DefaultTableModel model, int... widths) {
        JPanel section = card(new BorderLayout(0, 6), 10);
        section.add(label(t(title), 15, INK, true), BorderLayout.NORTH);
        var table = new JTable(model);
        table.setName(name);
        table.getAccessibleContext().setAccessibleName(t(title));
        styleTable(table);
        for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        table.setPreferredScrollableViewportSize(new Dimension(735, 120));
        section.add(scroll(table));
        return section;
    }

    private String plateInput() {
        return Objects.toString(plate.getEditor().getItem(), "");
    }

    /**
     * Reads repeat plates and any requested history in the background for this dialog's run.
     *
     * @param selected the requested plate, or an empty string to load just the dropdown
     * @param manual whether this load blocks input and shows the loading status
     */
    private void load(String selected, boolean manual) {
        if (manual) {
            var previous = worker;
            worker = null;
            if (previous != null) previous.cancel(false);
            search.setEnabled(false);
            plate.setEnabled(false);
            wrapText(status, t("statisticsPanel.loadingReport"));
        }
        worker = new SwingWorker<>() {
            @Override
            protected Result doInBackground() {
                var plates = reports.repeatVisitPlates(run);
                var history = selected.isEmpty() ? new VehicleHistory(List.of(), List.of()) : reports.vehicleHistory(run, selected);
                return new Result(plates, selected, history);
            }

            @Override
            protected void done() {
                if (worker != this || !isDisplayable()) return;
                worker = null;
                try {
                    display(get(), manual);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException error) {
                    wrapText(status, t("statisticsPanel.reportFailed") + UiText.error(error.getCause()));
                } finally {
                    if (manual) {
                        plate.setEnabled(true);
                        search.setEnabled(true);
                    }
                }
            }
        };
        worker.execute();
    }

    /**
     * Updates the dropdown and result tables while preserving a plate being entered during an automatic refresh.
     *
     * @param result the retrieved vehicle history and repeat-plate list
     * @param manual whether the result is from an explicit lookup or the initial load
     */
    private void display(Result result, boolean manual) {
        String input = plateInput();
        boolean preserveInput = !manual && !input.equals(displayed.plate());
        boolean updatedPlates = !result.plates().equals(displayed.plates());
        if (updatedPlates) {
            var model = new DefaultComboBoxModel<>(result.plates().toArray(String[]::new));
            model.setSelectedItem(null);
            plate.setModel(model);
        }
        String selection = preserveInput ? input : result.plate();
        if (manual || updatedPlates || !selection.equals(input))
            plate.setSelectedItem(selection.isEmpty() ? null : selection);

        if (!displayed.history().equals(result.history())) updateTables(result.history());
        displayed = result;
        if (result.plate().isEmpty()) {
            wrapText(status, t(result.plates().isEmpty() ? "vehicleHistory.noRepeatPlates" : "vehicleHistory.selectPlate"));
        } else {
            wrapText(status, result.history().visits().isEmpty() ? t("vehicleHistory.noVisits")
                    : t("vehicleHistory.found", result.history().visits().size()));
        }
    }

    private void updateTables(VehicleHistory history) {
        visits.setRowCount(0);
        payments.setRowCount(0);
        for (var visit : history.visits()) {
            visits.addRow(new Object[]{id(visit.id()), id(visit.userId()), UiText.value("user", visit.userType()),
                    UiText.time(visit.enteredAt()), UiText.time(visit.exitedAt()),
                    visit.parkingFee() == null ? "—" : FinancePanel.money(visit.currency(), visit.parkingFee()),
                    id(visit.billId())});
        }
        for (var payment : history.monthlyPayments()) {
            payments.addRow(new Object[]{id(payment.id()), t("finance.type." + payment.type()), payment.month(),
                    FinancePanel.money(payment.currency(), payment.amount()), UiText.time(payment.paidAt())});
        }
    }

    private static String id(Long id) {
        return id == null ? "—" : "#" + id;
    }

    private record Result(List<String> plates, String plate, VehicleHistory history) {
    }
}
