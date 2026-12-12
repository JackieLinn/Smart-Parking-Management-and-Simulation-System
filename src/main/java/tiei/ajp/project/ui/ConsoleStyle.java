/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.awt.*;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import javax.swing.plaf.metal.DefaultMetalTheme;
import javax.swing.plaf.metal.MetalLookAndFeel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;

/**
 * Loads the console palette and provides Swing component styles.
 */
public class ConsoleStyle {
    private static final Map<String, Color> DARK = loadPalette("dark");
    private static final Map<String, Color> LIGHT = loadPalette("light");
    static Color BG, PAPER, NAV, FIELD, RAISED, HOVER, INK, MUTED, LINE, TEAL, PALE, CORAL, AMBER, GREEN;
    static {
        applyPalette();
    }
    static final Font BASE = font("Hiragino Sans GB", Font.SANS_SERIF);
    static final Font MONO = font("Menlo", Font.MONOSPACED);

    private ConsoleStyle() {
    }

    private static Map<String, Color> loadPalette(String mode) {
        Properties values = new Properties();
        try (var input = ConsoleStyle.class.getResourceAsStream("/themes/" + mode + ".properties")) {
            values.load(input);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        Map<String, Color> colors = new HashMap<>();
        for (String key : values.stringPropertyNames()) {
            String hex = values.getProperty(key);
            int value = (int) Long.parseLong(hex.substring(1), 16);
            colors.put(key, new Color(value, hex.length() == 9));
        }
        return Map.copyOf(colors);
    }

    static Color color(String key) {
        return (ConsolePreferences.light() ? LIGHT : DARK).get(key);
    }

    private static void applyPalette() {
        BG = color("background");
        PAPER = color("surface");
        NAV = color("navigation");
        FIELD = color("field");
        RAISED = color("raised");
        HOVER = color("hover");
        INK = color("text");
        MUTED = color("muted");
        LINE = color("border");
        TEAL = color("accent");
        PALE = color("selection");
        CORAL = color("danger");
        AMBER = color("warning");
        GREEN = color("success");
    }

    private static Font font(String preferred, String fallback) {
        var families = Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames(Locale.ROOT));
        return new Font(families.contains(preferred) ? preferred : fallback, Font.PLAIN, 13);
    }

