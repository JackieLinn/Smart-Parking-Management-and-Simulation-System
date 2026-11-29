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

/** 将画布及分区按钮上的鼠标手势传给相机，视角变化后通知地图重绘并更新命中区域。 */
final class MapGestures extends MouseAdapter {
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

    /** 分区原生按钮负责单击及键盘操作，拖动和滚轮由画布统一控制。 */
    void attach(JComponent surface) {
        surface.addMouseListener(this);
        surface.addMouseMotionListener(this);
        surface.addMouseWheelListener(this);
    }

    private Point mapPoint(MouseEvent e) {
        return SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), map);
    }

    @Override public void mousePressed(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e)) return;
        start = previous = mapPoint(e);
        pressedButton = e.getComponent() instanceof JButton button ? button : null;
        panning = e.isShiftDown();
        dragging = false;
    }

    @Override public void mouseDragged(MouseEvent e) {
        if (start == null) return;
        Point point = mapPoint(e);
        if (!dragging) {
            if (start.distanceSq(point) < DRAG_THRESHOLD * DRAG_THRESHOLD) return;
            dragging = true;
            if (pressedButton != null) {
                // 先取消 armed，再结束 pressed，释放鼠标时就不会触发按钮的选区动作。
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

    @Override public void mouseReleased(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e)) return;
        if (dragging) e.consume();
        start = previous = null;
        pressedButton = null;
        dragging = false;
    }

    @Override public void mouseWheelMoved(MouseWheelEvent e) {
        Point point = mapPoint(e);
        camera.zoomAt(e.getPreciseWheelRotation(), point.x, point.y, map.getWidth(), map.getHeight());
        viewChanged.run();
        e.consume();
    }
}
