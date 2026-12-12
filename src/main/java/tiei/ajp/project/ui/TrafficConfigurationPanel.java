/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.text.ParseException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.*;

import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.simulation.TrafficConfiguration;
import tiei.ajp.project.simulation.TrafficSettings;

import static tiei.ajp.project.ui.ConsoleStyle.*;
import static tiei.ajp.project.ui.UiText.t;

/**
 * Edits the traffic settings used when starting a new run.
 */
public class TrafficConfigurationPanel extends JPanel {
    private final TrafficSettings source;
    private final TrafficConfiguration base;
    private final Map<String, JSpinner> general = new LinkedHashMap<>();
    private final Map<String, JSpinner> zones = new LinkedHashMap<>();
    private final List<Map<String, JSpinner>> profiles = new ArrayList<>();
    private final JCheckBox overrideZones = new JCheckBox(t("trafficConfig.overrideZones"));

    private TrafficConfigurationPanel(TrafficSettings settings, ParkingLayout layout) {
        super(new BorderLayout(0, 8));
        source = settings;
        base = settings.configurationFor(layout);
        var hint = label("", 12, MUTED, false);
        wrapText(hint, t("trafficConfig.newRunOnly"));
        add(hint, BorderLayout.NORTH);
        var tabs = new JTabbedPane();
        tabs.addTab(t("trafficConfig.general"), generalTab(layout));
        tabs.addTab(t("trafficConfig.profiles"), profilesTab(settings.profileCodes()));
        add(tabs, BorderLayout.CENTER);
        setPreferredSize(new Dimension(630, 500));
    }

    static TrafficSettings edit(Component parent, TrafficSettings defaults, TrafficSettings current,
                                ParkingLayout layout, Duration transportStayLimit) {
        var panel = new TrafficConfigurationPanel(current, layout);
        Object[] buttons = {t("trafficConfig.apply"), t("trafficConfig.reset"), t("dialog.cancel")};
        while (true) {
            int answer = JOptionPane.showOptionDialog(parent, panel, t("trafficConfig.title"),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, buttons, buttons[0]);
            if (answer == 1) {
                panel = new TrafficConfigurationPanel(defaults, layout);
            } else if (answer != 0) {
                return null;
            } else {
                try {
                    var options = panel.configuration();
                    if (options.equals(defaults.configurationFor(layout))) return defaults;
                    var settings = panel.source.withConfiguration(options);
                    settings.validateFor(layout, transportStayLimit);
                    return settings;
                } catch (IllegalArgumentException | ParseException error) {
                    JOptionPane.showMessageDialog(parent, t("trafficConfig.invalid") + "\n" + error.getMessage(),
                            t("trafficConfig.title"), JOptionPane.ERROR_MESSAGE);
                }
            }
        }
    }

    private JScrollPane generalTab(ParkingLayout layout) {
        JPanel fields = clear(new GridBagLayout());
        addSetting(fields, general, "vehicles", base.vehicles(), base.profiles().size(), Integer.MAX_VALUE);
        addSetting(fields, general, "speed", base.timeScale(), 1, Integer.MAX_VALUE);
        addSetting(fields, general, "seed", base.randomSeed(), Long.MIN_VALUE, Long.MAX_VALUE);
        addSetting(fields, general, "travel", base.travelSeconds(), 1, Integer.MAX_VALUE);
        addSetting(fields, general, "cap", base.maxOnSite(), 0, Integer.MAX_VALUE);
        if (base.arrivalWindowSeconds() > 0) {
            addSetting(fields, general, "arrivalWindow", base.arrivalWindowSeconds(), 1,
                    Math.max(Integer.MAX_VALUE, base.arrivalWindowSeconds()));
        } else {
            addSetting(fields, general, "gapMin", base.minimumArrivalGap(), 1, Integer.MAX_VALUE);
            addSetting(fields, general, "gapMax", base.maximumArrivalGap(), 1, Integer.MAX_VALUE);
        }
        var note = label("", 12, MUTED, false);
        wrapText(note, t("trafficConfig.zoneHint"));
        var zoneControls = clear(new BorderLayout(0, 6));
        var zoneFields = clear(new GridBagLayout());
        overrideZones.setOpaque(false);
        overrideZones.setEnabled(!layout.zones().isEmpty());
        overrideZones.setSelected(!base.zonePercentages().isEmpty());
        int zoneCount = layout.zones().size();
        for (int i = 0; i < zoneCount; i++) {
            String code = layout.zones().get(i).code();
            int evenShare = 100 / zoneCount + (i < 100 % zoneCount ? 1 : 0);
            var input = spinner(base.zonePercentages().getOrDefault(code, evenShare), 0, 100);
            zones.put(code, input);
            addField(zoneFields, zones.size() - 1, t("trafficConfig.zonePercent", code), input);
        }
        overrideZones.addActionListener(event -> updateZoneControls());
        updateZoneControls();
        zoneControls.add(overrideZones, BorderLayout.NORTH);
        zoneControls.add(zoneFields, BorderLayout.CENTER);
        zoneControls.add(note, BorderLayout.SOUTH);
        var content = clear(new BorderLayout(0, 12));
        content.add(fields, BorderLayout.NORTH);
        content.add(zoneControls, BorderLayout.CENTER);
        return scroll(content);
    }

