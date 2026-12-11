/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.Comparator;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import javax.swing.*;

import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.SecurityIncident;
import tiei.ajp.project.model.SpaceOccupancy;

import static tiei.ajp.project.ui.OverviewData.Space;
import static tiei.ajp.project.ui.OverviewData.Status;
import static tiei.ajp.project.ui.ConsoleStyle.*;

/**
 * Uses a shared parking snapshot to update capacity charts, the airport map, security activity, and the
 * keyboard-accessible space map.
 */
public class Overview extends JPanel implements Scrollable {
    private static final String ALL = "全场车位", ALL_BLOCKS = "全部车位组", ALL_LANES = "全部通道";
    private static final String AIRPORT_HINT = "单击分区看通道 · 拖动翻转 · 滚轮缩放";
    private static final String AIRPORT_HELP = "单击分区查看通道，拖动可翻到底面，Shift 拖动平移，滚轮缩放";

    private enum Level {AIRPORT, ZONE, LANE}

    private static final Map<Status, Color> COLORS = Map.of(Status.FREE, new Color(0x75a0b8),
            Status.RESERVED, new Color(0x9bd78b), Status.OCCUPIED, new Color(0x7bd6bf),
            Status.WRONG, new Color(0xff8a80), Status.OVERSTAY, new Color(0xffbf69),
            Status.DISABLED, new Color(0x9aa4ad));
    private static final Map<Status, Color> SURFACES = Map.of(Status.FREE, new Color(0x112634), Status.RESERVED,
            new Color(0x213a2e), Status.OCCUPIED, new Color(0x143031), Status.WRONG, new Color(0x42282c),
            Status.OVERSTAY, new Color(0x493922), Status.DISABLED, new Color(0x30383e));
    private final ParkingDesk desk;
    private final Runnable showSecurity;
    private final SpaceMixChart mix = new SpaceMixChart();
    private final AirportMap airport;
    private final ZoneLaneMap laneMap;
    private final JPanel mapPages = clear(new CardLayout()), detailHost = clear(new BorderLayout());
    private final JPanel board, boardFilters = clear(new FlowLayout(FlowLayout.LEADING, 5, 0));
    private final JLabel viewTitle = label("机场布局示意", 16, INK, true),
            gestureHint = label(AIRPORT_HINT, 11, MUTED, false);
    private final JButton resetView = button("复位", false), back = button("返回机场", false);
    private Level level = Level.AIRPORT;
    private final JComboBox<String> scope = new JComboBox<>(), blocks = new JComboBox<>(), lanes = new JComboBox<>(),
            kinds = new JComboBox<>();
    private final JLabel rate = mono("—", 14, INK), parked = mono("—", 13, INK), inbound = mono("—", 13, INK);
    private final JPanel zoneRows = clear(new GridLayout(0, 1, 0, 2));
    private final List<String> zones;
    private final Map<String, ZoneGuide> guides = new HashMap<>();
    private final JLabel pending = label("0 条待处理", 11, MUTED, false),
            mapTitle = label("分区车位图", 17, INK, true);
    private final JLabel range = label("—", 12, MUTED, false), summary = label("—", 12, INK, true);
    private final FeedLine[] alerts = {new FeedLine(), new FeedLine()},
            movements = {new FeedLine(), new FeedLine(), new FeedLine()};
    private final FeedLine latestOccupancyWarning = new FeedLine();
    private final FeedLine latestAllocationPause = new FeedLine();
    private final JButton previous = button("上一页", false), next = button("下一页", false);
    private final JCheckBox active = new JCheckBox("仅活动车位");
    private final SlotMap map = new SlotMap();
    private final Deck deck;
    private OverviewData snapshot;
    private String selectedZone;
    private boolean changing, explicitZone, followZone;
    private List<Space> filtered = List.of();
    private int page;

    Overview(ParkingDesk desk, Runnable showSecurity) {
        super(new BorderLayout(0, 14));
        this.desk = desk;
        this.showSecurity = showSecurity;
        var zoneHalls = desk.zoneHalls;
        zones = List.copyOf(zoneHalls.keySet());
        airport = new AirportMap(desk.hallCodes, zoneHalls, this::openZone);
        laneMap = new ZoneLaneMap(this::openLane);
        scope.addItem(ALL);
        zoneHalls.forEach((zone, halls) -> {
            ZoneGuide guide = new ZoneGuide(zone, halls);
            guide.addActionListener(e -> selectZone(zone));
            guides.put(zone, guide);
            zoneRows.add(guide);
            scope.addItem(zone + " 区车位");
        });
        selectedZone = zones.isEmpty() ? null : zones.get(0);
        setOpaque(false);
        board = createBoard();
        deck = new Deck();
        add(deck, BorderLayout.NORTH);
        add(board, BorderLayout.CENTER);
        scope.setName("mix-scope");
        scope.setToolTipText("查看全场或所选分区的车位构成");
        scope.addActionListener(e -> {
            if (changing || snapshot == null)
                return;
            int index = scope.getSelectedIndex();
            followZone = index > 0;
            if (followZone)
                selectZone(zones.get(index - 1));
            else {
                showLevel(Level.AIRPORT);
                update(snapshot);
            }
        });
        blocks.addActionListener(e -> filterChanged());
        lanes.addActionListener(e -> filterChanged());
        kinds.addActionListener(e -> filterChanged());
        previous.addActionListener(e -> changePage(-1));
        next.addActionListener(e -> changePage(1));
        active.addActionListener(e -> {
            if (active.isSelected() && snapshot != null) {
                changing = true;
                blocks.setSelectedItem(ALL_BLOCKS);
                lanes.setSelectedItem(ALL_LANES);
                kinds.setSelectedIndex(0);
                changing = false;
                if (snapshot.spaces().stream().noneMatch(
                        s -> Objects.equals(s.zone(), selectedZone) && s.status() != Status.FREE))
                    snapshot.spaces().stream()
                            .filter(s -> s.status() != Status.FREE && guides.containsKey(s.zone()))
                            .findFirst().ifPresent(s -> {
                                selectedZone = s.zone();
                                explicitZone = true;
                            });
            }
            filterChanged();
        });
        active.setToolTipText("显示非空闲车位；当前区无活动时，定位到有活动的分区。");
    }

