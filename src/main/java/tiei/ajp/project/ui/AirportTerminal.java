/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import static tiei.ajp.project.ui.ConsoleStyle.color;

import java.awt.*;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Projects the terminal and configured boarding halls, paints visible facades, and checks whether buildings
 * occlude the ground.
 */
public class AirportTerminal {
    static final int HEIGHT = 32;
    static final int HALL_STEP = 112;
    private final List<Building> buildings = new ArrayList<>();
    private final List<String> hallCodes;

    AirportTerminal(List<String> hallCodes) {
        this.hallCodes = List.copyOf(hallCodes);
    }

    int apronWidth() {
        return 120 + Math.max(0, hallCodes.size() - 1) * HALL_STEP;
    }

    /**
     * The screen outline, window band, and dividers for a facade facing the viewer.
     */
    public static class Wall {
        private final Shape facade;
        private final Color color;
        private final Shape windows;
        private final Shape dividers;

        private Wall(Shape facade, Color color, Shape windows, Shape dividers) {
            this.facade = facade;
            this.color = color;
            this.windows = windows;
            this.dividers = dividers;
        }

        void paint(Graphics2D g) {
            g.setColor(color);
            g.fill(facade);
            g.setColor(color("terminal.glass"));
            g.fill(windows);
            g.setColor(color("terminal.mullion"));
            g.setStroke(new BasicStroke(.7f));
            g.draw(dividers);
        }
    }

    /**
     * A building's roof and visible walls, used for painting and occlusion checks.
     */
    public static class Building {
        private final String hall;
        private final Shape roof;
        private final Shape seams;
        private final Point2D label;
        private final List<Wall> walls;

        private Building(String hall, Shape roof, Shape seams, Point2D label, List<Wall> walls) {
            this.hall = hall;
            this.roof = roof;
            this.seams = seams;
            this.label = label;
            this.walls = walls;
        }

        boolean covers(double x, double y) {
            if (roof.contains(x, y)) return true;
            for (Wall wall : walls) if (wall.facade.contains(x, y)) return true;
            return false;
        }

        void paint(Graphics2D g, boolean selected, boolean roofVisible) {
            for (Wall wall : walls) wall.paint(g);
            if (!roofVisible) return;
            g.setColor(hall.isEmpty() ? color("terminal.roofEmpty")
                    : selected ? color("terminal.roofSelected") : color("terminal.roof"));
            g.fill(roof);
            g.setColor(color("terminal.roofEdge"));
            g.setStroke(new BasicStroke(.7f));
            g.draw(seams);
            g.setColor(selected ? color("map.focus") : color("terminal.outline"));
            g.setStroke(new BasicStroke(1));
            g.draw(roof);
            if (!hall.isEmpty()) {
                g.setColor(selected ? color("map.focus") : color("map.text"));
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
                FontMetrics fm = g.getFontMetrics();
                g.drawString(hall, (float) (label.getX() - fm.stringWidth(hall) / 2d),
                        (float) (label.getY() + (fm.getAscent() - fm.getDescent()) / 2d));
            }
        }
    }

    /**
     * Updates the building projections. The halls sit side by side along the x-axis, with the terminal behind
     * them. The view along both axes determines the painting order.
     *
     * @param camera the active airport camera
     * @param width  the viewport width in pixels
     * @param height the viewport height in pixels
     */
    void project(AirportCamera camera, int width, int height) {
        buildings.clear();
        AffineTransform ground = camera.ground(width, height);
        Point2D groundOrigin = camera.point(0, 0, 0, width, height);
        Point2D raised = camera.point(0, 0, 1, width, height);
        double riseX = raised.getX() - groundOrigin.getX(), riseY = raised.getY() - groundOrigin.getY();
        double originDepth = camera.depth(0, 0, 0);
        double sideX = camera.depth(1, 0, 0) - originDepth;
        double sideY = camera.depth(0, 1, 0) - originDepth;
        for (int i = 0; i < hallCodes.size(); i++)
            buildings.add(building(ground, riseX, riseY, sideX, sideY, hallCodes.get(i), 10 + i * HALL_STEP,
                    -17, 57, 66, 24));
        if (sideX < 0) Collections.reverse(buildings);
        Building spine = building(ground, riseX, riseY, sideX, sideY, "", -7, -63, apronWidth() - 5, 46, HEIGHT);
        buildings.add(sideY < 0 ? buildings.size() : 0, spine);
    }

