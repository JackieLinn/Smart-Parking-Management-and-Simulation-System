/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import static tiei.ajp.project.ui.ConsoleStyle.color;

import static tiei.ajp.project.ui.UiText.t;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import javax.swing.*;

import static tiei.ajp.project.ui.AirportTerminal.HALL_STEP;

/**
 * Places parking zones near the halls they serve, displays live occupancy, and reports the selected zone.
 */
public class AirportMap extends JPanel {
    private static final int BACK = 91, FRONT = 275, LOT = 201, ROW_PITCH = 278;
    private final List<List<Hit>> rows = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    private final List<String> hallCodes;
    private final AirportTerminal terminal;
    private final AirportPlatform platform;
    private final AirportCamera camera;
    private final List<Hit> labelOrder = new ArrayList<>();
    private String selected;

    AirportMap(List<String> hallCodes, Map<String, List<String>> zoneHalls, Consumer<String> onSelect) {
        super(null);
        this.hallCodes = List.copyOf(hallCodes);
        terminal = new AirportTerminal(this.hallCodes);
        setName("airport-map");
        setOpaque(true);
        setBackground(color("map.background"));
        getAccessibleContext().setAccessibleName(t("airportMap.airportLayout"));

        // Align each zone with the average position of the halls it serves. Place overlapping zones in successive rows in configuration order.
        List<Hit> ordered = new ArrayList<>();
        zoneHalls.forEach((zone, halls) -> ordered.add(new Hit(zone, halls)));
        ordered.sort(Comparator.comparingInt(hit -> hit.left));
        for (Hit hit : ordered) {
            int row = 0;
            while (row < rows.size()) {
                List<Hit> occupied = rows.get(row);
                if (occupied.get(occupied.size() - 1).left + LOT + 12 <= hit.left)
                    break;
                row++;
            }
            if (row == rows.size())
                rows.add(new ArrayList<>());
            rows.get(row).add(hit);
        }
        int farEdge = 372 + ROW_PITCH * extraRows();
        int rightEdge = Math.max(terminal.apronWidth() + 60,
                ordered.stream().mapToInt(hit -> hit.left + LOT + 91).max().orElse(0));
        platform = new AirportPlatform(rightEdge, farEdge);
        camera = new AirportCamera(AirportPlatform.MIN_X, AirportPlatform.MIN_Y, rightEdge, farEdge,
                AirportTerminal.HEIGHT);
        MapGestures gestures = new MapGestures(this, camera, this::viewChanged);
        for (int row = 0; row < rows.size(); row++) {
            for (Hit hit : rows.get(row)) {
                hit.rowY = row * ROW_PITCH;
                gestures.attach(hit);
                int index = hits.size();
                hits.add(hit);
                add(hit);
                hit.addActionListener(e -> onSelect.accept(hit.zone));
                hit.getModel().addChangeListener(e -> repaint());
                hit.addFocusListener(new FocusAdapter() {
                    @Override
                    public void focusGained(FocusEvent e) {
                        if (e.getCause() != FocusEvent.Cause.MOUSE_EVENT) scrollRectToVisible(hit.getBounds());
                        repaint();
                    }

                    @Override
                    public void focusLost(FocusEvent e) {
                        repaint();
                    }
                });
                for (int key : new int[]{KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_ENTER}) {
                    hit.getInputMap().put(KeyStroke.getKeyStroke(key, 0), key);
                    hit.getActionMap().put(key, new AbstractAction() {
                        @Override
                        public void actionPerformed(ActionEvent e) {
                            int delta = key == KeyEvent.VK_ENTER ? 0 : key == KeyEvent.VK_LEFT ? -1 : 1;
                            Hit next = hits.get(Math.floorMod(index + delta, hits.size()));
                            next.requestFocusInWindow();
                            if (key == KeyEvent.VK_ENTER) next.doClick(0);
                        }
                    });
                }
            }
        }
        setPreferredSize(new Dimension(640, 285 + 150 * extraRows()));
        setMinimumSize(new Dimension(0, 160));
        describe();
    }

    /**
     * Updates the map when occupancy or selection changes, preserving focus and avoiding unnecessary
     * repainting.
     *
     * @param occupancy    actual occupancy ratios from zero to one by zone, with missing values and {@code NaN} indicating no data
     * @param selectedZone the currently selected zone
     */
    void update(Map<String, Double> occupancy, String selectedZone) {
        boolean changed = !Objects.equals(selected, selectedZone);
        selected = selectedZone;
        for (Hit hit : hits) {
            Double value = occupancy.get(hit.zone);
            if (value != null && (value < 0 || value > 1))
                value = null;
            changed |= !Objects.equals(value, hit.ratio);
            hit.ratio = value;
        }
        if (changed) {
            describe();
            if (getWidth() > 0 && getHeight() > 0) layoutZones();
            repaint();
        }
    }

