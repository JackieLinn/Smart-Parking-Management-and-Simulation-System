/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.awt.*;
import java.awt.event.*;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.swing.*;
import javax.swing.plaf.basic.BasicGraphicsUtils;

import static tiei.ajp.project.ui.ConsoleStyle.*;

/**
 * Draws a top-down view of current lane loads and reports the lane selected by the operator.
 */
public class ZoneLaneMap extends JPanel {
    private static final Color ASPHALT = new Color(0x223d4b), ROAD_EDGE = new Color(0x476173);
    private static final Color BAY = new Color(0x435f70), QUIET = new Color(0x91b2c1);
    private final JLabel totals = label("", 12, INK, true), attention = label("", 11, MUTED, false);
    private final Floor floor = new Floor();
    private final JScrollPane scroll = scroll(floor);
    private final Consumer<String> onLane;
    private String zone;
    private List<LaneTraffic> lanes = List.of();

    ZoneLaneMap(Consumer<String> onLane) {
        super(new BorderLayout());
        this.onLane = onLane;
        setName("zone-lane-map");
        setBackground(FIELD);
        setPreferredSize(new Dimension(560, 365));
        JPanel summary = clear(new BorderLayout(10, 0));
        summary.setBorder(BorderFactory.createEmptyBorder(7, 12, 7, 12));
        summary.add(totals, BorderLayout.WEST);
        attention.setHorizontalAlignment(SwingConstants.RIGHT);
        summary.add(attention, BorderLayout.CENTER);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getViewport().setBackground(FIELD);
        add(summary, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        getAccessibleContext().setAccessibleName("分区通道地图");
    }

    /**
     * Updates the zone's lane summaries while preserving its buttons, keyboard focus, and scroll position
     * during normal refreshes.
     *
     * @param nextZone the zone being displayed
     * @param next     the current lane summaries
     */
    void update(String nextZone, List<LaneTraffic> next) {
        boolean switched = !Objects.equals(zone, nextZone);
        if (!switched && lanes.equals(next)) return;
        boolean rebuild = switched || lanes.size() != next.size();
        for (int i = 0; !rebuild && i < next.size(); i++)
            rebuild = !lanes.get(i).lane().equals(next.get(i).lane());
        zone = nextZone;
        lanes = List.copyOf(next);
        if (rebuild) {
            floor.removeAll();
            for (LaneTraffic lane : lanes) floor.add(new LaneButton(lane));
            floor.revalidate();
        } else {
            for (int i = 0; i < lanes.size(); i++)
                ((LaneButton) floor.getComponent(i)).setReading(lanes.get(i));
        }
        int free = 0, total = 0;
        for (LaneTraffic lane : lanes) {
            free += lane.free();
            total += lane.total();
        }
        totals.setText(String.format("%d 条通道   ·   空位 %,d / %,d", lanes.size(), free, total));
        String level = lanes.stream().anyMatch(lane -> "可能拥堵".equals(lane.pressure())) ? "可能拥堵" : "集中到达";
        List<String> busy = lanes.stream().filter(lane -> level.equals(lane.pressure())).map(LaneTraffic::lane).toList();
        String names = busy.stream().limit(2).collect(Collectors.joining("、"));
        attention.setText(busy.isEmpty() ? "" : names + (busy.size() > 2 ? " 等 " + busy.size() + " 条通道" : " 通道") + level);
        attention.setForeground(pressureColor(level));
        attention.setToolTipText(busy.isEmpty() ? null : String.join("、", busy) + " 通道" + level);
        if (switched) scroll.getViewport().setViewPosition(new Point());
        floor.repaint();
    }

    private static Color pressureColor(String pressure) {
        return switch (pressure) {
            case "可能拥堵" -> CORAL;
            case "集中到达" -> AMBER;
            default -> QUIET;
        };
    }

    /**
     * Connects lanes with a cross road and wraps rows to fit the viewport. Individual spaces are shown in the
     * lane view.
     */
    public class Floor extends JPanel implements Scrollable {
        private static final int MARGIN = 10, ROW = 136;

        Floor() {
            super(null);
            setBackground(FIELD);
        }

        private int columns() {
            int width = getParent() instanceof JViewport viewport ? viewport.getExtentSize().width : getWidth();
            return Math.max(1, Math.min(8, (width - 2 * MARGIN) / 96));
        }

        private int rows() {
            return (getComponentCount() + columns() - 1) / columns();
        }

        private int top() {
            return Math.max(MARGIN, (getHeight() - rows() * ROW) / 2);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(260, rows() * ROW + 2 * MARGIN);
        }

        @Override
        public void doLayout() {
            int columns = columns(), used = Math.min(columns, getComponentCount());
            int width = Math.min(164, Math.max(1, (getWidth() - 2 * MARGIN) / Math.max(1, used)));
            int left = (getWidth() - width * used) / 2, y = top();
            for (int i = 0; i < getComponentCount(); i++)
                getComponent(i).setBounds(left + i % columns * width, y + i / columns * ROW, width, ROW);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            g.setColor(new Color(0x132a38));
            Rectangle clip = g.getClipBounds();
            for (int y = clip.y + Math.floorMod(14 - clip.y, 22); y < clip.y + clip.height; y += 22)
                for (int x = clip.x + Math.floorMod(14 - clip.x, 22); x < clip.x + clip.width; x += 22)
                    g.fillRect(x, y, 1, 1);
            if (getComponentCount() == 0) {
                g.setColor(MUTED);
                g.setFont(BASE.deriveFont(13f));
                String empty = "该区暂无通道车位记录";
                g.drawString(empty, Math.max(6, (getWidth() - g.getFontMetrics().stringWidth(empty)) / 2),
                        Math.max(24, getHeight() / 2));
            }
            int columns = columns();
            for (int i = 0; i < getComponentCount(); i += columns) {
                Rectangle a = getComponent(i).getBounds();
                Rectangle b = getComponent(Math.min(i + columns, getComponentCount()) - 1).getBounds();
                int left = a.x + a.width / 4, right = b.x + b.width * 3 / 4, y = a.y + 25;
                if (!g.hitClip(left, y - 4, right - left + 1, 9)) continue;
                g.setColor(ASPHALT);
                g.fillRect(left, y - 4, right - left, 9);
                g.setColor(ROAD_EDGE);
                g.drawLine(left, y - 4, right, y - 4);
                g.drawLine(left, y + 4, right, y + 4);
                for (int x = left + 4; x < right - 6; x += 14) g.drawLine(x, y, x + 5, y);
            }
            g.dispose();
        }

        public Dimension getPreferredScrollableViewportSize() {
            return new Dimension(550, 330);
        }

        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        public boolean getScrollableTracksViewportHeight() {
            return getParent() instanceof JViewport vp && getPreferredSize().height <= vp.getHeight();
        }

        public int getScrollableUnitIncrement(Rectangle r, int orientation, int direction) {
            return ROW / 3;
        }

        public int getScrollableBlockIncrement(Rectangle r, int orientation, int direction) {
            return Math.max(ROW, r.height - 30);
        }
    }

    /**
     * Shows lane pressure through road color and text, alongside the free-space ratio. The lane drawing omits
     * individual space statuses.
     */
    public class LaneButton extends JButton {
        private LaneTraffic lane;

        LaneButton(LaneTraffic data) {
            setName("zone-lane-" + data.lane());
            setText(data.lane() + " 通道");
            setOpaque(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addActionListener(e -> onLane.accept(lane.lane()));
            getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "open-lane");
            getActionMap().put("open-lane", new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    doClick(0);
                }
            });
            addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent e) {
                    scrollRectToVisible(new Rectangle(0, 0, getWidth(), getHeight()));
                }
            });
            setReading(data);
        }

        void setReading(LaneTraffic data) {
            if (data.equals(lane)) return;
            lane = data;
            String detail = String.format("%s 区 %s 通道，空位 %d / %d，前往 %d，其中已进场至少 5 分钟 %d 辆，通行压力 %s",
                    zone, lane.lane(), lane.free(), lane.total(), lane.inbound(), lane.delayed(), lane.pressure());
            getAccessibleContext().setAccessibleName(detail);
            setToolTipText(detail);
            repaint();
        }

        private void centered(Graphics2D g, String value, int baseline, Font font, Color color) {
            g.setFont(font);
            g.setColor(color);
            FontMetrics metrics = g.getFontMetrics();
            String text = BasicGraphicsUtils.getClippedString(this, metrics, value, Math.max(1, getWidth() - 6));
            g.drawString(text, (getWidth() - metrics.stringWidth(text)) / 2, baseline);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int cx = getWidth() / 2;
            if (isFocusOwner() || getModel().isRollover()) {
                g.setColor(new Color(0x36236b7d, true));
                g.fillRoundRect(2, 0, Math.max(1, getWidth() - 4), getHeight() - 3, 7, 7);
                g.setColor(isFocusOwner() ? TEAL : ROAD_EDGE);
                g.drawRoundRect(2, 0, Math.max(1, getWidth() - 5), getHeight() - 4, 7, 7);
            }
            Color pressure = pressureColor(lane.pressure());
            centered(g, getText(), 16, BASE.deriveFont(Font.BOLD, 13f), INK);
            // The map draws the lane outline. Actual space counts are displayed separately.
            g.setColor(ASPHALT);
            g.fillRect(cx - 5, 24, 11, 42);
            g.setColor(pressure);
            g.drawLine(cx - 5, 30, cx - 5, 65);
            g.drawLine(cx + 5, 30, cx + 5, 65);
            for (int y = 32; y < 65; y += 9) g.drawLine(cx, y, cx, y + 3);
            g.setColor(BAY);
            for (int y = 34; y <= 64; y += 6) {
                g.drawLine(cx - 23, y + 3, cx - 8, y);
                g.drawLine(cx + 8, y, cx + 23, y + 3);
            }
            g.drawLine(cx - 23, 37, cx - 23, 67);
            g.drawLine(cx + 23, 37, cx + 23, 67);
            centered(g, lane.pressure(), 81, BASE.deriveFont(11f), pressure);
            centered(g, "空位 " + lane.free() + " / " + lane.total(), 99, BASE.deriveFont(Font.BOLD, 12f), INK);
            int width = Math.min(getWidth() - 16, 69), x = cx - width / 2;
            g.setColor(ASPHALT);
            g.fillRect(x, 105, width, 2);
            if (lane.total() > 0) {
                g.setColor(TEAL);
                g.fillRect(x, 105, Math.round(width * ((float) lane.free() / lane.total())), 2);
            }
            String traffic = "前往 " + lane.inbound() + " · ≥5分 " + lane.delayed();
            centered(g, traffic, 122, BASE.deriveFont(11f), lane.delayed() > 0 ? AMBER : MUTED);
            g.dispose();
        }
    }
}