    private JPanel profilesTab(List<String> codes) {
        var list = new JComboBox<>(codes.toArray(String[]::new));
        var caption = label(t("trafficConfig.profile"), 12, MUTED, false);
        caption.setLabelFor(list);
        var cards = new CardLayout();
        var editors = clear(cards);
        for (int i = 0; i < codes.size(); i++) {
            var profile = base.profiles().get(i);
            var inputs = new LinkedHashMap<String, JSpinner>();
            profiles.add(inputs);
            JPanel fields = clear(new GridBagLayout());
            addSetting(fields, inputs, "minStay", profile.minStay(), 1, Integer.MAX_VALUE);
            addSetting(fields, inputs, "maxStay", profile.maxStay(), 1, Integer.MAX_VALUE);
            addSetting(fields, inputs, "declaredStay", profile.declaredStay(), 0, Integer.MAX_VALUE);
            addSetting(fields, inputs, "wrongParking", profile.wrongParking(), 0, 100);
            addSetting(fields, inputs, "accessibleViolation", profile.accessibleViolation(), 0, 100);
            addSetting(fields, inputs, "entryDelay", profile.entryDelay(), 0, 100);
            addSetting(fields, inputs, "entryDelaySeconds", profile.entryDelaySeconds(), 0, Integer.MAX_VALUE);
            addSetting(fields, inputs, "exitDelay", profile.exitDelay(), 0, 100);
            addSetting(fields, inputs, "exitDelaySeconds", profile.exitDelaySeconds(), 0, Integer.MAX_VALUE);
            addSetting(fields, inputs, "cameraFault", profile.cameraFault(), 0, 100);
            addSetting(fields, inputs, "sensorFault", profile.sensorFault(), 0, 100);
            addSetting(fields, inputs, "faultAfter", profile.faultAfterSeconds(), 0, Integer.MAX_VALUE);
            addSetting(fields, inputs, "faultDuration", profile.faultDurationSeconds(), 0, Integer.MAX_VALUE);
            var top = clear(new BorderLayout());
            top.add(fields, BorderLayout.NORTH);
            editors.add(scroll(top), codes.get(i));
        }
        list.addActionListener(event -> cards.show(editors, (String) list.getSelectedItem()));
        var panel = clear(new BorderLayout(0, 8));
        panel.add(wrappingRow(caption, list), BorderLayout.NORTH);
        panel.add(editors, BorderLayout.CENTER);
        return panel;
    }

    private void updateZoneControls() {
        for (var input : zones.values()) input.setEnabled(overrideZones.isSelected());
    }

    private TrafficConfiguration configuration() throws ParseException {
        var settings = values(general);
        var percentages = new LinkedHashMap<String, Integer>();
        if (overrideZones.isSelected()) {
            for (var value : values(zones).entrySet()) percentages.put(value.getKey(), value.getValue().intValue());
        }
        List<TrafficConfiguration.Profile> editedProfiles = new ArrayList<>(profiles.size());
        for (var profile : profiles) {
            var values = values(profile);
            editedProfiles.add(new TrafficConfiguration.Profile(integer(values, "minStay"), integer(values, "maxStay"),
                    integer(values, "declaredStay"), integer(values, "wrongParking"), integer(values, "accessibleViolation"),
                    integer(values, "entryDelay"), integer(values, "entryDelaySeconds"), integer(values, "exitDelay"),
                    integer(values, "exitDelaySeconds"), integer(values, "cameraFault"), integer(values, "sensorFault"),
                    integer(values, "faultAfter"), integer(values, "faultDuration")));
        }
        return new TrafficConfiguration(integer(settings, "speed"), integer(settings, "vehicles"), settings.get("seed"),
                integer(settings, "travel"), settings.getOrDefault("gapMin", (long) base.minimumArrivalGap()).intValue(),
                settings.getOrDefault("gapMax", (long) base.maximumArrivalGap()).intValue(),
                settings.getOrDefault("arrivalWindow", 0L), integer(settings, "cap"), percentages, editedProfiles);
    }

    private static int integer(Map<String, Long> values, String key) {
        return Math.toIntExact(values.get(key));
    }

    private static Map<String, Long> values(Map<String, JSpinner> fields) throws ParseException {
        var result = new LinkedHashMap<String, Long>();
        for (var field : fields.entrySet()) {
            field.getValue().commitEdit();
            result.put(field.getKey(), ((Number) field.getValue().getValue()).longValue());
        }
        return result;
    }

    private static void addSetting(JPanel panel, Map<String, JSpinner> inputs, String key,
                                   long value, long minimum, long maximum) {
        var input = spinner(value, minimum, maximum);
        input.setName("traffic-config-" + key);
        inputs.put(key, input);
        addField(panel, inputs.size() - 1, t("trafficConfig." + key), input);
    }

    private static JSpinner spinner(long value, long minimum, long maximum) {
        var input = new JSpinner(new SpinnerNumberModel(Long.valueOf(value), Long.valueOf(minimum),
                Long.valueOf(maximum), Long.valueOf(1)));
        var editor = new JSpinner.NumberEditor(input, "0");
        editor.getTextField().setColumns(12);
        input.setEditor(editor);
        return input;
    }

    private static void addField(JPanel panel, int row, String heading, JSpinner input) {
        var alignment = new GridBagConstraints();
        alignment.gridy = row;
        alignment.anchor = GridBagConstraints.LINE_START;
        alignment.insets = new Insets(3, 8, 3, 8);
        var caption = label(heading, 13, INK, false);
        caption.setLabelFor(input);
        panel.add(caption, alignment);
        alignment.gridx = 1;
        alignment.weightx = 1;
        alignment.fill = GridBagConstraints.HORIZONTAL;
        panel.add(input, alignment);
    }
}
