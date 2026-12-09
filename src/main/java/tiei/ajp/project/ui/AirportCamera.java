/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.awt.Point;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;

/**
 * Projects the ground and three-dimensional points with an orthographic camera that rotates around the site
 * center.
 */
public class AirportCamera {
    static final double MIN_Z = -8;
    private static final double DEFAULT_PITCH = Math.toRadians(34);
    private static final double TRACKBALL_GAIN = 4;
    private final double centerX, centerY, centerZ, spanX, spanY, spanZ, defaultYaw;
    private Rotation orientation;
    private Axis right, down, toward;
    private double zoom, offsetX, offsetY;

    /**
     * A view axis expressed in world coordinates for projecting points and bounds.
     */
    public static class Axis {
        private final double x, y, z;

        private Axis(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        double dot(double a, double b, double c) {
            return x * a + y * b + z * c;
        }

        double span(double a, double b, double c) {
            return Math.abs(x) * a + Math.abs(y) * b + Math.abs(z) * c;
        }
    }

    /**
     * Stores the view orientation as a unit quaternion. Compositions are normalized to keep the view axes
     * orthogonal.
     */
    public static class Rotation {
        private final double w, x, y, z;

        private Rotation(double w, double x, double y, double z) {
            this.w = w;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        Rotation times(Rotation b) {
            double nw = w * b.w - x * b.x - y * b.y - z * b.z;
            double nx = w * b.x + x * b.w + y * b.z - z * b.y;
            double ny = w * b.y - x * b.z + y * b.w + z * b.x;
            double nz = w * b.z + x * b.y - y * b.x + z * b.w;
            double norm = Math.sqrt(nw * nw + nx * nx + ny * ny + nz * nz);
            return new Rotation(nw / norm, nx / norm, ny / norm, nz / norm);
        }
    }

    AirportCamera(double minX, double minY, double maxX, double maxY, double maxZ) {
        centerX = (minX + maxX) / 2;
        centerY = (minY + maxY) / 2;
        centerZ = (MIN_Z + maxZ) / 2;
        spanX = Math.max(1, maxX - minX);
        spanY = Math.max(1, maxY - minY);
        spanZ = Math.max(1, maxZ - MIN_Z);
        defaultYaw = Math.min(Math.toRadians(18), Math.atan2(.19 * spanX, spanY));
        reset();
    }

    void reset() {
        double a = (Math.PI / 2 - DEFAULT_PITCH) / 2, b = -defaultYaw / 2;
        Rotation tilt = new Rotation(Math.cos(a), Math.sin(a), 0, 0);
        Rotation heading = new Rotation(Math.cos(b), 0, 0, Math.sin(b));
        setOrientation(tilt.times(heading));
        zoom = 1;
        offsetX = offsetY = 0;
    }

    private void setOrientation(Rotation q) {
        orientation = q;
        double w = q.w, x = q.x, y = q.y, z = q.z;
        right = new Axis(1 - 2 * (y * y + z * z), 2 * (x * y - w * z), 2 * (x * z + w * y));
        down = new Axis(2 * (x * y + w * z), 1 - 2 * (x * x + z * z), 2 * (y * z - w * x));
        toward = new Axis(2 * (x * z - w * y), 2 * (y * z + w * x), 1 - 2 * (x * x + y * y));
    }

    /**
     * Rotates the view using the angle and cross product between two virtual trackball rays. Dragging along the
     * edge can roll the view.
     *
     * @param from   the initial pointer position
     * @param to     the final pointer position
     * @param width  the viewport width in pixels
     * @param height the viewport height in pixels
     */
    void orbit(Point from, Point to, int width, int height) {
        double rx = Math.max(1, width - 1) / 2d, ry = Math.max(1, height - 1) / 2d;
        double ax = from.x / rx - 1, ay = from.y / ry - 1;
        double bx = to.x / rx - 1, by = to.y / ry - 1;
        // The vectors (ax, ay, -1) and (bx, by, -1) are pointer rays that extend beyond the trackball rim.
        double x = by - ay, y = ax - bx, z = ax * by - ay * bx;
        double cross = Math.sqrt(x * x + y * y + z * z);
        if (cross == 0) return;
        double half = .5 * TRACKBALL_GAIN * Math.atan2(cross, 1 + ax * bx + ay * by);
        double k = Math.sin(half) / cross;
        setOrientation(new Rotation(Math.cos(half), x * k, y * k, z * k).times(orientation));
        limitPan(width, height);
    }

