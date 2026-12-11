/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import static tiei.ajp.project.ui.UiText.t;

import java.awt.*;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.swing.*;

import static tiei.ajp.project.ui.ConsoleStyle.*;

/**
 * Displays a zone's capacity, occupied and free space counts, and occupancy thresholds. Clicking selects
 * the zone.
 */
public class ZoneGuide extends JButton {
    private final String zone, halls;
    private long used, capacity, free;
    private Double ratio;

    ZoneGuide(String zone, List<String> serviceHalls) {
        this.zone = zone;
        halls = String.join(" / ", serviceHalls);
        setName("zone-load-" + zone);
        setText(zone + t("airportMap.zone"));
        setOpaque(false);
        setBorderPainted(false);
        setContentAreaFilled(false);
        setRolloverEnabled(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        describe();
    }

    @Override
    public Dimension getPreferredSize() {
        var name = getFontMetrics(BASE.deriveFont(Font.BOLD, 13f));
        var detail = getFontMetrics(BASE.deriveFont(11f));
        int width = name.stringWidth(getText()) + detail.stringWidth(state()) + 78;
        return new Dimension(Math.max(180, width), 43);
    }

    /**
     * Refreshes the zone bar and hides the percentage when there is no capacity data.
     *
     * @param used     the number of occupied spaces
     * @param capacity the total number of spaces
     * @param free     the number of free spaces
     * @param ratio    the actual occupancy ratio, or {@code null} when unavailable
     * @param selected whether the zone is selected
     */
    void update(long used, long capacity, long free, Double ratio, boolean selected) {
        if (used == this.used && capacity == this.capacity && free == this.free
                && Objects.equals(this.ratio, ratio) && isSelected() == selected)
            return;
        this.used = used;
        this.capacity = capacity;
        this.free = free;
        this.ratio = ratio;
        setSelected(selected);
        describe();
        repaint();
    }

    private void describe() {
        String msg = zone + t("airportMap.zoneHalls") + halls + t("format.separator") + state();
        if (ratio != null) msg += t("airportMap.occupancy") + AirportMap.rate(ratio)
                + t("zoneGuide.occupied") + used + t("zoneGuide.total") + capacity + t("zoneGuide.available") + free;
        getAccessibleContext().setAccessibleName(msg + (isSelected() ? t("airportMap.selected") : ""));
        setToolTipText(msg);
    }

    private String state() {
        return ratio == null ? t("airportMap.noData") : ratio.isNaN() ? t("airportMap.noData")
                : ratio >= .9 ? t("airportMap.highOccupancy") : ratio >= .8 ? t("airportMap.watch") : t("laneTraffic.normal");
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int w = getWidth(), h = getHeight(), left = 8, track = w - 16;
        Color accent = AirportMap.tint(ratio);
        if (isSelected() || getModel().isRollover()) {
            g.setColor(color("zone.guideSelected"));
            g.fillRect(0, 0, w, h);
        }
        if (isSelected()) {
            g.setColor(TEAL);
            g.fillRect(0, 0, 2, h);
        }
        String pct = AirportMap.rate(ratio);
        g.setFont(MONO.deriveFont(Font.BOLD, 13f));
        int pctX = w - left - g.getFontMetrics().stringWidth(pct);
        g.setColor(accent);
        g.drawString(pct, pctX, 14);
        g.setFont(BASE.deriveFont(11f));
        String status = state();
        int labelWidth = pctX - left - g.getFontMetrics().stringWidth(status) - 14;
        Font nameFont = BASE.deriveFont(Font.BOLD, 13f);
        fitFont(g, nameFont, getText(), labelWidth);
        Font nameSize = g.getFont();
        int nameWidth = g.getFontMetrics().stringWidth(getText());
        fitFont(g, BASE.deriveFont(11f), status, pctX - left - nameWidth - 14);
        g.drawString(status, left + nameWidth + 7, 14);
        g.setColor(INK);
        g.setFont(nameSize);
        g.drawString(getText(), left, 14);
        g.setColor(color("zone.track"));
        g.fillRect(left, 20, track, 5);
        if (capacity > 0) {
            g.setColor(accent);
            g.fillRect(left, 20, (int) Math.round(ratio * track), 5);
            for (double tick : new double[]{.8, .9}) {
                int x = left + (int) Math.round(tick * track);
                g.setColor(color("zone.stripe"));
                g.fillRect(x - 1, 18, 3, 9);
                g.setColor(MUTED);
                g.fillRect(x, 18, 1, 9);
            }
        }
        g.setColor(MUTED);
        g.setFont(BASE.deriveFont(11f));
        if (ratio == null) {
            g.drawString(t("zoneGuide.noSpacesRecorded"), left, 38);
        } else {
            String available = String.format(Locale.ROOT, t("zoneGuide.availableD"), free);
            int availableWidth = g.getFontMetrics().stringWidth(available);
            String occupancy = String.format(Locale.ROOT, t("zoneGuide.occupiedDTotalD"), used, capacity);
            fitFont(g, BASE.deriveFont(11f), occupancy, w - 2 * left - availableWidth - 6);
            g.drawString(occupancy, left, 38);
            g.setFont(BASE.deriveFont(11f));
            g.drawString(available, w - left - availableWidth, 38);
        }
        if (isFocusOwner()) {
            g.setColor(TEAL);
            g.drawRect(1, 1, w - 3, h - 3);
        }
        g.dispose();
    }
}
