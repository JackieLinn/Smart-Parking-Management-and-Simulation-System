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
import java.util.List;

/**
 * Projects the chamfered airport platform, including visible sides, top, underside, and seams on the
 * underside.
 */
public class AirportPlatform {
    static final int MIN_X = -76, MIN_Y = -75;
    private static final int BEVEL = 16;
    private static final double EDGE_ON = 1e-7;
    private final int[] x, y;
    private final Path2D outline = new Path2D.Double(), joints = new Path2D.Double();
    private final List<Side> sides = new ArrayList<>(4);
    private Shape face, bottomJoints;
    private boolean topVisible;

    /**
     * A side wall's screen outline and shading based on its orientation.
     */
    public static class Side {
        private final Shape contour;
        private final Color fill;

        private Side(Shape contour, Color fill) {
            this.contour = contour;
            this.fill = fill;
        }
    }

    AirportPlatform(int maxX, int maxY) {
        x = new int[]{MIN_X + BEVEL, maxX - BEVEL, maxX, maxX,
                maxX - BEVEL, MIN_X + BEVEL, MIN_X, MIN_X};
        y = new int[]{MIN_Y, MIN_Y, MIN_Y + BEVEL, maxY - BEVEL,
                maxY, maxY, maxY - BEVEL, MIN_Y + BEVEL};
        outline.moveTo(x[0], y[0]);
        for (int i = 1; i < x.length; i++) outline.lineTo(x[i], y[i]);
        outline.closePath();
        int inset = BEVEL;
        joints.append(new RoundRectangle2D.Double(MIN_X + inset, MIN_Y + inset, maxX - MIN_X - 2 * inset,
                maxY - MIN_Y - 2 * inset, 12, 12), false);
        for (int v = MIN_Y + 116; v < maxY - inset; v += 116) {
            joints.moveTo(MIN_X + inset, v);
            joints.lineTo(maxX - inset, v);
        }
    }

    /**
     * Determines visible faces and caches their projections for painting.
     *
     * @param camera the active airport camera
     * @param width  the viewport width in pixels
     * @param height the viewport height in pixels
     */
    void project(AirportCamera camera, int width, int height) {
        double up = camera.upFacing();
        topVisible = up > EDGE_ON;
        boolean bottomVisible = up < -EDGE_ON;
        AffineTransform ground = camera.ground(width, height);
        Point2D origin = camera.point(0, 0, 0, width, height);
        Point2D below = camera.point(0, 0, AirportCamera.MIN_Z, width, height);
        double dx = below.getX() - origin.getX(), dy = below.getY() - origin.getY();
        AffineTransform underside = AffineTransform.getTranslateInstance(dx, dy);
        underside.concatenate(ground);
        face = topVisible ? ground.createTransformedShape(outline)
                : bottomVisible ? underside.createTransformedShape(outline) : null;
        bottomJoints = bottomVisible ? underside.createTransformedShape(joints) : null;
        double originDepth = camera.depth(0, 0, 0);
        double viewX = camera.depth(1, 0, 0) - originDepth;
        double viewY = camera.depth(0, 1, 0) - originDepth;
        sides.clear();
        for (int i = 0; i < x.length; i++) {
            int j = (i + 1) % x.length;
            int normalX = y[j] - y[i], normalY = x[i] - x[j];
            if (viewX * normalX + viewY * normalY <= EDGE_ON) continue;
            Point2D a = ground.transform(new Point2D.Double(x[i], y[i]), null);
            Point2D b = ground.transform(new Point2D.Double(x[j], y[j]), null);
            Path2D wall = new Path2D.Double();
            wall.moveTo(a.getX(), a.getY());
            wall.lineTo(b.getX(), b.getY());
            wall.lineTo(b.getX() + dx, b.getY() + dy);
            wall.lineTo(a.getX() + dx, a.getY() + dy);
            wall.closePath();
            sides.add(new Side(wall, normalY > 0 ? color("map.platformRecess") : color("map.platformBase")));
        }
    }

    boolean topVisible() {
        return topVisible;
    }

    void paint(Graphics2D graphics) {
        graphics.setStroke(new BasicStroke(1));
        for (Side side : sides) {
            graphics.setColor(side.fill);
            graphics.fill(side.contour);
            graphics.setColor(color("map.platformEdge"));
            graphics.draw(side.contour);
        }
        if (face == null) return;
        graphics.setColor(topVisible ? color("map.platformTop") : color("map.platformBase"));
        graphics.fill(face);
        graphics.setColor(color("map.platformEdge"));
        graphics.draw(face);
        if (bottomJoints != null) {
            graphics.setColor(color("map.platformRecess"));
            graphics.draw(bottomJoints);
        }
    }
}
