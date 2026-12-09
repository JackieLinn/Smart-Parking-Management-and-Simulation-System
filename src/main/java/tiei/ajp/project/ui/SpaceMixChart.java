/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.awt.*;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.util.Locale;
import javax.swing.*;

import static tiei.ajp.project.ui.ConsoleStyle.*;

/**
 * Charts mutually exclusive occupied, free, and reserved counts and provides a screen-reader summary.
 */
public class SpaceMixChart extends JPanel {
    private static final String[] NAMES = {"实占", "空闲", "已预留", "已停用"};
    private static final Color[] COLORS = {
            new Color(0x7bd6bf), new Color(0x4d86a6), new Color(0x9bd78b), new Color(0x9aa4ad)};
    private final long[] counts = {-1, 0, 0, 0};
    private long total;

    SpaceMixChart() {
        setName("space-mix");
        setOpaque(false);
        setFocusable(true);
        setPreferredSize(new Dimension(190, 100));
        update(0, 0, 0, 0);
    }

    void update(long used, long free, long reserved, long disabled) {
        if (counts[0] == used && counts[1] == free && counts[2] == reserved && counts[3] == disabled)
            return;
        counts[0] = used;
        counts[1] = free;
        counts[2] = reserved;
        counts[3] = disabled;
        total = used + free + reserved + disabled;
        StringBuilder text = new StringBuilder("总车位 ").append(total);
        for (int i = 0; i < counts.length; i++)
            text.append("，").append(NAMES[i]).append(' ').append(counts[i]);
        getAccessibleContext().setAccessibleName(text.toString());
        setToolTipText(text.toString());
        repaint();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int d = Math.min(98, Math.min(getHeight() - 6, Math.max(50, getWidth() - 90))), cx = d / 2 + 2,
                cy = getHeight() / 2;
        int thickness = Math.max(7, d / 9), r = d / 2 - thickness / 2;
        Ellipse2D ring = new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r);
        g.setStroke(new BasicStroke(thickness, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
        g.setColor(new Color(0x314858));
        g.draw(ring);
        double start = 90;
        for (int i = 0; i < counts.length; i++)
            if (counts[i] > 0) {
                g.setColor(COLORS[i]);
                if (counts[i] == total) {
                    g.draw(ring);
                    break;
                }
                double arc = 360d * counts[i] / total, gap = Math.min(2, arc / 4);
                g.draw(new Arc2D.Double(ring.getBounds2D(), start - gap / 2, -arc + gap, Arc2D.OPEN));
                start -= arc;
            }
        String all = String.format(Locale.ROOT, "%,d", total);
        Font number = MONO.deriveFont(Font.BOLD, Math.min(30, d * .31f));
        int textWidth = g.getFontMetrics(number).stringWidth(all);
        if (textWidth > 2 * r - thickness - 3)
            number = number.deriveFont(number.getSize2D() * (2 * r - thickness - 3) / textWidth);
        g.setColor(INK);
        g.setFont(number);
        g.drawString(all, cx - g.getFontMetrics().stringWidth(all) / 2, cy + 3);
        g.setColor(MUTED);
        g.setFont(BASE.deriveFont(11f));
        g.drawString("总车位", cx - g.getFontMetrics().stringWidth("总车位") / 2, cy + 19);
        int left = d + Math.min(17, Math.max(6, (getWidth() - 180) / 4)), right = getWidth() - 2;
        for (int i = 0; i < counts.length; i++) {
            int y = cy - 16 + i * 19;
            g.setColor(COLORS[i]);
            g.fillRect(left, y - 6, 7, 7);
            g.setColor(MUTED);
            g.setFont(BASE.deriveFont(12f));
            g.drawString(NAMES[i], left + 12, y + 1);
            String value = String.format(Locale.ROOT, "%,d", counts[i]);
            g.setColor(INK);
            g.setFont(MONO.deriveFont(Font.BOLD, 13f));
            g.drawString(value, right - g.getFontMetrics().stringWidth(value), y + 1);
        }
        if (isFocusOwner()) {
            g.setColor(TEAL);
            g.setStroke(new BasicStroke(1));
            g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
        }
        g.dispose();
    }
}