    /**
     * Installs the JDK look and feel and applies consistent colors to editors, drop-down lists, and dialogs
     * before windows are created.
     *
     * @throws UnsupportedLookAndFeelException if Swing cannot install Metal
     */
    public static void install() throws UnsupportedLookAndFeelException {
        applyPalette();
        MetalLookAndFeel.setCurrentTheme(new ConsoleTheme());
        UIManager.setLookAndFeel(new MetalLookAndFeel());
        JComponent.setDefaultLocale(ConsolePreferences.language());
        UIManager.getDefaults().setDefaultLocale(ConsolePreferences.language());
        var fieldBorder = BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LINE), new EmptyBorder(3, 6, 3, 6));
        UIManager.getDefaults().putDefaults(new Object[]{
                "OptionPane.okButtonText", UiText.t("dialog.ok"), "OptionPane.cancelButtonText", UiText.t("dialog.cancel"),
                "OptionPane.yesButtonText", UiText.t("dialog.yes"), "OptionPane.noButtonText", UiText.t("dialog.no"),
                "Panel.background", PAPER, "OptionPane.background", PAPER, "OptionPane.messageForeground", INK,
                "Label.disabledForeground", MUTED, "Button.disabledText", MUTED, "Button.select", PALE,
                "ComboBox.background", FIELD, "ComboBox.foreground", INK, "ComboBox.selectionBackground", PALE,
                "ComboBox.selectionForeground", INK, "ComboBox.disabledForeground", MUTED,
                "CheckBox.background", PAPER, "CheckBox.foreground", INK,
                RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON,
                "TabbedPaneUI", ConsoleTabsUI.class.getName(), "TabbedPane.background", NAV,
                "TabbedPane.tabInsets", new Insets(5, 10, 5, 10), "TabbedPane.focus", TEAL,
                "TabbedPane.tabAreaInsets", new Insets(0, 0, 8, 0), "TabbedPane.selectedTabPadInsets", new Insets(0, 0, 0, 0),
                "TabbedPane.contentBorderInsets", new Insets(0, 0, 0, 0),
                "TableHeader.background", NAV, "TableHeader.foreground", MUTED,
                "Table.selectionBackground", PALE, "Table.selectionForeground", INK,
                "TextField.border", fieldBorder, "FormattedTextField.border", fieldBorder,
                "ScrollBar.width", 11, "ScrollBar.thumb", LINE, "ScrollBar.track", FIELD,
                "ToolTip.background", RAISED, "ToolTip.foreground", INK,
                "ToolTip.border", BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LINE), new EmptyBorder(4, 6, 4, 6))
        });
        for (String type : new String[]{"TextField", "FormattedTextField", "PasswordField", "TextArea", "EditorPane"}) {
            UIManager.put(type + ".background", FIELD);
            UIManager.put(type + ".foreground", INK);
            UIManager.put(type + ".caretForeground", TEAL);
            UIManager.put(type + ".selectionBackground", PALE);
            UIManager.put(type + ".selectionForeground", INK);
            UIManager.put(type + ".inactiveForeground", MUTED);
        }
    }

    /**
     * Marks the current tab with a cyan underline and preserves Swing focus, keyboard navigation, and
     * accessibility.
     */
    public static class ConsoleTabsUI extends BasicTabbedPaneUI {
        public static ComponentUI createUI(JComponent component) {
            return new ConsoleTabsUI();
        }

        @Override
        protected void paintTabBackground(Graphics g, int place, int index, int x, int y, int w, int h, boolean selected) {
            g.setColor(selected ? PALE : RAISED);
            g.fillRect(x, y, w, h);
        }

        @Override
        protected void paintTabBorder(Graphics g, int place, int index, int x, int y, int w, int h, boolean selected) {
            if (selected) {
                g.setColor(TEAL);
                g.fillRect(x, y + h - 2, w, 2);
            }
        }

        @Override
        protected void paintContentBorder(Graphics g, int placement, int selectedIndex) {
        }
    }

    /**
     * Supplies colors and fonts to Swing's painters so menus, forms, and scroll bars share the window theme.
     */
    public static class ConsoleTheme extends DefaultMetalTheme {
        private final FontUIResource font = new FontUIResource(BASE);

        @Override
        public String getName() {
            return "MIA";
        }

        @Override
        protected ColorUIResource getBlack() {
            return new ColorUIResource(INK);
        }

        @Override
        protected ColorUIResource getWhite() {
            return new ColorUIResource(FIELD);
        }

        @Override
        protected ColorUIResource getPrimary1() {
            return new ColorUIResource(LINE);
        }

        @Override
        protected ColorUIResource getPrimary2() {
            return new ColorUIResource(HOVER);
        }

        @Override
        protected ColorUIResource getPrimary3() {
            return new ColorUIResource(PALE);
        }

        @Override
        protected ColorUIResource getSecondary1() {
            return new ColorUIResource(LINE);
        }

        @Override
        protected ColorUIResource getSecondary2() {
            return new ColorUIResource(RAISED);
        }

        @Override
        protected ColorUIResource getSecondary3() {
            return new ColorUIResource(PAPER);
        }

        @Override
        public ColorUIResource getFocusColor() {
            return new ColorUIResource(TEAL);
        }

        @Override
        public ColorUIResource getControlDisabled() {
            return new ColorUIResource(MUTED);
        }

        @Override
        public FontUIResource getControlTextFont() {
            return font;
        }

        @Override
        public FontUIResource getSystemTextFont() {
            return font;
        }

        @Override
        public FontUIResource getUserTextFont() {
            return font;
        }

        @Override
        public FontUIResource getMenuTextFont() {
            return font;
        }
    }

    static JLabel label(String value, int size, Color ink, boolean bold) {
        JLabel label = new JLabel(value) {
            @Override
            public Dimension getPreferredSize() {
                Dimension size = super.getPreferredSize();
                return new Dimension(size.width + (getText() == null || getText().isEmpty() ? 0 : 4), size.height);
            }
        };
        label.setFont(BASE.deriveFont(bold ? Font.BOLD : Font.PLAIN, (float) size));
        label.setForeground(ink);
        return label;
    }

    static void wrapText(JLabel label, String text) {
        label.setText(text.isEmpty() ? "" : "<html>" + text.replace("&", "&amp;")
                .replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>") + "</html>");
    }

    static JPanel row(int gap) {
        return clear(new FlowLayout(FlowLayout.LEADING, gap, 4));
    }

    static JPanel wrappingRow(JComponent... components) {
        return wrappingRow(components, null);
    }

    static JPanel wrappingRowWithTrailing(JComponent trailing, JComponent... leading) {
        var components = java.util.Arrays.copyOf(leading, leading.length + 1, JComponent[].class);
        components[leading.length] = trailing;
        return wrappingRow(components, trailing);
    }

    private static JPanel wrappingRow(JComponent[] components, JComponent trailing) {
        JPanel panel = new JPanel(null) {
            @Override
            public Dimension getPreferredSize() {
                return measure(getWidth(), false);
            }

            @Override
            public void setBounds(int x, int y, int width, int height) {
                int previousHeight = getPreferredSize().height;
                super.setBounds(x, y, width, height);
                if (getPreferredSize().height != previousHeight) revalidate();
            }

            @Override
            public void doLayout() {
                measure(getWidth(), true);
            }

            private Dimension measure(int width, boolean position) {
                int rowTop = 0, rowHeight = 0, nextX = 0, columnsWidth = 0;
                for (var component : components) {
                    if (!component.isVisible()) continue;
                    Dimension size = component.getPreferredSize();
                    int itemWidth = width > 0 ? Math.min(size.width, width) : size.width;
                    if (nextX > 0 && width > 0 && nextX + itemWidth > width) {
                        rowTop += rowHeight + 4;
                        rowHeight = 0;
                        nextX = 0;
                    }
                    if (position) {
                        int x = component == trailing ? width - itemWidth : nextX;
                        component.setBounds(Math.max(0, x), rowTop, itemWidth, size.height);
                    }
                    rowHeight = Math.max(rowHeight, size.height);
                    columnsWidth = Math.max(columnsWidth, nextX + itemWidth);
                    nextX += itemWidth + 8;
                }
                return new Dimension(columnsWidth, rowTop + rowHeight);
            }
        };
        panel.setOpaque(false);
        for (var component : components) panel.add(component);
        return panel;
    }

    static JPanel clear(LayoutManager layout) {
        JPanel panel = new JPanel(layout);
        panel.setOpaque(false);
        return panel;
    }

    static JPanel card(LayoutManager layout, int padding) {
        JPanel panel = new JPanel(layout);
        panel.setBackground(PAPER);
        panel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LINE), new EmptyBorder(padding, padding, padding, padding)));
        return panel;
    }

    static JButton button(String text, boolean primary) {
        JButton button = new JButton(text) {
            @Override
            protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color surface = primary ? TEAL : RAISED;
                if (!isEnabled()) surface = NAV;
                else if (getModel().isPressed()) surface = primary ? color("button.primaryPressed") : PALE;
                else if (getModel().isRollover()) surface = primary ? color("button.primaryHover") : HOVER;
                g.setColor(surface);
                g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 6, 6);
                g.setColor(isFocusOwner() ? INK : primary ? surface : LINE);
                g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 6, 6);
                g.dispose();
                super.paintComponent(graphics);
            }
        };
        button.setFont(BASE.deriveFont(primary ? Font.BOLD : Font.PLAIN, 13f));
        button.setForeground(primary ? color("button.primaryText") : INK);
        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setBorderPainted(false);
        button.setFocusPainted(false);
        button.setBorder(new EmptyBorder(6, 12, 6, 12));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return button;
    }

    static JScrollPane scroll(Component content) {
        JScrollPane pane = new JScrollPane(content);
        pane.setBorder(BorderFactory.createEmptyBorder());
        pane.getViewport().setBackground(content instanceof JTable ? PAPER : BG);
        pane.getVerticalScrollBar().setUnitIncrement(22);
        if (content instanceof JTable table) pane.getViewport().addChangeListener(event -> fitColumns(table, false, true));
        return pane;
    }

    /**
     * Creates a scrollable page body that follows the viewport width and scrolls vertically when the content is
     * taller.
     *
     * @param layout the layout manager for the page body
     * @return the page body panel
     */
    static JPanel scrollBody(LayoutManager layout) {
        return new PageBody(layout);
    }

    public static class PageBody extends JPanel implements Scrollable {
        PageBody(LayoutManager layout) {
            super(layout);
            setOpaque(false);
        }

        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return 22;
        }

        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return Math.max(22, visible.height - 22);
        }

        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        public boolean getScrollableTracksViewportHeight() {
            return getParent() instanceof JViewport viewport && getPreferredSize().height <= viewport.getHeight();
        }
    }

    /**
     * Arranges two components side by side in a wide window and stacks them in a narrow window.
     *
     * @param left       the component normally shown on the left
     * @param right      the component normally shown on the right
     * @param breakpoint the viewport width at which the columns switch to a stack
     * @param fraction   the share of the available width given to the left column
     * @param gap        the spacing between components
     * @return the responsive panel
     */
    static JPanel responsiveColumns(JComponent left, JComponent right, int breakpoint, double fraction, int gap) {
        return responsiveColumns(left, right, breakpoint, fraction, gap, false);
    }

    static JPanel responsiveColumns(JComponent left, JComponent right, int breakpoint, double fraction, int gap, boolean equalHeight) {
        JPanel panel = new JPanel(null) {
            @Override
            public Dimension getPreferredSize() {
                Dimension first = left.getPreferredSize(), second = right.getPreferredSize();
                boolean stacked = getWidth() > 0 && getWidth() < breakpoint;
                return new Dimension(first.width + second.width + gap, stacked ? first.height + second.height + gap : Math.max(first.height, second.height));
            }

            @Override
            public void setBounds(int x, int y, int w, int h) {
                boolean changed = (getWidth() < breakpoint) != (w < breakpoint);
                super.setBounds(x, y, w, h);
                if (changed) revalidate();
            }

            @Override
            public void doLayout() {
                int w = getWidth(), firstHeight = left.getPreferredSize().height, secondHeight = right.getPreferredSize().height;
                if (w < breakpoint) {
                    left.setBounds(0, 0, w, firstHeight);
                    right.setBounds(0, firstHeight + gap, w, secondHeight);
                } else {
                    int firstWidth = (int) Math.round((w - gap) * fraction);
                    if (equalHeight) firstHeight = secondHeight = Math.max(firstHeight, secondHeight);
                    left.setBounds(0, 0, firstWidth, firstHeight);
                    right.setBounds(firstWidth + gap, 0, w - firstWidth - gap, secondHeight);
                }
            }
        };
        panel.setOpaque(false);
        panel.add(left);
        panel.add(right);
        return panel;
    }

    static void styleTable(JTable table) {
        table.setFont(BASE);
        table.setForeground(INK);
        table.setBackground(PAPER);
        table.setSelectionBackground(PALE);
        table.setSelectionForeground(INK);
        table.setGridColor(LINE);
        table.setShowVerticalLines(false);
        table.setRowHeight(31);
        table.setIntercellSpacing(new Dimension(0, 1));
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        var inset = new EmptyBorder(0, 6, 0, 6);
        var activeEdge = BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 2, 0, 0, TEAL), new EmptyBorder(0, 4, 0, 6));
        DefaultTableCellRenderer cells = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean selected, boolean focus, int row, int column) {
                super.getTableCellRendererComponent(t, v, selected, focus, row, column);
                if (!focus) setBorder(selected && column == 0 ? activeEdge : inset);
                return this;
            }
        };
        table.setDefaultRenderer(Object.class, cells);
        JTableHeader header = table.getTableHeader();
        header.setReorderingAllowed(false);
        header.setBackground(NAV);
        header.setForeground(MUTED);
        header.setFont(BASE.deriveFont(Font.BOLD, 12f));
        TableCellRenderer defaultHeader = header.getDefaultRenderer();
        var headerEdge = BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, LINE), inset);
        header.setDefaultRenderer((t, v, selected, focus, row, column) -> {
            Component result = defaultHeader.getTableCellRendererComponent(t, v, selected, focus, row, column);
            if (result instanceof JLabel renderer) {
                renderer.setHorizontalAlignment(SwingConstants.LEADING);
                renderer.setBorder(headerEdge);
                renderer.setOpaque(true);
                renderer.setBackground(NAV);
                renderer.setForeground(MUTED);
            }
            return result;
        });
        table.getModel().addTableModelListener(event -> fitColumns(table, false, false));
        fitColumns(table, true, false);
    }

    private static void fitColumns(JTable table, boolean initial, boolean visibleOnly) {
        var body = table.getFontMetrics(table.getFont());
        var heading = table.getFontMetrics(table.getTableHeader().getFont());
        var model = table.getModel();
        // Measure new data near both ends of the view without sizing tens of thousands of settled visits on the EDT.
        int rows = model.getRowCount();
        Rectangle visible = table.getVisibleRect();
        int first = Math.max(0, table.rowAtPoint(new Point(0, visible.y)));
        int last = Math.min(rows, Math.max(first + 1, (visible.y + visible.height) / table.getRowHeight() + 1));
        for (int i = 0; i < table.getColumnCount(); i++) {
            var column = table.getColumnModel().getColumn(i);
            int index = column.getModelIndex();
            int width = heading.stringWidth(String.valueOf(column.getHeaderValue())) + 20;
            for (int row = first; row < last; row++) {
                width = Math.max(width, body.stringWidth(String.valueOf(table.getValueAt(row, i))) + 16);
            }
            if (!visibleOnly) {
                for (int row = 0; row < Math.min(rows, 100); row++) {
                    width = Math.max(width, body.stringWidth(String.valueOf(model.getValueAt(row, index))) + 16);
                    width = Math.max(width, body.stringWidth(String.valueOf(model.getValueAt(rows - row - 1, index))) + 16);
                }
            }
            if (initial || width > column.getPreferredWidth()) {
                column.setPreferredWidth(width);
                column.setWidth(width);
            }
        }
    }

    static void fitFont(Graphics2D graphics, Font font, String text, int width) {
        int natural = graphics.getFontMetrics(font).stringWidth(text);
        if (natural > width) font = font.deriveFont(Math.max(1f, font.getSize2D() * Math.max(1, width) / natural));
        graphics.setFont(font);
    }

    static JLabel mono(String content, int size, Color color) {
        JLabel label = label(content, size, color, true);
        label.setFont(MONO.deriveFont(Font.BOLD, (float) size));
        return label;
    }
}