    private void describe() {
        StringBuilder all = new StringBuilder();
        for (Hit hit : hits) {
            String status = state(hit.ratio);
            String message = hit.zone + t("airportMap.zoneHalls") + String.join(t("format.listSeparator"), hit.halls) + t("airportMap.occupancy")
                    + rate(hit.ratio) + (status.isEmpty() ? "" : t("format.separator") + status)
                    + (hit.zone.equals(selected) ? t("airportMap.selected") : "");
            hit.getAccessibleContext().setAccessibleName(message);
            hit.setToolTipText(message);
            if (all.length() > 0)
                all.append("；");
            all.append(message);
        }
        getAccessibleContext().setAccessibleDescription(all.toString());
    }

    private int extraRows() {
        return Math.max(0, rows.size() - 1);
    }

    /**
     * Resets the view so all configured zones are visible.
     */
    void resetView() {
        camera.reset();
        viewChanged();
    }

    private void viewChanged() {
        doLayout();
        repaint();
    }

    @Override
    public void doLayout() {
        if (getWidth() <= 0 || getHeight() <= 0) return;
        terminal.project(camera, getWidth(), getHeight());
        platform.project(camera, getWidth(), getHeight());
        layoutZones();
    }

    /**
     * Projects ground outlines and upright labels to screen coordinates for painting and hit testing.
     */
    private void layoutZones() {
        AffineTransform tx = camera.ground(getWidth(), getHeight());
        boolean compact = getWidth() < 490;
        FontMetrics metrics = getFontMetrics(new Font(Font.SANS_SERIF, Font.BOLD, compact ? 12 : 14));
        labelOrder.clear();
        for (Hit hit : hits) {
            hit.setFocusable(platform.topVisible());
            if (!platform.topVisible()) {
                hit.footprint = null;
                hit.setBounds(0, 0, 0, 0);
                continue;
            }
            hit.footprint = tx.createTransformedShape(new RoundRectangle2D.Double(
                    hit.left, hit.rowY + BACK, LOT, FRONT - BACK, 8, 8));
            Rectangle bounds = hit.footprint.getBounds();
            tx.transform(new Point2D.Double(hit.left + LOT / 2d, hit.rowY + (FRONT + BACK) / 2d), hit.anchor);
            int maxWidth = Math.max(54, bounds.width - 6);
            int text = Math.max(metrics.stringWidth(hit.getText()), metrics.stringWidth(state(hit.ratio)));
            int w = Math.min(maxWidth, Math.max(compact ? 66 : 78, text + 14));
            int h = state(hit.ratio).isEmpty() ? 39 : 54;
            hit.badge.setBounds((int) Math.round(hit.anchor.x - w / 2d), (int) Math.round(hit.anchor.y - h / 2d), w, h);
            hit.displaced = false;
            if (!terminal.contains(hit.anchor.x, hit.anchor.y)) {
                labelOrder.add(hit);
            } else {
                hit.setBounds(bounds);
            }
        }
        labelOrder.sort(Comparator.comparingDouble(hit ->
                camera.depth(hit.left + LOT / 2d, hit.rowY + (FRONT + BACK) / 2d, 0)));
        List<Rectangle> placed = new ArrayList<>();
        Rectangle viewport = new Rectangle(0, 0, getWidth(), getHeight());
        for (int i = labelOrder.size() - 1; i >= 0; i--) {
            Hit hit = labelOrder.get(i);
            if (viewport.contains(hit.anchor) && overlaps(hit.badge, placed))
                hit.displaced = offsetBadge(hit.badge, placed, viewport);
            placed.add(hit.badge);
            hit.setBounds(hit.footprint.getBounds().union(hit.badge));
        }
    }

    /**
     * Finds room near an overlapping label's anchor. Zones outside the viewport retain their original
     * projection.
     *
     * @param badge    the label bounds to position
     * @param placed   the bounds of labels already placed
     * @param viewport the visible map bounds
     * @return whether a non-overlapping position was found
     */
    private static boolean offsetBadge(Rectangle badge, List<Rectangle> placed, Rectangle viewport) {
        Point best = null;
        double bestDistance = Math.pow(Math.max(badge.width, badge.height) * 2, 2);
        for (Rectangle other : placed) {
            Point[] options = {new Point(badge.x, other.y - badge.height - 3),
                    new Point(badge.x, other.y + other.height + 3), new Point(other.x - badge.width - 3, badge.y),
                    new Point(other.x + other.width + 3, badge.y)};
            for (Point p : options) {
                double distance = p.distanceSq(badge.x, badge.y);
                if (distance >= bestDistance) continue;
                Rectangle trial = new Rectangle(p.x, p.y, badge.width, badge.height);
                if (viewport.contains(trial) && !overlaps(trial, placed)) {
                    best = p;
                    bestDistance = distance;
                }
            }
        }
        if (best == null) return false;
        badge.setLocation(best);
        return true;
    }

