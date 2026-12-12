/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import static tiei.ajp.project.ui.UiText.t;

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
    private final String ALL = t("overview.allSpaces"), ALL_BLOCKS = t("overview.allBlocks"), ALL_LANES = t("overview.allAisles");
    private final String AIRPORT_HINT = t("overview.selectAZoneDragToRotateScroll");
    private final String AIRPORT_HELP = t("overview.selectAZoneToViewAislesDrag");

    private enum Level {AIRPORT, ZONE, LANE}

    private final Map<Status, Color> COLORS = Map.of(Status.FREE, color("space.free"),
            Status.RESERVED, color("space.reserved"), Status.OCCUPIED, color("space.occupied"),
            Status.WRONG, color("space.wrong"), Status.OVERSTAY, color("space.overstay"),
            Status.DISABLED, color("space.disabled"));
    private final Map<Status, Color> SURFACES = Map.of(Status.FREE, color("space.freeSurface"), Status.RESERVED,
            color("space.reservedSurface"), Status.OCCUPIED, color("space.occupiedSurface"), Status.WRONG, color("space.wrongSurface"),
            Status.OVERSTAY, color("space.overstaySurface"), Status.DISABLED, color("space.disabledSurface"));
    private final ParkingDesk desk;
    private final Runnable showSecurity;
    private final SpaceMixChart mix = new SpaceMixChart();
    private final AirportMap airport;
    private final ZoneLaneMap laneMap;
    private final JPanel mapPages = clear(new CardLayout()), detailHost = clear(new BorderLayout());
    private final JPanel board, boardFilters;
    private final JLabel viewTitle = label(t("airportMap.airportLayout"), 16, INK, true),
            gestureHint = label(AIRPORT_HINT, 11, MUTED, false);
    private final JButton resetView = button(t("overview.reset"), false), back = button(t("overview.backToAirport"), false);
    private final JButton openBlockView = button(t("overview.openBlockLayout"), true);
    private final JButton closeBlockView = button(t("overview.backToAirport"), false);
    private Level level = Level.AIRPORT;
    private final JComboBox<String> scope = new JComboBox<>(), blocks = new JComboBox<>(), lanes = new JComboBox<>(),
            kinds = new JComboBox<>();
    private final JComboBox<String> blockZone;
    private final JLabel rate = mono("—", 14, INK), parked = mono("—", 13, INK), inbound = mono("—", 13, INK);
    private final JPanel zoneRows = clear(new GridLayout(0, 1, 0, 2));
    private final List<String> zones;
    private final Map<String, ZoneGuide> guides = new HashMap<>();
    private final JLabel pending = label(t("overview.0Pending"), 11, MUTED, false),
            mapTitle = label(t("overview.zoneParkingMap"), 17, INK, true);
    private final JLabel range = label("—", 12, MUTED, false), summary = label("—", 12, INK, true);
    private final FeedLine[] alerts = {new FeedLine(), new FeedLine()},
            movements = {new FeedLine(), new FeedLine(), new FeedLine()};
    private final FeedLine latestOccupancyWarning = new FeedLine();
    private final FeedLine latestAllocationPause = new FeedLine();
    private final JButton previous = button(t("overview.previous"), false), next = button(t("overview.next"), false);
    private final JCheckBox active = new JCheckBox(t("overview.activeSpacesOnly"));
    private final SlotMap map = new SlotMap();
    private final JScrollPane slotScroll = scroll(map);
    private final Deck deck;
    private OverviewData snapshot;
    private String selectedZone;
    private boolean changing, explicitZone, followZone;
    private List<Space> filtered = List.of();
    private int spacesPerRow;
    private int physicalRows;
    private int firstPosition;
    private List<String> physicalAisles = List.of();
    private boolean blockFocus;
    private int page;

    Overview(ParkingDesk desk, Runnable showSecurity) {
        super(new BorderLayout(0, 14));
        this.desk = desk;
        this.showSecurity = showSecurity;
        var zoneHalls = desk.zoneHalls;
        zones = List.copyOf(zoneHalls.keySet());
        blockZone = new JComboBox<>(zones.toArray(String[]::new));
        blockZone.setName("block-zone-filter");
        blockZone.setToolTipText(t("statisticsPanel.parkingZone"));
        blockZone.getAccessibleContext().setAccessibleName(t("statisticsPanel.parkingZone"));
        blockZone.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean focused) {
                return super.getListCellRendererComponent(list, value == null ? "" : value + t("airportMap.zone"),
                        index, selected, focused);
            }
        });
        blockZone.setVisible(false);
        blockZone.addActionListener(event -> {
            if (!changing && blockZone.getSelectedItem() instanceof String zone && !zone.equals(selectedZone)) {
                selectZone(zone);
            }
        });
        airport = new AirportMap(desk.hallCodes, zoneHalls, this::openZone);
        laneMap = new ZoneLaneMap(this::openLane);
        scope.addItem(ALL);
        zoneHalls.forEach((zone, halls) -> {
            ZoneGuide guide = new ZoneGuide(zone, halls);
            guide.addActionListener(e -> selectZone(zone));
            guides.put(zone, guide);
            zoneRows.add(guide);
            scope.addItem(zone + t("overview.zoneSpaces"));
        });
        selectedZone = zones.isEmpty() ? null : zones.get(0);
        setOpaque(false);
        openBlockView.setName("open-block-layout");
        openBlockView.setEnabled(false);
        openBlockView.addActionListener(event -> {
            if (blocks.getItemCount() > 1) blocks.setSelectedIndex(1);
        });
        closeBlockView.setName("block-view-back");
        closeBlockView.addActionListener(event -> blocks.setSelectedItem(ALL_BLOCKS));
        closeBlockView.setVisible(false);
        boardFilters = wrappingRow(mapTitle, blockZone, blocks, lanes, kinds, active, closeBlockView);
        board = createBoard();
        deck = new Deck();
        add(deck, BorderLayout.NORTH);
        add(board, BorderLayout.CENTER);
        scope.setName("mix-scope");
        scope.setToolTipText(t("overview.viewTheSpaceMixForTheAirport"));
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
        active.setToolTipText(t("overview.showSpacesInUseIfThisZone"));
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
                if (!(c instanceof FeedLine)) c.setMaximumSize(new Dimension(Integer.MAX_VALUE, d.height));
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
        info.add(label(t("overview.occupancy"), 11, MUTED, false));
        info.add(rate);
        JPanel header = clear(new BorderLayout(5, 0));
        header.add(scope, BorderLayout.CENTER);
        header.add(info, BorderLayout.EAST);
        JPanel thresholds = wrappingRow(label(t("overview.80Warning"), 11, color("warning"), false),
                label(t("overview.90HighOccupancy"), 11, color("danger"), false));
        JPanel foot = line(
                line(label(t("overview.parkedVehicles"), 11, MUTED, false), parked), line(label(t("overview.headingToSpaces"), 11, MUTED, false), inbound));
        JPanel title = section(new BorderLayout());
        title.add(label(t("overview.occupancyByZone"), 15, INK, true));
        JPanel content = clear(new BorderLayout(0, 4));
        content.add(stack(header, gap(4), mix, gap(4), title, gap(3), thresholds), BorderLayout.NORTH);
        content.add(zoneRows, BorderLayout.CENTER);
        content.add(foot, BorderLayout.SOUTH);
        section.add(content, BorderLayout.NORTH);
        return section;
    }

    private JPanel airportPanel() {
        JPanel p = section(new BorderLayout(0, 8));
        viewTitle.setName("map-view-title");
        gestureHint.setHorizontalAlignment(SwingConstants.RIGHT);
        gestureHint.setToolTipText(AIRPORT_HELP);
        resetView.setName("airport-reset");
        resetView.setToolTipText(t("overview.resetTheCameraPositionAndZoom"));
        resetView.getAccessibleContext().setAccessibleName(t("overview.resetAirportMapView"));
        resetView.addActionListener(e -> airport.resetView());
        back.setName("map-back");
        back.addActionListener(e -> backToParent());
        back.setVisible(false);
        JPanel actions = clear(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        for (JButton b : List.of(resetView, back)) {
            b.setFont(BASE.deriveFont(12f));
            actions.add(b);
        }
        JPanel header = wrappingRow(viewTitle, openBlockView, actions, gestureHint);
        p.add(header, BorderLayout.NORTH);
        mapPages.add(airport, Level.AIRPORT.name());
        mapPages.add(laneMap, Level.ZONE.name());
        mapPages.add(detailHost, Level.LANE.name());
        p.add(mapPages, BorderLayout.CENTER);
        return p;
    }

    private JPanel incidentPanel() {
        JPanel p = section(new BorderLayout(0, 4));
        JButton more = button(t("overview.viewAlerts"), false);
        more.setName("open-security");
        more.setFont(BASE.deriveFont(12f));
        more.addActionListener(e -> showSecurity.run());
        JPanel action = clear(new FlowLayout(FlowLayout.LEADING, 0, 0));
        action.add(more);
        p.add(stack(line(label(t("overview.securityAlerts"), 16, INK, true), pending), gap(7), latestOccupancyWarning,
                latestAllocationPause, alerts[0], alerts[1], action),
                BorderLayout.NORTH);
        return p;
    }

    private JPanel trafficPanel() {
        JPanel p = section(new BorderLayout());
        p.add(stack(label(t("overview.recentMovements"), 16, INK, true), gap(5), movements[0], movements[1], movements[2]),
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
        blocks.setName("block-filter");
        lanes.setName("lane-filter");
        kinds.setName("kind-filter");
        active.setName("active-spots");
        kinds.addItem(t("overview.allTypes"));
        blocks.addItem(ALL_BLOCKS);
        lanes.addItem(ALL_LANES);
        desk.spaces.stream().map(OverviewData::category).distinct().forEach(kinds::addItem);
        for (JComponent c : List.of(blocks, lanes, kinds, active))
            c.setFont(BASE.deriveFont(12f));
        active.setOpaque(false);
        active.setForeground(INK);
        board.add(wrappingRow(boardFilters, summary), BorderLayout.NORTH);
        slotScroll.setName("slot-scroll");
        board.add(slotScroll, BorderLayout.CENTER);
        JPanel legend = wrappingRow(java.util.Arrays.stream(Status.values())
                .map(s -> label("● " + s.label(), 11, COLORS.get(s), false)).toArray(JComponent[]::new));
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
        return blockFocus;
    }

    @Override
    public Dimension getPreferredSize() {
        return blockFocus ? new Dimension(680, board.getPreferredSize().height)
                : new Dimension(680, deck.getPreferredSize().height + (level == Level.AIRPORT ? boardHeight() + 14 : 0));
    }

    private int boardHeight() {
        return 108 + (spacesPerRow > 0 ? Math.min(730, map.getPreferredSize().height)
                : Math.max(1, (map.shown() + map.columns() - 1) / map.columns()) * 58);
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
        openBlockView.setVisible(level == Level.AIRPORT);
        gestureHint.setVisible(level != Level.LANE);
        gestureHint.setText(level == Level.ZONE ? t("overview.estimatedFromTheNumberOfInboundVehicles") : AIRPORT_HINT);
        gestureHint.setToolTipText(level == Level.ZONE
                ? t("overview.showsPossibleCongestionForTwoOrMore")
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
        if (!blockFocus) blocks.setSelectedItem(ALL_BLOCKS);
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
        scope.setSelectedItem(followZone ? selectedZone + t("overview.zoneSpaces") : ALL);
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
        boolean selectFirstBlock = blockFocus && !blockOptions.contains(blocks.getSelectedItem());
        blockZone.setSelectedItem(selectedZone);
        choices(blocks, List.copyOf(blockOptions));
        if (selectFirstBlock && blocks.getItemCount() > 1) blocks.setSelectedIndex(1);
        openBlockView.setEnabled(blocks.getItemCount() > 1);
        String selectedBlock = (String) blocks.getSelectedItem();
        List<Space> boardSpaces = level != Level.AIRPORT || ALL_BLOCKS.equals(selectedBlock)
                ? spaces : spaces.stream().filter(s -> desk.block(s.spot().id()).equals(selectedBlock)).toList();
        LinkedHashSet<String> laneOptions = new LinkedHashSet<>();
        laneOptions.add(ALL_LANES);
        boardSpaces.forEach(s -> laneOptions.add(s.lane()));
        choices(lanes, List.copyOf(laneOptions));
        changing = false;
        boolean nextBlockFocus = level == Level.AIRPORT && !ALL_BLOCKS.equals(blocks.getSelectedItem());
        if (blockFocus != nextBlockFocus) {
            blockFocus = nextBlockFocus;
            deck.setVisible(!blockFocus);
            if (blockFocus) {
                if (getParent() instanceof JViewport viewport) viewport.setViewPosition(new Point());
                slotScroll.getViewport().setViewPosition(new Point());
            }
            closeBlockView.setVisible(blockFocus);
            blockZone.setVisible(blockFocus);
            active.setVisible(!blockFocus);
            slotScroll.setHorizontalScrollBarPolicy(blockFocus ? ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
                    : ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
            slotScroll.setVerticalScrollBarPolicy(blockFocus ? ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER
                    : ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        }
        if (level == Level.LANE && ALL_LANES.equals(lanes.getSelectedItem())) showLevel(Level.ZONE);
        if (level == Level.ZONE)
            laneMap.update(selectedZone, LaneTraffic.summarize(spaces, data.at()));
        viewTitle.setText(switch (level) {
            case AIRPORT -> t("airportMap.airportLayout");
            case ZONE -> selectedZone + t("overview.zoneAisleMap");
            case LANE -> selectedZone + t("overview.zone") + lanes.getSelectedItem() + t("overview.aisle");
        });
        back.setText(level == Level.LANE ? t("overview.backToZone") : t("overview.backToAirport"));
        if (level != Level.ZONE) updateSlots(boardSpaces);
        mapTitle.setText(blockFocus && spacesPerRow > 0
                ? t("overview.blockLayoutTitle", selectedBlock, physicalRows, spacesPerRow)
                : selectedZone == null ? t("overview.spaceList") : t("overview.zoneSpaceList", selectedZone));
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
        List<Space> physical = spaces.stream()
                .filter(space -> ALL_LANES.equals(lane) || space.lane().equals(lane)).toList();
        boolean physicalView = !ALL_LANES.equals(lane) || !ALL_BLOCKS.equals(blocks.getSelectedItem());
        spacesPerRow = 0;
        if (physicalView && !physical.isEmpty()) {
            var firstLane = physical.getFirst().lane();
            spacesPerRow = Math.max(1, (int) physical.stream().filter(s -> s.lane().equals(firstLane)).count() / 2);
            firstPosition = physical.stream().mapToInt(this::blockPosition).min().orElse(1);
            int last = physical.stream().mapToInt(this::blockPosition).max().orElse(firstPosition);
            physicalRows = (last - firstPosition) / spacesPerRow + 1;
            physicalAisles = physical.stream().sorted(Comparator.comparingInt(this::blockPosition))
                    .map(Space::lane).distinct().toList();
            page = 0;
        }
        List<Space> matches = physical.stream()
                .filter(space -> category == null || category.equals(OverviewData.category(space.spot()))).toList();
        Load visible = Load.from(matches);
        Comparator<Space> order = spacesPerRow > 0 ? Comparator.comparingInt(this::blockPosition)
                : Comparator.comparing(s -> s.status() == Status.FREE);
        filtered = matches.stream().filter(space -> !active.isSelected() || space.status() != Status.FREE)
                .sorted(order).toList();
        map.revalidate();
        summary.setText(level == Level.LANE
                ? t("overview.free") + number(visible.free) + t("overview.reserved") + number(visible.reserved)
                + t("overview.occupied") + number(visible.used) + t("overview.disabled") + number(visible.disabled)
                : t("overview.occupied2") + number(visible.used) + t("overview.total") + number(visible.capacity())
                + t("overview.disabled") + number(visible.disabled) + "   " + AirportMap.rate(visible.ratio()));
        drawPage();
    }

    private int blockPosition(Space space) {
        return desk.service.parkingLayout().positionOf(space.spot().id()).blockPosition();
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
                ? t("overview.0Spaces")
                : t("overview.total2") + number(filtered.size()) + t("overview.spaces") + (page + 1) + " / " + (last + 1) + t("overview.pages"));
        previous.setEnabled(page > 0);
        next.setEnabled(page < last);
        map.repaint();
        revalidate();
    }

    private void updateAlerts(OverviewData data) {
        showLatestThreshold(latestOccupancyWarning, data.zoneAlerts(), t("overview.80OccupancyWarning"));
        showLatestThreshold(latestAllocationPause, data.allocationPauses(), t("overview.90AllocationPause"));
        var incidents = data.incidents();
        long open = incidents.stream().filter(Overview::requiresAttention).count()
                + data.zoneAlerts().stream().filter(alert -> alert.active()).count()
                + data.deviceAlerts().stream().filter(alert -> alert.active()).count();
        pending.setText(open + t("dashboard.pending"));
        pending.setForeground(open > 0 ? CORAL : MUTED);
        List<AlertLine> recent = new ArrayList<>();
        incidents.stream().map(incident -> new AlertLine(requiresAttention(incident), incident.detectedAt(),
                        t("overview.wrongSpace") + UiText.incident(incident.status()),
                        t("overview.space") + desk.space(incident.lastWrongSpaceId()).code(),
                        requiresAttention(incident) ? CORAL : MUTED,
                        t("overview.wrongSpace2") + desk.space(incident.lastWrongSpaceId()).code() + t("overview.assignedSpace")
                                + desk.space(incident.assignedSpaceId()).code()))
                .forEach(recent::add);
        data.deviceAlerts().stream().map(alert -> new AlertLine(alert.active(), alert.detectedAt(),
                        deviceAlertTitle(alert), desk.space(alert.spaceId()).code(),
                        alert.active() ? CORAL : MUTED,
                        t("overview.deviceAlertDetail", deviceAlertTitle(alert), desk.space(alert.spaceId()).code())
                                + (alert.resolvedAt() == null ? "" : t("overview.deviceAlertCleared", UiText.time(alert.resolvedAt())))))
                .forEach(recent::add);
        recent.sort(Comparator.comparing(AlertLine::active).reversed()
                .thenComparing(AlertLine::at, Comparator.reverseOrder()));
        for (int i = 0; i < alerts.length; i++) {
            if (i >= recent.size()) {
                alerts[i].display(i == 0 ? t("overview.noAlerts") : "", "", "", MUTED, "");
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
        String status = alert.active() ? t("overview.active") : t("overview.cleared");
        String detail = alert.occupiedSpaces() + "/" + alert.capacity() + " · " + status;
        line.display(title + " · " + alert.zoneCode() + t("airportMap.zone"), shortTime(alert.detectedAt()),
                detail, AMBER, UiText.time(alert.detectedAt()) + " · " + detail);
    }

    private static String deviceAlertTitle(tiei.ajp.project.device.DeviceAlert alert) {
        return switch (alert.type()) {
            case DEVICE_FAULT -> t("overview.deviceFault") + UiText.value("device", alert.component());
            case ENTRY_TRAVEL_TIMEOUT -> t("overview.entryTravelTimeout");
            case EXIT_TRAVEL_TIMEOUT -> t("overview.exitTravelTimeout");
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
                recent.add(new Movement(session.enteredAt(), t("overview.vehicleEntered"), plate, desk.space(session.spaceId()).code()));
            for (SpaceOccupancy period : session.occupancies()) {
                String code = desk.space(period.spaceId()).code();
                recent.add(new Movement(period.parkedAt(), t("overview.vehicleParked"), plate, code));
                if (period.leftAt() != null) recent.add(new Movement(period.leftAt(), t("overview.vehicleLeftSpace"), plate, code));
            }
            if (session.exitedAt() != null) recent.add(new Movement(session.exitedAt(), t("overview.vehicleExited"), plate, t("overview.exit")));
        }
        recent.sort(Comparator.comparing(Movement::at).reversed());
        return List.copyOf(recent.subList(0, Math.min(recent.size(), 3)));
    }

    private void updateTraffic(OverviewData data) {
        List<Movement> recent = data.movements();
        for (int i = 0; i < movements.length; i++) {
            if (i >= recent.size()) {
                movements[i].display(i == 0 ? t("overview.noMovementsYet") : "", "", "", MUTED, "");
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
            wrapText(title, heading);
            time.setText(at);
            wrapText(info, meta);
            title.setForeground(color);
            setToolTipText(detail);
            title.setToolTipText(detail);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }
    }

    private void open(Space space) {
        ParkingSpace spot = space.spot();
        StringBuilder detail = new StringBuilder()
                .append(t("overview.location")).append(space.zone()).append(t("overview.zone")).append(desk.block(spot.id()))
                .append(t("overview.block")).append(space.lane()).append(t("overview.aisle2"))
                .append(t("overview.status")).append(space.status().label()).append("\n")
                .append(t("overview.type")).append(OverviewData.category(spot))
                .append(spot.hasCharger() ? t("overview.charging") : "").append(spot.accessible() ? t("overview.accessible") : "").append("\n")
                .append(t("overview.servedHalls")).append(String.join(t("format.listSeparator"), desk.zoneHalls.get(space.zone()))).append("\n");
        appendSession(detail, t("overview.reservedVehicle"), space.assigned(), snapshot.at());
        appendSession(detail, t("overview.parkedVehicles"), space.actual(), snapshot.at());
        JTextArea text = new JTextArea(detail.toString(), 10, 45);
        text.setFont(BASE);
        text.setEditable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setCaretPosition(0);
        text.setOpaque(false);
        text.setBorder(BorderFactory.createEmptyBorder(12, 8, 12, 8));
        String action = space.disabled() ? t("overview.enableSpace") : t("overview.disableSpace");
        boolean manual = desk.allowsManualActions();
        Object[] options = manual ? new Object[]{action, t("overview.close")} : new Object[]{t("overview.close")};
        int selected = JOptionPane.showOptionDialog(this, scroll(text), t("overview.spaceDetails") + spot.code(),
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (manual && desk.allowsManualActions() && selected == 0) {
            try {
                desk.setSpaceEnabled(spot.id(), space.disabled());
                refresh();
            } catch (IllegalArgumentException | IllegalStateException error) {
                JOptionPane.showMessageDialog(this, UiText.error(error), t("overview.couldNotUpdateTheSpace"), JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private static void appendSession(StringBuilder detail, String label, ParkingSession session, Instant at) {
        detail.append("\n").append(label).append(t("format.detailSeparator"));
        if (session == null) {
            detail.append("—");
            return;
        }
        detail.append(session.plate()).append(" · ").append(UiText.phase(session.status()));
        if (session.enteredAt() != null) detail.append(t("overview.entered")).append(UiText.time(session.enteredAt()));
        detail.append(t("overview.user")).append(UiText.value("user", session.userType()));
        if (session.request().destinationHallCode() != null)
            detail.append(t("overview.destinationHall")).append(session.request().destinationHallCode());
        if (session.request().departingFlightNumber() != null)
            detail.append("\n").append(t("overview.departingFlight", session.request().departingFlightNumber()));
        if (session.request().arrivingFlightNumber() != null)
            detail.append("\n").append(t("overview.arrivingFlight", session.request().arrivingFlightNumber()));
        if (session.credential() != null)
            detail.append("\n").append(t("overview.credential", session.credential()));
        detail.append(t("overview.declaredStay")).append(session.request().intendedStay().toMinutes()).append(t("overview.min"));
        if (!session.occupancies().isEmpty()) {
            Instant through = session.exitedAt() == null ? at : session.exitedAt();
            detail.append(t("overview.parkedFor")).append(session.occupiedDurationThrough(through).toMinutes()).append(t("overview.min"));
        }
        if (session.settledCharge() != null) {
            var charge = session.settledCharge();
            detail.append(t("overview.baseFee")).append(charge.baseParkingFee().toPlainString())
                    .append(t("overview.discounted")).append(charge.parkingFee().toPlainString())
                    .append(t("overview.fines")).append(charge.penaltyTotal().toPlainString());
            charge.penalties().forEach(penalty -> detail.append("\n  ").append(UiText.value("penalty", penalty.type()))
                    .append(" ¥").append(penalty.amount().toPlainString()));
            detail.append(t("overview.paidAtExit")).append(charge.electronicPaymentAtExit().toPlainString())
                    .append(t("overview.debitedAutomatically")).append(charge.automaticDebitAtExit().toPlainString())
                    .append(t("overview.monthlyCharge")).append(charge.monthlyParkingFee().toPlainString());
        }
    }

    /**
     * Draws the current page of spaces, lanes, and focus. Mouse and keyboard input open the selected parking
     * record.
     */
    public class SlotMap extends JPanel implements Scrollable {
        private static final int ROW_HEIGHT = 54, AISLE_HEIGHT = 20;
        private int focus, lastSize;

        SlotMap() {
            setName("spot-map");
            setFocusable(true);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(t("overview.selectASpaceForDetailsUseArrow"));
            getAccessibleContext().setAccessibleName(t("overview.zoneParkingMap"));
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
                        focus = spacesPerRow == 0 ? Math.max(0, Math.min(shown() - 1, focus + delta))
                                : nextPhysicalIndex(delta);
                        scrollRectToVisible(cellBounds(focus));
                        e.consume();
                    }
                    Space target = focused();
                    getAccessibleContext().setAccessibleDescription(target.spot().code() + t("format.separator") + target.status().label());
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

        private int nextPhysicalIndex(int delta) {
            int position = blockPosition(focused()) - firstPosition;
            int column = position % spacesPerRow;
            if ((delta == -1 && column == 0) || (delta == 1 && column == spacesPerRow - 1)) return focus;
            int target = firstPosition + position + delta;
            for (int i = 0; i < shown(); i++) {
                if (blockPosition(filtered.get(i)) == target) return i;
            }
            return focus;
        }

        @Override
        public Dimension getPreferredSize() {
            if (spacesPerRow == 0) return new Dimension(0, Math.max(58, (shown() + columns() - 1) / columns() * 58));
            int availableWidth = slotScroll.getViewport().getWidth();
            return new Dimension(blockFocus && availableWidth > 0 ? availableWidth : spacesPerRow * ROW_HEIGHT * 2,
                    rowTop(physicalRows));
        }

        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle bounds, int axis, int direction) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle bounds, int axis, int direction) {
            return Math.max(24, (axis == SwingConstants.HORIZONTAL ? bounds.width : bounds.height) - 24);
        }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return blockFocus || spacesPerRow == 0; }

        private int rowTop(int row) {
            return row * cellHeight() + ((row + 1) / 2) * aisleHeight();
        }

        private int cellHeight() {
            int available = slotScroll.getViewport().getHeight();
            if (!blockFocus || available <= 0) return ROW_HEIGHT;
            return Math.min(ROW_HEIGHT, Math.max(1,
                    (available - aisleHeight() * (physicalRows / 2)) / physicalRows));
        }

        private int aisleHeight() {
            return blockFocus ? 12 : AISLE_HEIGHT;
        }

        private int columns() {
            if (spacesPerRow > 0) return spacesPerRow;
            int w = getWidth() > 0 ? getWidth() : Overview.this.getWidth();
            return w >= 1150 ? 8 : w >= 930 ? 6 : w >= 630 ? 5 : 3;
        }

        private int pageSize() {
            if (spacesPerRow > 0) return Math.max(1, spacesPerRow * physicalRows);
            int rows = level == Level.LANE && getHeight() > 0 ? Math.max(1, (getHeight() + 14) / 72) : 3;
            return columns() * rows;
        }

        private int shown() {
            return Math.max(0, Math.min(pageSize(), filtered.size() - page * pageSize()));
        }

        private Rectangle cellBounds(int index) {
            if (spacesPerRow > 0) {
                int position = blockPosition(filtered.get(index)) - firstPosition;
                int width = getWidth() / spacesPerRow;
                int row = position / spacesPerRow;
                return new Rectangle(position % spacesPerRow * width, rowTop(row),
                        width - 4, cellHeight() - 3);
            }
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
                    return s.spot().code() + " · " + s.status().label() + t("overview.viewDetails");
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
                String empty = active.isSelected() ? t("overview.noActiveSpacesMatchTheseFilters") : t("overview.noSpacesInThisZoneOrMatching");
                fitFont(g, BASE.deriveFont(13f), empty, getWidth() - 6);
                g.drawString(empty, Math.max(3, (getWidth() - g.getFontMetrics().stringWidth(empty)) / 2),
                        Math.max(18, getHeight() / 2));
            }
            if (spacesPerRow > 0) {
                for (int row = 1; row < physicalRows; row += 2) {
                    int y = rowTop(row) - aisleHeight();
                    g.setColor(FIELD);
                    g.fillRect(0, y, getWidth(), aisleHeight() - 2);
                    g.setColor(MUTED);
                    g.setFont(BASE.deriveFont(9f));
                    int aisle = row / 2;
                    String road = aisle < physicalAisles.size() ? t("overview.aisleLabel", physicalAisles.get(aisle))
                            : t("overview.drivingLane");
                    g.drawString(road, 8, y + 10);
                }
            }
            for (int i = 0; i < shown(); i++) {
                Space s = filtered.get(page * pageSize() + i);
                Status status = s.status();
                Color accent = COLORS.get(status);
                Rectangle r = cellBounds(i);
                if (spacesPerRow == 0 && i > 0 && i % columns() == 0) {
                    int y = r.y - 7;
                    g.setColor(LINE);
                    int middle = getWidth() / 2;
                    g.setFont(BASE.deriveFont(10f));
                    String road = i / columns() % 2 == 1 ? t("overview.drivingLane") : t("overview.drivingLane2");
                    int gap = g.getFontMetrics().stringWidth(road) / 2 + 8;
                    g.drawLine(3, y, middle - gap, y);
                    g.drawLine(middle + gap, y, getWidth() - 6, y);
                    g.setColor(MUTED);
                    g.drawString(road, middle - g.getFontMetrics().stringWidth(road) / 2, y + 4);
                }
                g.setColor(SURFACES.get(status));
                g.fillRoundRect(r.x, r.y, r.width - 1, r.height - 1, 4, 4);
                g.setColor(isFocusOwner() && focus == i ? TEAL : accent.darker().darker());
                g.drawRoundRect(r.x, r.y, r.width - 1, r.height - 1, 4, 4);
                if (spacesPerRow > 0) {
                    paintPhysicalSpace(g, s, accent, r);
                    continue;
                }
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
                fitFont(g, MONO.deriveFont(Font.BOLD, r.width >= 130 ? 14f : 12f), s.spot().code(), r.width - 36);
                g.drawString(s.spot().code(), x + 17, y + 1);
                g.setColor(accent);
                String desc = status.label() + (s.spot().hasCharger() ? t("overview.charging") : "")
                        + (s.spot().accessible() ? t("overview.accessible") : "");
                fitFont(g, BASE.deriveFont(11f), desc, r.width - 31);
                g.drawString(desc, x + 17, y + 17);
                if (status == Status.RESERVED) {
                    g.setColor(System.currentTimeMillis() / 1100 % 2 == 0 ? accent : accent.darker());
                    g.fillOval(r.x + r.width - 8, r.y + 4, 4, 4);
                }
            }
            g.dispose();
        }

        private void paintPhysicalSpace(Graphics2D g, Space space, Color accent, Rectangle bounds) {
            String code = space.spot().code();
            String status = space.status().label();
            int left = bounds.x + 5;
            int width = bounds.width - 10;
            boolean compact = bounds.height < 23;
            g.setColor(space.status() == Status.RESERVED && System.currentTimeMillis() / 1100 % 2 != 0
                    ? accent.darker() : accent);
            g.fillRect(bounds.x + 1, bounds.y + 2, 2, Math.max(1, bounds.height - 4));
            g.setColor(INK);
            fitFont(g, MONO.deriveFont(Font.BOLD, compact ? 10f : 12f), code, width);
            var metrics = g.getFontMetrics();
            int baseline = bounds.y + (bounds.height + metrics.getAscent() - metrics.getDescent()) / 2;
            g.drawString(code, left, compact ? baseline : baseline - 6);
            if (!compact) {
                g.setColor(accent);
                fitFont(g, BASE.deriveFont(10f), status, width);
                g.drawString(status, left, baseline + 7);
            }
        }
    }
}
