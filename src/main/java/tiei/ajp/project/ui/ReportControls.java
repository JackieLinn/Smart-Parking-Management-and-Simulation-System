/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import javax.swing.*;

import tiei.ajp.project.repository.ReportingStore.ReportRun;

import static tiei.ajp.project.ui.ConsoleStyle.*;
import static tiei.ajp.project.ui.UiText.t;

/**
 * Builds shared labels, fields and run selectors for the reporting pages.
 */
public class ReportControls {
    private ReportControls() {
    }

    static ListCellRenderer<? super ReportRun> runRenderer() {
        return new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean focused) {
                if (value instanceof ReportRun report) {
                    String name = switch (report.name()) {
                        case "Automatic traffic" -> t("report.runAutomatic");
                        case "Manual parking" -> t("report.runManual");
                        default -> report.name();
                    };
                    value = t("report.runLabel", Long.toString(report.id()), name);
                }
                return super.getListCellRendererComponent(list, value, index, selected, focused);
            }
        };
    }

    static JPanel field(String name, JComponent control, JComponent labelled) {
        JLabel caption = label(name, 12, MUTED, false);
        caption.setLabelFor(labelled);
        labelled.getAccessibleContext().setAccessibleName(name);
        JPanel box = clear(new BorderLayout(0, 3));
        box.add(caption, BorderLayout.NORTH);
        box.add(control);
        return box;
    }

}
