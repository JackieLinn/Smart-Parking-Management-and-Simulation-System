package tiei.ajp.project.ui;

import java.awt.*;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 根据地图视角投影航站楼和六座登机厅，绘制可见立面并提供建筑遮挡查询。 */
final class AirportTerminal {
    static final int HEIGHT = 32;
    static final List<String> HALLS = List.of("H1", "H2", "H3", "H4", "H5", "H6");
    static final int HALL_STEP = 112;
    private static final Color OUTLINE = new Color(0x7896a8), GLASS = new Color(0x172f41),
        MULLION = new Color(0x718d9c), HIGHLIGHT = new Color(0x68dfef);
    private final List<Building> buildings = new ArrayList<>();

    /** 各个立面的屏幕轮廓、窗带和窗框；只生成朝向观察者的立面。 */
    private static class Wall {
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
            g.setColor(GLASS);
            g.fill(windows);
            g.setColor(MULLION);
            g.setStroke(new BasicStroke(.7f));
            g.draw(dividers);
        }
    }

    /** 一座建筑的屋顶和可见外墙同时用于绘图和地面遮挡判定。 */
    private static class Building {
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
            g.setColor(new Color(hall.isEmpty() ? 0x335467 : selected ? 0x37667a : 0x486679));
            g.fill(roof);
            g.setColor(new Color(0x56788a));
            g.setStroke(new BasicStroke(.7f));
            g.draw(seams);
            g.setColor(selected ? HIGHLIGHT : OUTLINE);
            g.setStroke(new BasicStroke(1));
            g.draw(roof);
            if (!hall.isEmpty()) {
                g.setColor(selected ? HIGHLIGHT : new Color(0xe4f3fb));
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
                FontMetrics fm = g.getFontMetrics();
                g.drawString(hall, (float) (label.getX() - fm.stringWidth(hall) / 2d),
                    (float) (label.getY() + (fm.getAscent() - fm.getDescent()) / 2d));
            }
        }
    }

    /** 更新相机投影。各登机厅沿 X 轴并排，航站楼在它们后侧，沿两条轴确定遮挡顺序。 */
    void project(AirportCamera camera, int width, int height) {
        buildings.clear();
        AffineTransform ground = camera.ground(width, height);
        Point2D groundOrigin = camera.point(0, 0, 0, width, height);
        Point2D raised = camera.point(0, 0, 1, width, height);
        double riseX = raised.getX() - groundOrigin.getX(), riseY = raised.getY() - groundOrigin.getY();
        double originDepth = camera.depth(0, 0, 0);
        double sideX = camera.depth(1, 0, 0) - originDepth;
        double sideY = camera.depth(0, 1, 0) - originDepth;
        for (int i = 0; i < HALLS.size(); i++)
            buildings.add(building(ground, riseX, riseY, sideX, sideY, HALLS.get(i), 10 + i * HALL_STEP, -17, 57, 66, 24));
        if (sideX < 0) Collections.reverse(buildings);
        Building spine = building(ground, riseX, riseY, sideX, sideY, "", -7, -63, 675, 46, HEIGHT);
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
            walls.add(wall(ground, fx, y, fx, y + d, roofX, roofY, d, sideX > 0 ? 0x304859 : 0x263f50));
        }
        if (Math.abs(sideY) > 1e-8) {
            int fy = sideY > 0 ? y + d : y;
            walls.add(wall(ground, x, fy, x + w, fy, roofX, roofY, w, sideY > 0 ? 0x425d6c : 0x365264));
        }
        Point2D label = roofPlane.transform(new Point2D.Double(x + w / 2d, y + d / 2d), null);
        return new Building(hall, roof, roofPlane.createTransformedShape(seams), label, walls);
    }

    private static Wall wall(AffineTransform ground, int x1, int y1, int x2, int y2,
                             double roofX, double roofY, int length, int color) {
        Point2D a = ground.transform(new Point2D.Double(x1, y1), null);
        Point2D b = ground.transform(new Point2D.Double(x2, y2), null);
        // 以面宽和面高为单位，由外墙的局部坐标一次变换到屏幕。
        AffineTransform face = new AffineTransform(b.getX() - a.getX(), b.getY() - a.getY(),
                roofX, roofY, a.getX(), a.getY());
        Path2D frames = new Path2D.Double();
        for (int u = 7; u < length - 2; u += 9) {
            frames.moveTo((double) u / length, .23);
            frames.lineTo((double) u / length, .76);
        }
        return new Wall(face.createTransformedShape(new Rectangle2D.Double(0, 0, 1, 1)), new Color(color),
                face.createTransformedShape(new Rectangle2D.Double(.025, .23, .95, .53)), face.createTransformedShape(frames));
    }

    /** 输入屏幕坐标，判断其对应地面是否被建筑遮挡。 */
    boolean contains(double x, double y) {
        for (Building building : buildings) if (building.covers(x, y)) return true;
        return false;
    }

    void paint(Graphics2D g, List<String> served, boolean roofVisible) {
        for (Building building : buildings) building.paint(g, served.contains(building.hall), roofVisible);
    }

    /** 在地面坐标系绘制航站楼前道路和各大厅过街线。 */
    void drawApron(Graphics2D g) {
        g.setColor(new Color(0x203949));
        g.fillRect(-9, -64, 680, 127);
        g.setColor(new Color(0x365163));
        for (int y = 14; y <= 57; y += 9) g.drawLine(-7, y, 662, y);
        g.setColor(new Color(0x89a8b4));
        for (int i = 0; i < HALLS.size(); i++)
            for (int n = 0; n < 6; n++)
                g.drawLine(30 + i * HALL_STEP + n * 2, 67, 30 + i * HALL_STEP + n * 2, 76);
    }
}
