/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.awt.Cursor;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import javax.swing.ButtonModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;

/**
 * Passes mouse gestures from the map and zone buttons to the camera, then refreshes the view and hit areas.
 */
public class MapGestures extends MouseAdapter {
    private static final int DRAG_THRESHOLD = 4;
    private final JComponent map;
    private final AirportCamera camera;
    private final Runnable viewChanged;
    private Point start, previous;
    private JButton pressedButton;
    private boolean dragging, panning;

    MapGestures(JComponent map, AirportCamera camera, Runnable viewChanged) {
        this.map = map;
        this.camera = camera;
        this.viewChanged = viewChanged;
        map.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        attach(map);
    }

    /**
     * Registers drag and wheel listeners while preserving the zone buttons' native click and keyboard behavior.
     *
     * @param surface the map component or zone button that receives the gestures
     */
    void attach(JComponent surface) {
        surface.addMouseListener(this);
        surface.addMouseMotionListener(this);
        surface.addMouseWheelListener(this);
    }

    private Point mapPoint(MouseEvent e) {
        return SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), map);
    }

    @Override
    public void mousePressed(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e)) return;
        start = previous = mapPoint(e);
        pressedButton = e.getComponent() instanceof JButton button ? button : null;
        panning = e.isShiftDown();
        dragging = false;
    }

    @Override
    public void mouseDragged(MouseEvent e) {
        if (start == null) return;
        Point point = mapPoint(e);
        if (!dragging) {
            if (start.distanceSq(point) < DRAG_THRESHOLD * DRAG_THRESHOLD) return;
            dragging = true;
            if (pressedButton != null) {
                // Clear the armed state before releasing the pressed state so a drag does not select the zone.
                ButtonModel model = pressedButton.getModel();
                model.setArmed(false);
                model.setPressed(false);
            }
        }
        int dx = point.x - previous.x, dy = point.y - previous.y;
        if (dx == 0 && dy == 0) return;
        if (panning) camera.pan(dx, dy, map.getWidth(), map.getHeight());
        else camera.orbit(previous, point, map.getWidth(), map.getHeight());
        previous = point;
        viewChanged.run();
        e.consume();
    }

    @Override
    public void mouseReleased(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e)) return;
        if (dragging) e.consume();
        start = previous = null;
        pressedButton = null;
        dragging = false;
    }

    @Override
    public void mouseWheelMoved(MouseWheelEvent e) {
        Point point = mapPoint(e);
        camera.zoomAt(e.getPreciseWheelRotation(), point.x, point.y, map.getWidth(), map.getHeight());
        viewChanged.run();
        e.consume();
    }
}
