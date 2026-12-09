/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.awt.*;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.swing.*;
import javax.swing.plaf.basic.BasicGraphicsUtils;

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
        setText(zone + " 区");
        setOpaque(false);
        setBorderPainted(false);
        setContentAreaFilled(false);
        setRolloverEnabled(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setPreferredSize(new Dimension(180, 43));
        describe();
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
        String msg = zone + " 区，服务大厅 " + halls + "，" + state();
        if (ratio != null) msg += "，占用率 " + AirportMap.rate(ratio)
                + "，实占 " + used + " / 总数 " + capacity + "，空闲 " + free;
        getAccessibleContext().setAccessibleName(msg + (isSelected() ? "，当前选中" : ""));
        setToolTipText(msg);
    }

    private String state() {
        return ratio == null ? "无数据" : ratio.isNaN() ? "无数据"
                : ratio >= .9 ? "高占用" : ratio >= .8 ? "关注" : "正常";
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int w = getWidth(), h = getHeight(), left = 8, track = w - 16;
        Color accent = AirportMap.tint(ratio);
        if (isSelected() || getModel().isRollover()) {
            g.setColor(new Color(0x152e40));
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
        FontMetrics names = g.getFontMetrics(nameFont);
        String name = BasicGraphicsUtils.getClippedString(this, names, getText(), Math.max(0, labelWidth));
        g.drawString(status, left + names.stringWidth(name) + 7, 14);
        g.setColor(INK);
        g.setFont(nameFont);
        g.drawString(name, left, 14);
        g.setColor(new Color(0x2a4355));
        g.fillRect(left, 20, track, 5);
        if (capacity > 0) {
            g.setColor(accent);
            g.fillRect(left, 20, (int) Math.round(ratio * track), 5);
            for (double tick : new double[]{.8, .9}) {
                int x = left + (int) Math.round(tick * track);
                g.setColor(new Color(0x102332));
                g.fillRect(x - 1, 18, 3, 9);
                g.setColor(MUTED);
                g.fillRect(x, 18, 1, 9);
            }
        }
        g.setColor(MUTED);
        g.setFont(BASE.deriveFont(11f));
        if (ratio == null) {
            g.drawString("暂无车位记录", left, 38);
        } else {
            g.drawString(String.format(Locale.ROOT, "实占 %,d / 总数 %,d", used, capacity), left, 38);
            String available = String.format(Locale.ROOT, "空闲 %,d", free);
            g.drawString(available, w - left - g.getFontMetrics().stringWidth(available), 38);
        }
        if (isFocusOwner()) {
            g.setColor(TEAL);
            g.drawRect(1, 1, w - 3, h - 3);
        }
        g.dispose();
    }
}