    private static JPanel section(LayoutManager layout) {
        JPanel panel = clear(layout);
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, LINE), BorderFactory.createEmptyBorder(8, 0, 0, 0)));
        return panel;
    }

    private static JPanel line(Component left, Component right) {
        JPanel row = clear(new BorderLayout(5, 0));
        row.add(left, BorderLayout.WEST);
        row.add(right, BorderLayout.EAST);
        return row;
    }

    private static JPanel stack(Component... items) {
        JPanel container = clear(null);
        container.setLayout(new BoxLayout(container, BoxLayout.Y_AXIS));
        for (Component item : items) {
            if (item instanceof JComponent c) {
                c.setAlignmentX(Component.LEFT_ALIGNMENT);
                Dimension d = c.getPreferredSize();
                c.setMaximumSize(new Dimension(Integer.MAX_VALUE, d.height));
            }
            container.add(item);
        }
        return container;
    }

    private static Component gap(int height) {
        return Box.createVerticalStrut(height);
    }

    private JPanel dispatch() {
        JPanel section = section(new BorderLayout());
        JPanel info = clear(new FlowLayout(FlowLayout.TRAILING, 3, 0));
        info.add(label("占用率", 11, MUTED, false));
        info.add(rate);
        JPanel header = clear(new BorderLayout(5, 0));
        header.add(scope, BorderLayout.CENTER);
        header.add(info, BorderLayout.EAST);
        JPanel thresholds = clear(new FlowLayout(FlowLayout.LEADING, 5, 0));
        thresholds.add(label("● 80% 关注", 11, new Color(0xffc166), false));
        thresholds.add(label("● 90% 高占用", 11, new Color(0xff9380), false));
        JPanel foot = line(
                line(label("实停车辆", 11, MUTED, false), parked), line(label("待停入", 11, MUTED, false), inbound));
        JPanel title = section(new BorderLayout());
        title.add(label("分区占用率", 15, INK, true));
        JPanel content = clear(new BorderLayout(0, 4));
        content.add(stack(header, gap(4), mix, gap(4), title, gap(3), thresholds), BorderLayout.NORTH);
        content.add(zoneRows, BorderLayout.CENTER);
        content.add(foot, BorderLayout.SOUTH);
        section.add(content, BorderLayout.NORTH);
        return section;
    }

    private JPanel airportPanel() {
        JPanel p = section(new BorderLayout(0, 8));
        JPanel header = clear(new BorderLayout(10, 0));
        viewTitle.setName("map-view-title");
        header.add(viewTitle, BorderLayout.WEST);
        gestureHint.setHorizontalAlignment(SwingConstants.RIGHT);
        gestureHint.setToolTipText(AIRPORT_HELP);
        header.add(gestureHint, BorderLayout.CENTER);
        resetView.setName("airport-reset");
        resetView.setToolTipText("恢复默认视角、位置和缩放");
        resetView.getAccessibleContext().setAccessibleName("复位机场地图视角");
        resetView.addActionListener(e -> airport.resetView());
        back.setName("map-back");
        back.addActionListener(e -> backToParent());
        back.setVisible(false);
        JPanel actions = clear(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        for (JButton b : List.of(resetView, back)) {
            b.setFont(BASE.deriveFont(12f));
            actions.add(b);
        }
        header.add(actions, BorderLayout.EAST);
        p.add(header, BorderLayout.NORTH);
        mapPages.add(airport, Level.AIRPORT.name());
        mapPages.add(laneMap, Level.ZONE.name());
        mapPages.add(detailHost, Level.LANE.name());
        p.add(mapPages, BorderLayout.CENTER);
        return p;
    }

    private JPanel incidentPanel() {
        JPanel p = section(new BorderLayout(0, 4));
        JButton more = button("查看告警 →", false);
        more.setName("open-security");
        more.setFont(BASE.deriveFont(12f));
        more.addActionListener(e -> showSecurity.run());
        JPanel action = clear(new FlowLayout(FlowLayout.LEADING, 0, 0));
        action.add(more);
        p.add(stack(line(label("安全告警", 16, INK, true), pending), gap(7), latestOccupancyWarning,
                latestAllocationPause, alerts[0], alerts[1], action),
                BorderLayout.NORTH);
        return p;
    }

    private JPanel trafficPanel() {
        JPanel p = section(new BorderLayout());
        p.add(stack(label("通行动态", 16, INK, true), gap(5), movements[0], movements[1], movements[2]),
                BorderLayout.NORTH);
        return p;
    }

    /**
     * Uses three columns in wide windows and moves security and traffic below in narrow windows, retaining the
     * controls and selection.
     */
    public class Deck extends JPanel {
        final JPanel left = dispatch(), center = airportPanel(), security = incidentPanel(),
                traffic = trafficPanel();

        Deck() {
            super(null);
            setOpaque(false);
            add(left);
            add(center);
            add(security);
            add(traffic);
        }

        private boolean wide() {
            return Overview.this.getWidth() >= 1000;
        }

        int mainHeight() {
            // Keep the airport model at its natural height. At zone level, give lanes the available space and scroll any overflow inside the map.
            int mapHeight = level == Level.AIRPORT ? airport.getPreferredSize().height + 48 : 368;
            if (level != Level.AIRPORT && Overview.this.getParent() instanceof JViewport viewport)
                mapHeight = Math.max(mapHeight, viewport.getExtentSize().height - secondaryHeight());
            return Math.max(330, Math.max(left.getPreferredSize().height, mapHeight));
        }

        private int secondaryHeight() {
            return wide() ? 0 : Math.max(security.getPreferredSize().height, traffic.getPreferredSize().height) + 13;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(1, mainHeight() + secondaryHeight());
        }

        @Override
        public void doLayout() {
            int w = getWidth(), gap = 14, h = mainHeight();
            int lw = wide() ? (int) ((w - gap * 2) * .22) : Math.min(264, Math.max(180, (int) ((w - gap) * .34)));
            int rw = wide() ? (int) ((w - gap * 2) * .22) : 0;
            left.setBounds(0, 0, lw, h);
            center.setBounds(lw + gap, 0, Math.max(1, w - lw - gap - (wide() ? rw + gap : 0)), h);
            if (wide()) {
                int x = w - rw, bh = security.getPreferredSize().height;
                security.setBounds(x, 0, rw, bh);
                traffic.setBounds(x, bh + 9, rw, Math.max(h - bh - 9, traffic.getPreferredSize().height));
            } else {
                int half = (w - gap) / 2, y = h + 13;
                security.setBounds(0, y, half, getHeight() - y);
                traffic.setBounds(half + gap, y, w - half - gap, getHeight() - y);
            }
        }
    }

    private JPanel createBoard() {
        JPanel board = section(new BorderLayout(0, 6));
        boardFilters.add(mapTitle);
        boardFilters.add(blocks);
        boardFilters.add(lanes);
        boardFilters.add(kinds);
        boardFilters.add(active);
        blocks.setName("block-filter");
        lanes.setName("lane-filter");
        kinds.setName("kind-filter");
        active.setName("active-spots");
        kinds.addItem("全部类型");
        blocks.addItem(ALL_BLOCKS);
        lanes.addItem(ALL_LANES);
        desk.spaces.stream().map(OverviewData::category).distinct().forEach(kinds::addItem);
        for (JComponent c : List.of(blocks, lanes, kinds, active))
            c.setFont(BASE.deriveFont(12f));
        active.setOpaque(false);
        active.setForeground(INK);
        board.add(line(boardFilters, summary), BorderLayout.NORTH);
        board.add(map, BorderLayout.CENTER);
        JPanel legend = clear(new FlowLayout(FlowLayout.LEADING, 10, 0));
        for (Status s : Status.values())
            legend.add(label("● " + s.label, 11, COLORS.get(s), false));
        JPanel paging = clear(new FlowLayout(FlowLayout.TRAILING, 3, 0));
        paging.add(previous);
        paging.add(next);
        board.add(stack(legend, gap(3), line(range, paging)), BorderLayout.SOUTH);
        return board;
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return new Dimension(880, 650);
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle r, int orient, int dir) {
        return 20;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle r, int orient, int dir) {
        return Math.max(20, r.height - 20);
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return false;
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(680, deck.getPreferredSize().height + (level == Level.AIRPORT ? boardHeight() + 14 : 0));
    }

    private int boardHeight() {
        return 108 + Math.max(1, (map.shown() + map.columns() - 1) / map.columns()) * 58;
    }

    /**
     * Switches map levels. The lane view reuses the space map, while the airport view retains its position and
     * orientation.
     *
     * @param nextLevel the map level to display
     */
    private void showLevel(Level nextLevel) {
        if (level == nextLevel) return;
        level = nextLevel;
        if (board.getParent() != null) board.getParent().remove(board);
        if (level == Level.AIRPORT) add(board, BorderLayout.CENTER);
        if (level == Level.LANE) detailHost.add(board, BorderLayout.CENTER);
        boardFilters.setVisible(level == Level.AIRPORT);
        gestureHint.setVisible(level != Level.LANE);
        gestureHint.setText(level == Level.ZONE ? "按前往车位的车辆数和耗时估算" : AIRPORT_HINT);
        gestureHint.setToolTipText(level == Level.ZONE
                ? "至少 2 辆正在前往且有车辆进场已满 5 分钟时标为可能拥堵。其余至少 3 辆前往时标为集中到达。单击通道查看车位。"
                : AIRPORT_HELP);
        resetView.setVisible(level == Level.AIRPORT);
        back.setVisible(level != Level.AIRPORT);
        ((CardLayout) mapPages.getLayout()).show(mapPages, level.name());
        revalidate();
        repaint();
    }

    private void openZone(String zone) {
        if (snapshot == null || !guides.containsKey(zone)) return;
        followZone = true;
        showLevel(Level.ZONE);
        selectZone(zone);
        back.requestFocusInWindow();
    }

    private void openLane(String lane) {
        if (snapshot == null || level != Level.ZONE) return;
        changing = true;
        active.setSelected(false);
        kinds.setSelectedIndex(0);
        lanes.setSelectedItem(lane);
        changing = false;
        showLevel(Level.LANE);
        filterChanged();
        map.requestFocusInWindow();
    }

    private void backToParent() {
        if (level == Level.LANE) {
            showLevel(Level.ZONE);
        } else {
            followZone = false;
            showLevel(Level.AIRPORT);
        }
        changing = true;
        lanes.setSelectedItem(ALL_LANES);
        changing = false;
        filterChanged();
        if (level == Level.AIRPORT && guides.containsKey(selectedZone))
            guides.get(selectedZone).requestFocusInWindow();
        else back.requestFocusInWindow();
    }

    private void selectZone(String zone) {
        if (snapshot == null || !guides.containsKey(zone))
            return;
        if (level == Level.LANE) showLevel(Level.ZONE);
        selectedZone = zone;
        explicitZone = true;
        changing = true;
        blocks.setSelectedItem(ALL_BLOCKS);
        lanes.setSelectedItem(ALL_LANES);
        changing = false;
        filterChanged();
    }

    private void filterChanged() {
        if (changing || snapshot == null)
            return;
        page = 0;
        map.focus = 0;
        update(snapshot);
    }

    private void changePage(int delta) {
        page += delta;
        map.focus = 0;
        drawPage();
    }

    private static void choices(JComboBox<String> box, List<String> names) {
        if (box.getItemCount() == names.size()) {
            boolean same = true;
            for (int i = 0; i < names.size(); i++)
                same &= names.get(i).equals(box.getItemAt(i));
            if (same)
                return;
        }
        String old = (String) box.getSelectedItem();
        box.setModel(new DefaultComboBoxModel<>(names.toArray(String[]::new)));
        if (names.contains(old))
            box.setSelectedItem(old);
    }

    public static class Load {
        private final long used;
        private final long free;
        private final long reserved;
        private final long disabled;

        private Load(long used, long free, long reserved, long disabled) {
            this.used = used;
            this.free = free;
            this.reserved = reserved;
            this.disabled = disabled;
        }

        static Load from(List<Space> list) {
            long used = 0, free = 0, reserved = 0, disabled = 0;
            for (Space s : list) {
                switch (s.status()) {
                    case FREE -> free++;
                    case RESERVED -> reserved++;
                    case DISABLED -> disabled++;
                    default -> used++;
                }
            }
            return new Load(used, free, reserved, disabled);
        }

        long capacity() {
            return used + free + reserved + disabled;
        }

        Double ratio() {
            return capacity() == 0 ? null : (double) used / capacity();
        }

        int attention() {
            if (capacity() == 0) return 0;
            if (ratio() >= .9) return 4;
            if (ratio() >= .8) return 3;
            if (free == 0) return 2;
            return used + reserved > 0 ? 1 : 0;
        }
    }

    void refresh() {
        update(OverviewData.read(desk));
    }

    void update(OverviewData data) {
        snapshot = data;
        changing = true;
        Map<String, List<Space>> groups = new LinkedHashMap<>();
        zones.forEach(zone -> groups.put(zone, new ArrayList<>()));
        for (Space s : data.spaces()) {
            List<Space> zoneSpaces = groups.get(s.zone());
            if (zoneSpaces != null) zoneSpaces.add(s);
        }
        Map<String, Load> loads = new LinkedHashMap<>();
        groups.forEach((z, list) -> loads.put(z, Load.from(list)));
        selectPriorityZone(loads);
        Load counts = followZone && selectedZone != null ? loads.get(selectedZone) : Load.from(data.spaces());
        scope.setSelectedItem(followZone ? selectedZone + " 区车位" : ALL);
        mix.update(counts.used, counts.free, counts.reserved, counts.disabled);
        Map<String, Double> mapRates = new HashMap<>();
        for (var zone : data.zoneOccupancy()) {
            mapRates.put(zone.zoneCode(), zone.occupancyPercent() / 100);
        }
        rate.setText(AirportMap.rate(followZone ? mapRates.get(selectedZone) : counts.ratio()));
        loads.forEach((z, c) -> {
            guides.get(z).update(c.used, c.capacity(), c.free, mapRates.get(z), z.equals(selectedZone));
        });
        if (level == Level.AIRPORT) airport.update(mapRates, selectedZone);
        List<Space> spaces = selectedZone == null ? List.of() : groups.getOrDefault(selectedZone, List.of());
        List<Space> scopeSpaces = followZone ? spaces : data.spaces();
        parked.setText(number(counts.used));
        inbound.setText(number(scopeSpaces.stream().filter(Space::inbound).count()));
        LinkedHashSet<String> blockOptions = new LinkedHashSet<>();
        blockOptions.add(ALL_BLOCKS);
        spaces.forEach(s -> blockOptions.add(desk.block(s.spot().id())));
        choices(blocks, List.copyOf(blockOptions));
        String selectedBlock = (String) blocks.getSelectedItem();
        List<Space> boardSpaces = level != Level.AIRPORT || ALL_BLOCKS.equals(selectedBlock)
                ? spaces : spaces.stream().filter(s -> desk.block(s.spot().id()).equals(selectedBlock)).toList();
        LinkedHashSet<String> laneOptions = new LinkedHashSet<>();
        laneOptions.add(ALL_LANES);
        boardSpaces.forEach(s -> laneOptions.add(s.lane()));
        choices(lanes, List.copyOf(laneOptions));
        changing = false;
        if (level == Level.LANE && ALL_LANES.equals(lanes.getSelectedItem())) showLevel(Level.ZONE);
        if (level == Level.ZONE)
            laneMap.update(selectedZone, LaneTraffic.summarize(spaces, data.at()));
        viewTitle.setText(switch (level) {
            case AIRPORT -> "机场布局示意";
            case ZONE -> selectedZone + " 区 · 通道地图";
            case LANE -> selectedZone + " 区 · " + lanes.getSelectedItem() + " 通道";
        });
        back.setText(level == Level.LANE ? "返回分区" : "返回机场");
        mapTitle.setText(selectedZone == null ? "分区车位图" : selectedZone + " 区车位图");
        if (level != Level.ZONE) updateSlots(boardSpaces);
        updateAlerts(data);
        updateTraffic(data);
    }

    /**
     * Refreshes the space board for the selected lane, category, and active-space filter. The airport and zone
     * occupancy figures retain their full scope.
     *
     * @param spaces the spaces in the selected zone
     */
    private void updateSlots(List<Space> spaces) {
        String category = kinds.getSelectedIndex() > 0 ? (String) kinds.getSelectedItem() : null;
        String lane = (String) lanes.getSelectedItem();
        List<Space> matches = spaces.stream()
                .filter(space -> ALL_LANES.equals(lane) || space.lane().equals(lane))
                .filter(space -> category == null || category.equals(OverviewData.category(space.spot()))).toList();
        Load visible = Load.from(matches);
        List<Space> sorted = new ArrayList<>();
        for (Space s : matches)
            if (s.status() != Status.FREE)
                sorted.add(s);
        if (!active.isSelected()) {
            for (Space s : matches)
                if (s.status() == Status.FREE)
                    sorted.add(s);
            if (!ALL_LANES.equals(lane)) sorted.sort(Comparator.comparingLong(s -> s.spot().id()));
        }
        filtered = sorted;
        summary.setText(level == Level.LANE
                ? "空位 " + number(visible.free) + "   已预留 " + number(visible.reserved)
                + "   已占 " + number(visible.used) + "   已停用 " + number(visible.disabled)
                : "已占 " + number(visible.used) + " / 总位 " + number(visible.capacity())
                + "   已停用 " + number(visible.disabled) + "   " + AirportMap.rate(visible.ratio()));
        drawPage();
    }

    /**
     * Selects a zone to inspect based on traffic and occupancy while preserving an operator's explicit
     * selection.
     *
     * @param loads the current load by zone
     */
    private void selectPriorityZone(Map<String, Load> loads) {
        if (!explicitZone && !loads.isEmpty()) {
            var priority = loads.entrySet()
                    .stream()
                    .max(Comparator.comparingInt(e -> e.getValue().attention()))
                    .orElseThrow();
            if (priority.getValue().attention() > 0) {
                selectedZone = priority.getKey();
                explicitZone = true;
            }
        }
    }

    private static String number(long n) {
        return String.format(Locale.ROOT, "%,d", n);
    }

    private void drawPage() {
        int size = map.pageSize(), last = Math.max(0, (filtered.size() - 1) / size);
        page = Math.max(0, Math.min(last, page));
        map.focus = Math.min(map.focus, Math.max(0, map.shown() - 1));
        range.setText(filtered.isEmpty()
                ? "0 个车位"
                : "共 " + number(filtered.size()) + " 位   ·   " + (page + 1) + " / " + (last + 1) + " 页");
        previous.setEnabled(page > 0);
        next.setEnabled(page < last);
        map.repaint();
        revalidate();
    }

    private void updateAlerts(OverviewData data) {
        showLatestThreshold(latestOccupancyWarning, data.zoneAlerts(), "80% 占用告警");
        showLatestThreshold(latestAllocationPause, data.allocationPauses(), "90% 分配限流");
        var incidents = data.incidents();
        long open = incidents.stream().filter(Overview::requiresAttention).count()
                + data.zoneAlerts().stream().filter(alert -> alert.active()).count()
                + data.deviceAlerts().stream().filter(alert -> alert.active()).count();
        pending.setText(open + " 条待处理");
        pending.setForeground(open > 0 ? CORAL : MUTED);
        List<AlertLine> recent = new ArrayList<>();
        incidents.stream().map(incident -> new AlertLine(requiresAttention(incident), incident.detectedAt(),
                        "错停 · " + UiText.incident(incident.status()),
                        "车位 " + desk.space(incident.lastWrongSpaceId()).code(),
                        requiresAttention(incident) ? CORAL : MUTED,
                        "错停 " + desk.space(incident.lastWrongSpaceId()).code() + "，分配车位 "
                                + desk.space(incident.assignedSpaceId()).code()))
                .forEach(recent::add);
        data.deviceAlerts().stream().map(alert -> new AlertLine(alert.active(), alert.detectedAt(),
                        deviceAlertTitle(alert), desk.space(alert.spaceId()).code(),
                        alert.active() ? CORAL : MUTED,
                        deviceAlertTitle(alert) + "，车位 " + desk.space(alert.spaceId()).code()
                                + (alert.resolvedAt() == null ? "" : "，已于 " + UiText.time(alert.resolvedAt()) + " 恢复")))
                .forEach(recent::add);
        recent.sort(Comparator.comparing(AlertLine::active).reversed()
                .thenComparing(AlertLine::at, Comparator.reverseOrder()));
        for (int i = 0; i < alerts.length; i++) {
            if (i >= recent.size()) {
                alerts[i].display(i == 0 ? "暂无告警" : "", "", "", MUTED, "");
                continue;
            }
            AlertLine alert = recent.get(i);
            alerts[i].display(alert.title(), shortTime(alert.at()), alert.info(), alert.color(), alert.detail());
        }
    }

    private static void showLatestThreshold(FeedLine line,
                                            List<tiei.ajp.project.model.ZoneOccupancyAlert> history, String title) {
        if (history.isEmpty()) {
            line.display("", "", "", MUTED, "");
            return;
        }
        var alert = history.getLast();
        String status = alert.active() ? "进行中" : "已解除";
        String detail = alert.occupiedSpaces() + "/" + alert.capacity() + " · " + status;
        line.display(title + " · " + alert.zoneCode() + " 区", shortTime(alert.detectedAt()),
                detail, AMBER, UiText.time(alert.detectedAt()) + " · " + detail);
    }

    private static String deviceAlertTitle(tiei.ajp.project.device.DeviceAlert alert) {
        return switch (alert.type()) {
            case DEVICE_FAULT -> "设备故障 · " + alert.component();
            case ENTRY_TRAVEL_TIMEOUT -> "车辆入场行驶超时";
            case EXIT_TRAVEL_TIMEOUT -> "车辆出场行驶超时";
        };
    }

    private static class AlertLine {
        private final boolean active;
        private final Instant at;
        private final String title;
        private final String info;
        private final Color color;
        private final String detail;

        private AlertLine(boolean active, Instant at, String title, String info, Color color, String detail) {
            this.active = active;
            this.at = at;
            this.title = title;
            this.info = info;
            this.color = color;
            this.detail = detail;
        }

        private boolean active() {
            return active;
        }

        private Instant at() {
            return at;
        }

        private String title() {
            return title;
        }

        private String info() {
            return info;
        }

        private Color color() {
            return color;
        }

        private String detail() {
            return detail;
        }
    }

    private static boolean requiresAttention(SecurityIncident incident) {
        return incident.isOpen() || incident.status() == SecurityIncident.Status.REVIEW_REQUIRED;
    }

    /**
     * Represents an entry, parking, departure, or exit event. The recent activity list uses the actual location
     * for wrong parking and moves.
     */
    public static class Movement {
        private final Instant at;
        private final String action;
        private final String plate;
        private final String location;

        private Movement(Instant at, String action, String plate, String location) {
            this.at = at;
            this.action = action;
            this.plate = plate;
            this.location = location;
        }

        Instant at() {
            return at;
        }

        String action() {
            return action;
        }

        String plate() {
            return plate;
        }

        String location() {
            return location;
        }
    }

    static List<Movement> recentMovements(ParkingDesk desk, List<ParkingSession> sessions) {
        List<Movement> recent = new ArrayList<>();
        for (ParkingSession session : sessions) {
            String plate = session.plate();
            if (session.enteredAt() != null)
                recent.add(new Movement(session.enteredAt(), "车辆进场", plate, desk.space(session.spaceId()).code()));
            for (SpaceOccupancy period : session.occupancies()) {
                String code = desk.space(period.spaceId()).code();
                recent.add(new Movement(period.parkedAt(), "车辆停入", plate, code));
                if (period.leftAt() != null) recent.add(new Movement(period.leftAt(), "车辆离位", plate, code));
            }
            if (session.exitedAt() != null) recent.add(new Movement(session.exitedAt(), "出口放行", plate, "出口"));
        }
        recent.sort(Comparator.comparing(Movement::at).reversed());
        return List.copyOf(recent.subList(0, Math.min(recent.size(), 3)));
    }

    private void updateTraffic(OverviewData data) {
        List<Movement> recent = data.movements();
        for (int i = 0; i < movements.length; i++) {
            if (i >= recent.size()) {
                movements[i].display(i == 0 ? "暂无通行记录" : "", "", "", MUTED, "");
                continue;
            }
            Movement event = recent.get(i);
            String info = event.plate() + " · " + event.location();
            movements[i].display(event.action(), shortTime(event.at()), info, INK, info);
        }
    }

    private static String shortTime(Instant at) {
        String full = UiText.time(at);
        return full.substring(full.lastIndexOf(' ') + 1);
    }

    public static class FeedLine extends JPanel {
        final JLabel title = label("—", 12, INK, true), time = mono("", 10, MUTED),
                info = label("—", 11, MUTED, false);

        FeedLine() {
            super(new BorderLayout(0, 2));
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(2, 0, 4, 0));
            JPanel header = clear(new BorderLayout(3, 0));
            header.add(title);
            header.add(time, BorderLayout.EAST);
            add(header, BorderLayout.NORTH);
            add(info, BorderLayout.CENTER);
        }

        void display(String heading, String at, String meta, Color color, String detail) {
            setVisible(!heading.isEmpty());
            title.setText(heading);
            time.setText(at);
            info.setText(meta);
            title.setForeground(color);
            setToolTipText(detail);
            title.setToolTipText(detail);
        }
    }

    private void open(Space space) {
        ParkingSpace spot = space.spot();
        StringBuilder detail = new StringBuilder()
                .append("位置　").append(space.zone()).append(" 区 · ").append(desk.block(spot.id()))
                .append(" 车位组 · ").append(space.lane()).append(" 通道\n")
                .append("状态　").append(space.status().label).append("\n")
                .append("类型　").append(OverviewData.category(spot))
                .append(spot.hasCharger() ? " · 充电" : "").append(spot.accessible() ? " · 无障碍" : "").append("\n")
                .append("服务大厅　").append(String.join("、", desk.zoneHalls.get(space.zone()))).append("\n");
        appendSession(detail, "预约车辆", space.assigned(), snapshot.at());
        appendSession(detail, "实停车辆", space.actual(), snapshot.at());
        JTextArea text = new JTextArea(detail.toString());
        text.setFont(BASE);
        text.setEditable(false);
        text.setOpaque(false);
        text.setBorder(BorderFactory.createEmptyBorder(12, 8, 12, 8));
        String action = space.disabled() ? "恢复车位" : "停用车位";
        boolean manual = !desk.isTrafficRunning() && desk.savedRun() == null;
        Object[] options = manual ? new Object[]{action, "关闭"} : new Object[]{"关闭"};
        int selected = JOptionPane.showOptionDialog(this, text, "车位详情 · " + spot.code(),
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (manual && !desk.isTrafficRunning() && desk.savedRun() == null && selected == 0) {
            try {
                desk.setSpaceEnabled(spot.id(), space.disabled());
                refresh();
            } catch (IllegalArgumentException | IllegalStateException error) {
                JOptionPane.showMessageDialog(this, error.getMessage(), "车位状态更新失败", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private static void appendSession(StringBuilder detail, String label, ParkingSession session, Instant at) {
        detail.append("\n").append(label).append("　");
        if (session == null) {
            detail.append("—");
            return;
        }
        detail.append(session.plate()).append(" · ").append(UiText.phase(session.status()));
        if (session.enteredAt() != null) detail.append("　进场 ").append(UiText.time(session.enteredAt()));
        detail.append("　用户 ").append(session.userType());
        if (session.request().destinationHallCode() != null)
            detail.append("　目的 Hall ").append(session.request().destinationHallCode());
        detail.append("　申报 ").append(session.request().intendedStay().toMinutes()).append(" 分钟");
        if (!session.occupancies().isEmpty()) {
            Instant through = session.exitedAt() == null ? at : session.exitedAt();
            detail.append("　实停 ").append(session.occupiedDurationThrough(through).toMinutes()).append(" 分钟");
        }
        if (session.settledCharge() != null) {
            var charge = session.settledCharge();
            detail.append("\n  基础停车费 ¥").append(charge.baseParkingFee().toPlainString())
                    .append("，优惠后 ¥").append(charge.parkingFee().toPlainString())
                    .append("，罚款 ¥").append(charge.penaltyTotal().toPlainString());
            charge.penalties().forEach(penalty -> detail.append("\n  ").append(penalty.type())
                    .append(" ¥").append(penalty.amount().toPlainString()));
            detail.append("\n  出口实付 ¥").append(charge.electronicPaymentAtExit().toPlainString())
                    .append("，自动扣款 ¥").append(charge.automaticDebitAtExit().toPlainString())
                    .append("，月结停车费 ¥").append(charge.monthlyParkingFee().toPlainString());
        }
    }

    /**
     * Draws the current page of spaces, lanes, and focus. Mouse and keyboard input open the selected parking
     * record.
     */
    public class SlotMap extends JPanel {
        private int focus, lastSize;

        SlotMap() {
            setName("spot-map");
            setFocusable(true);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText("选中车位查看详情。方向键切换，回车或空格打开。");
            getAccessibleContext().setAccessibleName("分区车位图");
            addComponentListener(new ComponentAdapter() {
                @Override
                public void componentResized(ComponentEvent e) {
                    int size = pageSize();
                    if (size != lastSize) {
                        if (lastSize > 0)
                            page = page * lastSize / size;
                        lastSize = size;
                        drawPage();
                    }
                }
            });
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    requestFocusInWindow();
                    for (int i = 0; i < shown(); i++)
                        if (cellBounds(i).contains(e.getPoint())) {
                            focus = i;
                            open(focused());
                            break;
                        }
                }
            });
            addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    if (shown() == 0)
                        return;
                    int delta = switch (e.getKeyCode()) {
                        case KeyEvent.VK_LEFT -> -1;
                        case KeyEvent.VK_RIGHT -> 1;
                        case KeyEvent.VK_UP -> -columns();
                        case KeyEvent.VK_DOWN -> columns();
                        default -> 0;
                    };
                    if (delta != 0) {
                        focus = Math.max(0, Math.min(shown() - 1, focus + delta));
                        e.consume();
                    }
                    Space target = focused();
                    getAccessibleContext().setAccessibleDescription(target.spot().code() + "，" + target.status().label);
                    if (e.getKeyCode() == KeyEvent.VK_ENTER || e.getKeyCode() == KeyEvent.VK_SPACE) {
                        e.consume();
                        // A modal dialog still allows refreshes. When it closes, the list may have changed or moved to another page.
                        open(target);
                        return;
                    }
                    repaint();
                }
            });
        }

        private Space focused() {
            return filtered.get(page * pageSize() + focus);
        }

        private int columns() {
            int w = getWidth() > 0 ? getWidth() : Overview.this.getWidth();
            return w >= 1150 ? 8 : w >= 930 ? 6 : w >= 630 ? 5 : 3;
        }

        private int pageSize() {
            int rows = level == Level.LANE && getHeight() > 0 ? Math.max(1, (getHeight() + 14) / 72) : 3;
            return columns() * rows;
        }

        private int shown() {
            return Math.max(0, Math.min(pageSize(), filtered.size() - page * pageSize()));
        }

        private Rectangle cellBounds(int index) {
            int cols = columns(), rows = Math.max(1, (shown() + cols - 1) / cols), row = index / cols,
                    col = index % cols;
            int h = Math.max(1, (getHeight() - 14 * (rows - 1)) / rows), l = col * getWidth() / cols;
            if (level == Level.LANE) h = Math.min(66, h);
            return new Rectangle(l, row * (h + 14), Math.max(1, (col + 1) * getWidth() / cols - l - 5), h);
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            for (int i = 0; i < shown(); i++)
                if (cellBounds(i).contains(e.getPoint())) {
                    Space s = filtered.get(page * pageSize() + i);
                    return s.spot().code() + " · " + s.status().label + " · 查看详情";
                }
            return null;
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (shown() == 0) {
                g.setColor(MUTED);
                g.setFont(BASE.deriveFont(13f));
                String empty = active.isSelected() ? "当前筛选没有活动车位" : "该分区或筛选下暂无车位";
                g.drawString(empty, Math.max(3, (getWidth() - g.getFontMetrics().stringWidth(empty)) / 2),
                        Math.max(18, getHeight() / 2));
            }
            for (int i = 0; i < shown(); i++) {
                Space s = filtered.get(page * pageSize() + i);
                Status status = s.status();
                Color accent = COLORS.get(status);
                Rectangle r = cellBounds(i);
                if (i > 0 && i % columns() == 0) {
                    int y = r.y - 7;
                    g.setColor(LINE);
                    int middle = getWidth() / 2;
                    g.drawLine(3, y, middle - 40, y);
                    g.drawLine(middle + 40, y, getWidth() - 6, y);
                    g.setFont(BASE.deriveFont(10f));
                    g.setColor(MUTED);
                    String road = i / columns() % 2 == 1 ? "→ 行车通道 →" : "← 行车通道 ←";
                    g.drawString(road, middle - g.getFontMetrics().stringWidth(road) / 2, y + 4);
                }
                g.setColor(SURFACES.get(status));
                g.fillRoundRect(r.x, r.y, r.width - 1, r.height - 1, 4, 4);
                g.setColor(isFocusOwner() && focus == i ? TEAL : accent.darker().darker());
                g.drawRoundRect(r.x, r.y, r.width - 1, r.height - 1, 4, 4);
                int x = r.x + 8, y = r.y + r.height / 2 - 3;
                g.setColor(accent);
                int iconY = y - 9;
                g.drawRoundRect(x, iconY, 11, 19, 3, 3);
                if (s.actual() != null) {
                    g.fillRoundRect(x + 2, iconY + 4, 8, 11, 2, 2);
                    g.setColor(SURFACES.get(status));
                    g.drawLine(x + 3, iconY + 7, x + 8, iconY + 7);
                }
                g.setColor(INK);
                g.setFont(MONO.deriveFont(Font.BOLD, r.width >= 130 ? 14f : 12f));
                g.drawString(s.spot().code(), x + 17, y + 1);
                g.setFont(BASE.deriveFont(11f));
                g.setColor(accent);
                String desc = status.label + (s.spot().hasCharger() ? " · 充电" : "")
                        + (s.spot().accessible() ? " · 无障碍" : "");
                g.drawString(desc, x + 17, y + 17);
                if (status == Status.RESERVED) {
                    g.setColor(System.currentTimeMillis() / 1100 % 2 == 0 ? accent : accent.darker());
                    g.fillOval(r.x + r.width - 8, r.y + 4, 4, 4);
                }
            }
            g.dispose();
        }
    }
}
