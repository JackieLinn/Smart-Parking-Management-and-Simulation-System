/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.awt.*;
import java.awt.geom.Path2D;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.ToDoubleFunction;
import javax.swing.*;

import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingLayout.BlockGeometry;
import tiei.ajp.project.model.ParkingLayout.DrivingRoute;
import tiei.ajp.project.model.ParkingLayout.RoutePoint;

import static tiei.ajp.project.ui.ConsoleStyle.*;
import static tiei.ajp.project.ui.UiText.t;

/**
 * Displays the assigned entrance-to-space route on three schematic maps.
 */
public class ParkingRouteDialog {
    private ParkingRouteDialog() {
    }

    /**
     * Shows the assigned driving route at airport, zone and parking block scales.
     *
     * @param owner the component used to locate and position the dialog
     * @param layout the configured airport parking layout
     * @param route the route from the entrance to the assigned space
     * @param plate the vehicle registration plate
     * @param aisle the assigned aisle's display code
     * @param space the assigned space's display code
     */
    static void open(Component owner, ParkingLayout layout, DrivingRoute route, String plate, String aisle, String space) {
        var content = new JPanel(new BorderLayout(0, 10));
        content.setName("parking-route");
        content.setOpaque(false);
        var heading = label(t("route.vehicle", plate, space), 19, INK, true);
        var instructions = label("", 13, INK, false);
        wrapText(instructions, t("route.steps", route.gateCode(), route.zoneCode(), route.block().code(), aisle,
                t(route.fromWest() ? "route.west" : "route.east"), space));
        var distance = label(t("route.estimate", Math.round(route.distanceMeters())), 12, MUTED, false);
        var introduction = clear(new GridLayout(0, 1, 0, 3));
        introduction.add(heading);
        introduction.add(instructions);
        introduction.add(distance);

        var blocks = layout.blocksInZone(route.zoneCode());
        var campus = new MapCanvas(120, t("route.airportMap"), (g, map) -> airportMap(g, map, layout, route));
        var zone = new MapCanvas(245, t("route.zoneMap", route.zoneCode()), (g, map) -> zoneMap(g, map, layout, route, blocks));
        var block = new MapCanvas(245, t("route.blockMap", route.block().code()), (g, map) -> blockMap(g, map, route, space));

        var detail = clear(new GridLayout(1, 2, 10, 0));
        detail.add(mapCard(t("route.zoneMap", route.zoneCode()), zone));
        detail.add(mapCard(t("route.blockMap", route.block().code()), block));
        var diagrams = clear(new BorderLayout(0, 10));
        diagrams.add(mapCard(t("route.airportMap"), campus), BorderLayout.NORTH);
        diagrams.add(detail, BorderLayout.CENTER);
        content.add(introduction, BorderLayout.NORTH);
        content.add(diagrams, BorderLayout.CENTER);
        var screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        content.setPreferredSize(new Dimension(Math.min(810, screen.width - 80), Math.min(520, screen.height - 130)));
        JOptionPane.showOptionDialog(owner, content, t("route.view"), JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, new Object[]{t("overview.close")}, t("overview.close"));
    }

    private static JPanel mapCard(String title, JComponent map) {
        var panel = card(new BorderLayout(0, 4), 8);
        panel.add(label(title, 13, INK, true), BorderLayout.NORTH);
        panel.add(map, BorderLayout.CENTER);
        return panel;
    }