    void pan(int dx, int dy, int width, int height) {
        offsetX += dx / (double) Math.max(1, width);
        offsetY += dy / (double) Math.max(1, height);
        limitPan(width, height);
    }

    /**
     * Zooms around the pointer and stores pan offsets as fractions of the viewport.
     *
     * @param turns  the mouse wheel rotation
     * @param x      the pointer's horizontal pixel position
     * @param y      the pointer's vertical pixel position
     * @param width  the viewport width in pixels
     * @param height the viewport height in pixels
     */
    void zoomAt(double turns, int x, int y, int width, int height) {
        double next = clamp(zoom * Math.exp(-.15 * turns), .4, 5);
        double factor = next / zoom;
        double anchorX = x / (double) Math.max(1, width) - .5;
        double anchorY = y / (double) Math.max(1, height) - .5;
        offsetX = anchorX + (offsetX - anchorX) * factor;
        offsetY = anchorY + (offsetY - anchorY) * factor;
        zoom = next;
        limitPan(width, height);
    }

    private double scale(int width, int height) {
        return zoom * Math.min(Math.max(1, width - 22) / right.span(spanX, spanY, spanZ),
                Math.max(1, height - 32) / down.span(spanX, spanY, spanZ));
    }

    private void limitPan(int width, int height) {
        double s = scale(width, height);
        double limitX = .5 + (right.span(spanX, spanY, spanZ) * s / 2 - Math.min(32, width * .25)) / Math.max(1, width);
        double limitY = .5 + (down.span(spanX, spanY, spanZ) * s / 2 - Math.min(32, height * .25)) / Math.max(1, height);
        offsetX = clamp(offsetX, -limitX, limitX);
        offsetY = clamp(offsetY, -limitY, limitY);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(value, max));
    }

    /**
     * Projects the ground using the same orthogonal basis as the three-dimensional points. An edge-on view
     * reduces the ground to a line.
     *
     * @param width  the viewport width in pixels
     * @param height the viewport height in pixels
     * @return the transform from ground coordinates to screen pixels
     */
    AffineTransform ground(int width, int height) {
        double s = scale(width, height);
        return new AffineTransform(s * right.x, s * down.x, s * right.y, s * down.y,
                width * (.5 + offsetX) - s * right.dot(centerX, centerY, centerZ),
                height * (.5 + offsetY) - s * down.dot(centerX, centerY, centerZ));
    }

    /**
     * Projects a world point to screen coordinates.
     *
     * @param x      the world x coordinate
     * @param y      the world y coordinate
     * @param z      the height above the ground
     * @param width  the viewport width in pixels
     * @param height the viewport height in pixels
     * @return the projected pixel position
     */
    Point2D point(double x, double y, double z, int width, int height) {
        double s = scale(width, height);
        double dx = x - centerX, dy = y - centerY, dz = z - centerZ;
        return new Point2D.Double(width * (.5 + offsetX) + s * right.dot(dx, dy, dz),
                height * (.5 + offsetY) + s * down.dot(dx, dy, dz));
    }

    /**
     * Measures a point's depth along the viewing direction.
     *
     * @param x the world x coordinate
     * @param y the world y coordinate
     * @param z the height above the ground
     * @return the depth, with larger values closer to the viewer
     */
    double depth(double x, double y, double z) {
        return toward.dot(x, y, z);
    }

    /**
     * Measures how much the world's upward direction faces the viewer.
     *
     * @return the upward component of the viewing axis, negative when viewed from below
     */
    double upFacing() {
        return toward.z;
    }
}