    private static Building building(AffineTransform ground, double riseX, double riseY,
                                     double sideX, double sideY, String hall, int x, int y, int w, int d, int h) {
        double roofX = h * riseX, roofY = h * riseY;
        AffineTransform roofPlane = AffineTransform.getTranslateInstance(roofX, roofY);
        roofPlane.concatenate(ground);
        Shape roof = roofPlane.createTransformedShape(new Rectangle2D.Double(x, y, w, d));
        Path2D seams = new Path2D.Double();
        for (int py = y + 6; py < y + d - 3; py += 7) {
            seams.moveTo(x + 4, py);
            seams.lineTo(x + w - 4, py);
        }
        List<Wall> walls = new ArrayList<>(2);
        if (Math.abs(sideX) > 1e-8) {
            int fx = sideX > 0 ? x + w : x;
            walls.add(wall(ground, fx, y, fx, y + d, roofX, roofY, d, sideX > 0 ? color("terminal.wallEast") : color("terminal.wallWest")));
        }
        if (Math.abs(sideY) > 1e-8) {
            int fy = sideY > 0 ? y + d : y;
            walls.add(wall(ground, x, fy, x + w, fy, roofX, roofY, w, sideY > 0 ? color("terminal.wallSouth") : color("terminal.wallNorth")));
        }
        Point2D label = roofPlane.transform(new Point2D.Double(x + w / 2d, y + d / 2d), null);
        return new Building(hall, roof, roofPlane.createTransformedShape(seams), label, walls);
    }

    private static Wall wall(AffineTransform ground, int x1, int y1, int x2, int y2,
                             double roofX, double roofY, int length, Color color) {
        Point2D a = ground.transform(new Point2D.Double(x1, y1), null);
        Point2D b = ground.transform(new Point2D.Double(x2, y2), null);
        // Transform the facade from local coordinates measured in units of its width and height.
        AffineTransform face = new AffineTransform(b.getX() - a.getX(), b.getY() - a.getY(),
                roofX, roofY, a.getX(), a.getY());
        Path2D frames = new Path2D.Double();
        for (int u = 7; u < length - 2; u += 9) {
            frames.moveTo((double) u / length, .23);
            frames.lineTo((double) u / length, .76);
        }
        return new Wall(face.createTransformedShape(new Rectangle2D.Double(0, 0, 1, 1)), color,
                face.createTransformedShape(new Rectangle2D.Double(.025, .23, .95, .53)), face.createTransformedShape(frames));
    }

    /**
     * Checks whether a terminal building covers a screen position.
     *
     * @param x the horizontal screen position
     * @param y the vertical screen position
     * @return whether a building occludes the ground at that position
     */
    boolean contains(double x, double y) {
        for (Building building : buildings) if (building.covers(x, y)) return true;
        return false;
    }

    void paint(Graphics2D g, List<String> served, boolean roofVisible) {
        for (Building building : buildings) building.paint(g, served.contains(building.hall), roofVisible);
    }

    /**
     * Draws the road in front of the terminal and the pedestrian crossings for each hall.
     *
     * @param g the graphics context in ground coordinates
     */
    void drawApron(Graphics2D g) {
        g.setColor(color("terminal.base"));
        g.fillRect(-9, -64, apronWidth(), 127);
        g.setColor(color("terminal.baseTrim"));
        for (int y = 14; y <= 57; y += 9) g.drawLine(-7, y, apronWidth() - 18, y);
        g.setColor(color("terminal.baseEdge"));
        for (int i = 0; i < hallCodes.size(); i++)
            for (int n = 0; n < 6; n++)
                g.drawLine(30 + i * HALL_STEP + n * 2, 67, 30 + i * HALL_STEP + n * 2, 76);
    }
}