    private static void airportMap(Graphics2D g, JComponent canvas, ParkingLayout layout, DrivingRoute route) {
        double west = route.access().getFirst().x(), east = west;
        for (var zone : layout.zones()) {
            double center = layout.zoneCenterMeters(zone.code());
            double half = layout.zoneWidthMeters(zone.code()) / 2;
            west = Math.min(west, center - half);
            east = Math.max(east, center + half);
        }
        double origin = west;
        double scale = (canvas.getWidth() - 44) / Math.max(east - west, 1);
        ToDoubleFunction<RoutePoint> x = point -> 22 + (point.x() - origin) * scale;
        int road = Math.max(45, canvas.getHeight() * 2 / 3);
        double roadY = route.access().get(1).y();
        ToDoubleFunction<RoutePoint> y = point -> point.y() < roadY ? road - 32 : point.y() > roadY ? road + 21 : road;

        g.setColor(LINE);
        g.setStroke(new BasicStroke(7, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine(18, road, canvas.getWidth() - 18, road);
        for (var zone : layout.zones()) {
            double center = layout.zoneCenterMeters(zone.code());
            int middle = (int) x.applyAsDouble(new RoutePoint(center, 0));
            int width = Math.max(18, (int) (layout.zoneWidthMeters(zone.code()) * scale) - 8);
            boolean target = zone.code().equals(route.zoneCode());
            g.setColor(target ? PALE : RAISED);
            g.fillRoundRect(middle - width / 2, 8, width, road - 40, 6, 6);
            g.setColor(target ? TEAL : LINE);
            g.drawLine(middle, road - 32, middle, road);
            caption(g, t("route.zoneMap", zone.code()), middle, (road - 42) / 2 + 11, width - 8, INK);
        }
        trace(g, route.access(), x, y);
        var start = route.access().getFirst();
        var end = route.access().getLast();
        mark(g, (int) x.applyAsDouble(start), (int) y.applyAsDouble(start));
        mark(g, (int) x.applyAsDouble(end), (int) y.applyAsDouble(end));
        caption(g, t("route.gate", route.gateCode()), (int) x.applyAsDouble(start), canvas.getHeight() - 2, 100, INK);
    }

    private static void zoneMap(Graphics2D g, JComponent canvas, ParkingLayout layout, DrivingRoute route,
                                Map<String, BlockGeometry> blocks) {
        double scaleX = Math.max(1, canvas.getWidth() - 24) / layout.zoneWidthMeters(route.zoneCode());
        double scaleY = Math.max(1, canvas.getHeight() - 26) / layout.zoneDepthMeters(route.zoneCode());
        ToDoubleFunction<RoutePoint> x = point -> 12 + point.x() * scaleX;
        ToDoubleFunction<RoutePoint> y = point -> 8 + point.y() * scaleY;
        for (var block : blocks.values()) {
            int left = (int) x.applyAsDouble(new RoutePoint(block.west(), 0));
            int top = (int) y.applyAsDouble(new RoutePoint(0, block.north()));
            int width = (int) (block.width() * scaleX), height = (int) (block.depth() * scaleY);
            boolean target = block.code().equals(route.block().code());
            g.setColor(target ? PALE : RAISED);
            g.fillRoundRect(left, top, width, height, 3, 3);
            if (target) {
                g.setColor(TEAL);
                g.drawRoundRect(left, top, width, height, 3, 3);
                caption(g, block.code(), left + width / 2, top + 12, width - 4, INK);
            }
        }
        trace(g, route.insideZone(), x, y);
        var start = route.insideZone().getFirst();
        var end = route.insideZone().getLast();
        mark(g, (int) x.applyAsDouble(start), (int) y.applyAsDouble(start));
        mark(g, (int) x.applyAsDouble(end), (int) y.applyAsDouble(end));
        caption(g, t("route.zoneEntrance"), (int) x.applyAsDouble(start), canvas.getHeight() - 2,
                canvas.getWidth() - 8, INK);
    }

    private static void blockMap(Graphics2D g, JComponent canvas, DrivingRoute route, String space) {
        int columns = route.block().spacesPerRow(), aisles = route.block().aisles();
        double band = (canvas.getHeight() - 20d) / aisles;
        double width = (canvas.getWidth() - 28d) / columns;
        int lane = route.row() / 2;
        double laneY = 8 + (lane + .5) * band;
        double targetX = 14 + (route.column() + .5) * width;
        double targetY = laneY + (route.row() % 2 == 0 ? -.31 : .31) * band;
        for (int row = 0; row < aisles * 2; row++) {
            int top = (int) (8 + (row / 2 + (row % 2 == 0 ? 0 : .62)) * band);
            int height = Math.max(2, (int) (band * .38) - 2);
            for (int column = 0; column < columns; column++) {
                int left = (int) (14 + column * width);
                boolean selected = row == route.row() && column == route.column();
                g.setColor(selected ? TEAL : RAISED);
                g.fillRoundRect(left, top, Math.max(1, (int) width - 2), height, 3, 3);
            }
        }
        g.setStroke(new BasicStroke(Math.max(1, (float) band * .20f)));
        for (int index = 0; index < aisles; index++) {
            int center = (int) (8 + (index + .5) * band);
            g.setColor(index == lane ? color("map.zoneTrim") : LINE);
            g.drawLine(14, center, canvas.getWidth() - 14, center);
        }
        double entryX = route.fromWest() ? 6 : canvas.getWidth() - 6;
        trace(g, List.of(new RoutePoint(entryX, laneY), new RoutePoint(targetX, laneY),
                new RoutePoint(targetX, targetY)), RoutePoint::x, RoutePoint::y);
        mark(g, (int) targetX, (int) targetY);
        caption(g, space, canvas.getWidth() / 2, canvas.getHeight() - 2, canvas.getWidth() - 8, INK);
    }

    private static void trace(Graphics2D g, List<RoutePoint> points, ToDoubleFunction<RoutePoint> x,
                              ToDoubleFunction<RoutePoint> y) {
        var path = new Path2D.Double();
        var start = points.getFirst();
        path.moveTo(x.applyAsDouble(start), y.applyAsDouble(start));
        for (int i = 1; i < points.size(); i++) {
            var point = points.get(i);
            path.lineTo(x.applyAsDouble(point), y.applyAsDouble(point));
        }
        g.setColor(TEAL);
        g.setStroke(new BasicStroke(3, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(path);
    }

    private static void mark(Graphics2D g, int x, int y) {
        g.setColor(INK);
        g.fillOval(x - 4, y - 4, 8, 8);
    }

    private static void caption(Graphics2D g, String text, int center, int baseline, int width, Color ink) {
        if (width < 1) return;
        fitFont(g, BASE.deriveFont(Font.BOLD, 11f), text, width);
        g.setColor(ink);
        g.drawString(text, center - g.getFontMetrics().stringWidth(text) / 2, baseline);
    }

    public static class MapCanvas extends JPanel {
        private final BiConsumer<Graphics2D, JComponent> painter;

        MapCanvas(int height, String name, BiConsumer<Graphics2D, JComponent> painter) {
            this.painter = painter;
            setBackground(FIELD);
            setPreferredSize(new Dimension(345, height));
            getAccessibleContext().setAccessibleName(name);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            var g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                painter.accept(g, this);
            } finally {
                g.dispose();
            }
        }
    }
}