    private static boolean overlaps(Rectangle area, List<Rectangle> placed) {
        for (Rectangle other : placed) if (area.intersects(other)) return true;
        return false;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0, 0, color("map.gradientStart"), getWidth(), getHeight(), color("map.gradientEnd")));
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setColor(color("map.grid"));
        for (int x = 18; x < getWidth(); x += 32)
            g.drawLine(x, 0, x, getHeight());
        for (int y = 18; y < getHeight(); y += 32)
            g.drawLine(0, y, getWidth(), y);
        List<String> served = List.of();
        for (Hit hit : hits)
            if (hit.zone.equals(selected)) served = hit.halls;
        // The buildings sit above ground. In a view from below, paint the platform last so it occludes buildings and spaces.
        if (!platform.topVisible()) {
            terminal.paint(g, served, false);
            platform.paint(g);
            g.dispose();
            return;
        }
        platform.paint(g);
        Graphics2D ground = (Graphics2D) g.create();
        ground.transform(camera.ground(getWidth(), getHeight()));
        for (List<Hit> row : rows) {
            Graphics2D lane = (Graphics2D) ground.create();
            lane.translate(0, row.get(0).rowY);
            drawDeck(lane, row);
            for (Hit hit : row) lot(lane, hit);
            lane.dispose();
        }
        terminal.drawApron(ground);
        ground.dispose();
        terminal.paint(g, served, true);
        for (Hit hit : labelOrder) {
            if (!hit.displaced) continue;
            Rectangle r = hit.badge;
            double x = Math.max(r.getMinX(), Math.min(hit.anchor.x, r.getMaxX()));
            double y = Math.max(r.getMinY(), Math.min(hit.anchor.y, r.getMaxY()));
            g.setColor(color("map.compass"));
            g.draw(new Line2D.Double(hit.anchor.x, hit.anchor.y, x, y));
            g.fill(new Ellipse2D.Double(hit.anchor.x - 2, hit.anchor.y - 2, 4, 4));
        }
        for (Hit hit : labelOrder) drawBadge(g, hit);
        g.dispose();
    }

    private static void drawDeck(Graphics2D site, List<Hit> row) {
        int left = row.get(0).left, right = row.get(row.size() - 1).left + LOT;
        int span = right - left, exit = left + span / 2 + 17;
        site.setColor(color("map.ground"));
        site.fillRoundRect(left - 34, 59, span + 78, 262, 25, 25);
        site.setColor(color("map.groundEdge"));
        site.fillRoundRect(left - 34, 53, span + 78, 260, 25, 25);
        for (int layer = 0; layer < 3; layer++) {
            site.setColor(color(switch (layer) { case 0 -> "map.layerTop"; case 1 -> "map.layerMiddle"; default -> "map.layerBottom"; }));
            site.setStroke(layer == 2
                    ? new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1, new float[]{7, 9}, 0)
                    : new BasicStroke(layer == 0 ? 14 : 11));
            site.drawRoundRect(left - 13, 72, span + 28, 222, 16, 16);
            for (Hit hit : row)
                if (hit.left > left + 12)
                    site.drawLine(hit.left - 11, 74, hit.left - 11, 292);
            site.drawLine(left - 66, 215, left - 14, 215);
            site.drawLine(right + 15, 172, right + 81, 172);
            site.drawLine(exit, 294, exit, 360);
        }
    }

    private void drawBadge(Graphics2D g, Hit hit) {
        Rectangle badge = hit.badge;
        int x = badge.x + badge.width / 2, top = badge.y, w = badge.width, h = badge.height;
        boolean compact = getWidth() < 490;
        int size = compact ? 12 : 14;
        String title = hit.getText();
        String status = state(hit.ratio);
        g.setColor(color("map.marker"));
        g.fillRoundRect(x - w / 2, top, w, h, 4, 4);
        g.setColor(hit.zone.equals(selected) || hit.isFocusOwner() ? color("map.focus") : color("map.markerEdge"));
        g.drawRoundRect(x - w / 2, top, w, h, 4, 4);
        caption(g, title, x, top + 10, size, w - 8, color("map.text"));
        caption(g, rate(hit.ratio), x, top + 28, compact ? 13 : 15, w - 8, tint(hit.ratio));
        if (!status.isEmpty())
            caption(g, status, x, top + 45, compact ? 10 : 11, w - 8, tint(hit.ratio));
    }

    private void lot(Graphics2D g, Hit hit) {
        int u = hit.left;
        boolean chosen = hit.zone.equals(selected), focus = hit.isFocusOwner();
        g.setColor(chosen ? color("map.zoneSelected")
                : hit.getModel().isRollover() ? color("map.zoneHover") : color("map.zone"));
        g.fillRoundRect(u, BACK, LOT, FRONT - BACK, 8, 8);
        g.setColor(chosen || focus ? color("map.focus") : color("map.zoneEdge"));
        g.setStroke(new BasicStroke(chosen || focus ? 2.8f : 1.2f));
        g.drawRoundRect(u, BACK, LOT, FRONT - BACK, 8, 8);
        if (focus) {
            g.setStroke(
                    new BasicStroke(1.4f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1, new float[]{4, 4}, 0));
            g.drawRoundRect(u + 4, BACK + 4, LOT - 8, FRONT - BACK - 8, 5, 5);
        }
        g.setStroke(new BasicStroke(1));
        g.setColor(chosen ? color("map.zoneTrimSelected") : color("map.zoneTrim"));
        for (int v : new int[]{107, 136, 217, 246})
            for (int run = 0; run < 2; run++) {
                int x = u + 10 + run * 98;
                g.drawLine(x, v + 10, x + 81, v + 10);
                for (int n = 0; n <= 9; n++)
                    g.drawLine(x + n * 9, v, x + n * 9, v + 20);
            }
        g.setColor(color("map.zoneDivider"));
        for (int v : new int[]{163, 199})
            g.fillRoundRect(u + 8, v, LOT - 16, 6, 6, 6);
        g.setColor(tint(hit.ratio));
        g.fillRect(u + 8, FRONT - 5, LOT - 16, 3);
    }

    static String rate(Double r) {
        if (r == null || r.isNaN())
            return "—";
        if (r < .8 && r >= .7995)
            return "<80%";
        if (r < .9 && r >= .8995)
            return "<90%";
        return String.format(Locale.ROOT, r * 100 == Math.rint(r * 100) ? "%.0f%%" : "%.1f%%", r * 100);
    }

    private static String state(Double r) {
        return r == null ? t("airportMap.noData") : r.isNaN() ? t("airportMap.noData") : r >= .9 ? t("airportMap.highOccupancy") : r >= .8 ? t("airportMap.watch") : "";
    }

    static Color tint(Double r) {
        return r == null || r.isNaN() ? color("map.muted") : r >= .9 ? color("danger") : r >= .8 ? color("warning") : color("map.focus");
    }

    private static void caption(Graphics2D g, String text, double x, double y, int size, int width, Color color) {
        g.setColor(color);
        ConsoleStyle.fitFont(g, new Font(Font.SANS_SERIF, Font.BOLD, size), text, width);
        FontMetrics fm = g.getFontMetrics();
        g.drawString(
                text, (float) (x - fm.stringWidth(text) / 2d), (float) (y + (fm.getAscent() - fm.getDescent()) / 2d));
    }

    /**
     * Preserves Swing button keyboard and accessibility behavior while using the projected zone outline for hit
     * testing.
     */
    public class Hit extends JButton {
        final String zone;
        final List<String> halls;
        final int left;
        final Rectangle badge = new Rectangle();
        final Point2D.Double anchor = new Point2D.Double();
        boolean displaced;
        int rowY;
        Shape footprint;
        Double ratio;

        Hit(String zone, List<String> halls) {
            this.zone = zone;
            this.halls = List.copyOf(halls);
            double center = halls.stream().mapToInt(hallCodes::indexOf).filter(i -> i >= 0)
                    .average().orElse((hallCodes.size() - 1) / 2d);
            left = (int) Math.max(0, Math.min((hallCodes.size() - 2) * HALL_STEP, Math.round((center - .5) * HALL_STEP)));
            setName("airport-zone-" + zone);
            setText(zone + t("airportMap.zone"));
            setBorderPainted(false);
            setOpaque(false);
            setContentAreaFilled(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override
        public boolean contains(int x, int y) {
            int px = getX() + x, py = getY() + y;
            // Labels sit above the scene. If labels overlap, the closest visible label receives the click.
            for (int i = labelOrder.size() - 1; i >= 0; i--) {
                Hit labeled = labelOrder.get(i);
                if (labeled.badge.contains(px, py)) return labeled == this;
            }
            return footprint != null && footprint.contains(px, py) && !terminal.contains(px, py);
        }

        @Override
        protected void paintComponent(Graphics g) { /* The parent paints the zones and labels together. */ }
    }
}
