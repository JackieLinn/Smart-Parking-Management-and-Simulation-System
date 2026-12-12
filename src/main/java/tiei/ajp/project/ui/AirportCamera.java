/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;

/**
 * Projects the ground and three-dimensional points with an orthographic camera that rotates around the site
 * center.
 */
public class AirportCamera {
    static final double MIN_Z = -8;
    private static final double DEFAULT_PITCH = Math.toRadians(34);
    private static final double MIN_PITCH = Math.toRadians(15);
    private static final double MAX_PITCH = Math.PI / 2;
    private final double centerX, centerY, centerZ, spanX, spanY, spanZ, defaultYaw;
    private Axis right, down, toward;
    private double yaw, pitch;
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
        yaw = defaultYaw;
        pitch = DEFAULT_PITCH;
        updateAxes();
        zoom = 1;
        offsetX = offsetY = 0;
    }

    private void updateAxes() {
        double sinYaw = Math.sin(yaw), cosYaw = Math.cos(yaw);
        double sinPitch = Math.sin(pitch), cosPitch = Math.cos(pitch);
        right = new Axis(cosYaw, sinYaw, 0);
        down = new Axis(-sinYaw * sinPitch, cosYaw * sinPitch, -cosPitch);
        toward = new Axis(-sinYaw * cosPitch, cosYaw * cosPitch, sinPitch);
    }

    /**
     * Rotates around the map's vertical axis and limits pitch to an above-ground view.
     *
     * @param dx     the horizontal drag distance in pixels
     * @param dy     the vertical drag distance in pixels
     * @param width  the viewport width in pixels
     * @param height the viewport height in pixels
     */
    void orbit(int dx, int dy, int width, int height) {
        yaw = Math.IEEEremainder(yaw + Math.PI * dx / Math.max(1, width), Math.TAU);
        pitch = clamp(pitch - MAX_PITCH * dy / Math.max(1, height), MIN_PITCH, MAX_PITCH);
        updateAxes();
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
     * Projects the ground using the same orthogonal basis as the three-dimensional points.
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
     * @return the upward component of the viewing axis
     */
    double upFacing() {
        return toward.z;
    }
}
