/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.utils;

import tiei.ajp.project.model.ParkingAisle;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.SpaceCategory;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.utils.ParkingLayoutLoader.Block;
import tiei.ajp.project.utils.ParkingLayoutLoader.LayoutGeometry;
import tiei.ajp.project.utils.ParkingLayoutLoader.ZoneDefinition;
import tiei.ajp.project.utils.SpaceAllocationRules.Quota;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Expands the configured block grid into parking spaces and estimates travel along its roads.
 */
public class ParkingLayoutGenerator {
    private final LayoutGeometry geometry;
    private final SpaceAllocationRules allocation;

    ParkingLayoutGenerator(LayoutGeometry geometry, SpaceAllocationRules allocation) {
        this.geometry = geometry;
        this.allocation = allocation;
    }

    /**
     * Builds the zone geometry, aisle inventory, space inventory, and distance estimates.
     *
     * @param airportCode the configured airport code
     * @param airportName the configured airport name
     * @param halls       the configured hall codes and IDs in display order
     * @param zones       the zone definitions in map order
     * @param gates       the gates indexed by their display code
     * @return the generated parking layout
     */
    ParkingLayout generate(String airportCode, String airportName, Map<String, Long> halls,
                           List<ZoneDefinition> zones, Map<String, ParkingLayout.Gate> gates) {
        List<ParkingAisle> aisles = new ArrayList<>();
        List<ParkingSpace> spaces = new ArrayList<>();
        Map<Long, ParkingLayout.Position> positions = new LinkedHashMap<>();
        Map<String, ParkingLayout.ZoneGeometry> zoneGeometry = new LinkedHashMap<>();
        double mainRoadDepth = zones.stream().mapToDouble(this::depth).max().orElseThrow();
        double zoneWest = 0;

        for (ZoneDefinition zone : zones) {
            String zoneCode = zone.zone.code();
            double width = width(zone);
            double depth = depth(zone);
            if (!Double.isFinite(zoneWest + width) || !Double.isFinite(depth)) {
                throw new IllegalArgumentException("Zone " + zoneCode + ": layout dimensions are too large");
            }
            zoneGeometry.put(zoneCode, new ParkingLayout.ZoneGeometry(width, depth, zoneWest + width / 2,
                    mainRoadDepth - depth));
            zoneWest += width + geometry.zoneGap;

            List<Quota> quotas = allocation.quotas(zone.capacity(), zoneCode);
            List<List<SpaceSlot>> blocks = new ArrayList<>();
            for (Block block : zone.blocks) {
                blocks.add(generateBlock(zone, block, aisles, width, depth));
            }
            List<SpaceSlot> slots = blocks.stream().flatMap(List::stream).toList();
            assignFeatures(quotas, blocks, slots, zoneCode);
            for (SpaceSlot slot : slots) {
                long id = spaces.size() + 1L;
                spaces.add(new ParkingSpace(id, slot.code, slot.aisleId, slot.category, slot.vehicle,
                        slot.charging, slot.accessible));
                positions.put(id, new ParkingLayout.Position(zoneCode, slot.blockCode, slot.blockPosition,
                        slot.drivingDistance, slot.walkingDistance, slot.approach));
            }
        }

        return new ParkingLayout(airportCode, airportName, halls,
                zones.stream().map(zone -> zone.zone).toList(), aisles, spaces, zoneGeometry, gates, positions,
                geometry.junctionToEntrance, geometry.zoneExitToHall);
    }

    /**
     * Calculates the zone's width from its block columns and access roads.
     *
     * @param zone the layout definition of the zone
     * @return the zone width in meters
     */
    private double width(ZoneDefinition zone) {
        int columns = zone.blocks.stream().mapToInt(block -> block.column).max().orElseThrow();
        return columns * geometry.blockWidth + (columns + 1.0) * geometry.roadWidth;
    }

    /**
     * Calculates the zone's depth from its block rows and cross roads.
     *
     * @param zone the layout definition of the zone
     * @return the zone depth in meters
     */
    private double depth(ZoneDefinition zone) {
        int rows = zone.blocks.stream().mapToInt(block -> block.row).max().orElseThrow();
        return rows * geometry.blockDepth + (rows - 1.0) * geometry.roadWidth;
    }

    /**
     * Generates numbered space positions and the aisles that serve them.
     *
     * @param zone      the layout definition of the zone
     * @param block     the block and its grid position
     * @param aisles    the list that receives the generated aisles
     * @param zoneWidth the zone width in meters
     * @param zoneDepth the zone depth in meters
     * @return the space positions in block numbering order
     */
    private List<SpaceSlot> generateBlock(ZoneDefinition zone, Block block, List<ParkingAisle> aisles,
                                          double zoneWidth, double zoneDepth) {
        double blockWest = geometry.roadWidth + (block.column - 1) * (geometry.blockWidth + geometry.roadWidth);
        double blockNorth = (block.row - 1) * (geometry.blockDepth + geometry.roadWidth);
        double centerX = zoneWidth / 2;
        double westRoadX = blockWest - geometry.roadWidth / 2;
        double eastRoadX = blockWest + geometry.blockWidth + geometry.roadWidth / 2;
        double aislePitch = geometry.blockDepth / zone.aisleCount;
        if (geometry.aisleWidth >= aislePitch) {
            throw new IllegalArgumentException("Zone " + zone.zone.code()
                    + ": parkingAisleWidthMeters must leave room for two rows in each aisle band");
        }
        double spacePitch = geometry.blockWidth / zone.spacesPerRow;
        var blockGeometry = new ParkingLayout.BlockGeometry(block.code, blockWest, blockNorth,
                geometry.blockWidth, geometry.blockDepth, zone.aisleCount, zone.spacesPerRow);

        List<SpaceSlot> slots = new ArrayList<>();
        for (int aisle = 0; aisle < zone.aisleCount; aisle++) {
            long aisleId = aisles.size() + 1L;
            aisles.add(new ParkingAisle(aisleId, zone.zone.id(),
                    block.code + "-" + String.format(Locale.ROOT, "%02d", aisle + 1)));
            double aisleY = blockNorth + (aisle + 0.5) * aislePitch;
            double driveToWest = distanceAlongRoads(centerX, westRoadX, aisleY, zoneDepth);
            double driveToEast = distanceAlongRoads(centerX, eastRoadX, aisleY, zoneDepth);
            for (int side = 0; side < 2; side++) {
                // Each aisle has a north row and a south row. Only the block's outer rows face its walls.
                boolean outerRow = (aisle == 0 && side == 0) || (aisle == zone.aisleCount - 1 && side == 1);
                boolean chargingAllowed = allocation.allowBackToBackCharging || !zone.backToBack || outerRow;
                for (int column = 0; column < zone.spacesPerRow; column++) {
                    double spaceX = blockWest + (column + 0.5) * spacePitch;
                    double throughWest = Math.abs(centerX - westRoadX) + spaceX - westRoadX;
                    double throughEast = Math.abs(centerX - eastRoadX) + eastRoadX - spaceX;
                    double lateralDistance = Math.min(throughWest, throughEast);
                    double distanceWest = driveToWest + spaceX - westRoadX;
                    double distanceEast = driveToEast + eastRoadX - spaceX;
                    double driving = Math.min(distanceWest, distanceEast);
                    boolean fromWest = distanceWest <= distanceEast;
                    double roadX = fromWest ? westRoadX : eastRoadX;
                    var approach = new ParkingLayout.Approach(blockGeometry, aisle * 2 + side, column, fromWest,
                            roadX, roadTurnY(centerX, roadX, zoneDepth), aisleY, spaceX);
                    // Walking uses a block-side path and the rear walkway, with the configured exit connector.
                    double walking = lateralDistance + aisle * aislePitch + geometry.aisleToBlockWalkingExit + blockNorth;
                    double distanceToAisleEnd = Math.min(spaceX - westRoadX, eastRoadX - spaceX);
                    int position = slots.size() + 1;
                    String code = block.code + "-" + String.format(Locale.ROOT, "%03d", position);
                    slots.add(new SpaceSlot(code, block.code, position, aisleId, chargingAllowed, driving,
                            walking, distanceToAisleEnd, approach));
                }
            }
        }
        return slots;
    }

    /**
     * Estimates travel to one aisle entrance along the zone roads.
     *
     * @param entranceX the horizontal coordinate of the zone entrance in meters
     * @param sideRoadX the horizontal coordinate of the side road in meters
     * @param aisleY    the depth of the parking aisle center line in meters
     * @param zoneDepth the zone depth in meters
     * @return the estimated distance from the zone entrance in meters
     */
    private double distanceAlongRoads(double entranceX, double sideRoadX, double aisleY, double zoneDepth) {
        double lateral = Math.abs(entranceX - sideRoadX);
        double direct = zoneDepth - aisleY + lateral;
        return direct + 2 * Math.max(0, aisleY - roadTurnY(entranceX, sideRoadX, zoneDepth));
    }

    private double roadTurnY(double entranceX, double sideRoadX, double zoneDepth) {
        double southernCrossRoad = zoneDepth - geometry.blockDepth - geometry.roadWidth / 2;
        // A central entrance between columns reaches the next side road via an internal crossroad.
        // For a single block row or an entrance facing a block, use a front access connection.
        double centerRoadOffset = (entranceX - geometry.roadWidth / 2) / (geometry.blockWidth + geometry.roadWidth);
        boolean entranceOnRoad = Math.abs(centerRoadOffset - Math.rint(centerRoadOffset)) < 1e-8;
        if (Math.abs(entranceX - sideRoadX) < 1e-8 || southernCrossRoad < 0 || !entranceOnRoad) {
            return zoneDepth;
        }
        // A crossroad south of the aisle lies on the direct route. Otherwise the final leg doubles back.
        return southernCrossRoad;
    }

    /**
     * Places combined facilities first and distributes the remaining parking and facility quotas.
     *
     * @param quotas   the parking and facility quotas for the zone
     * @param blocks   the positions grouped by block
     * @param slots    the complete list of positions in the zone
     * @param zoneCode the configured zone code
     */
    private void assignFeatures(List<Quota> quotas, List<List<SpaceSlot>> blocks, List<SpaceSlot> slots,
                                String zoneCode) {
        List<SpaceSlot> nearHall = new ArrayList<>(slots);
        nearHall.sort(Comparator.comparingDouble(slot -> slot.walkingDistance));
        List<SpaceSlot> nearAisleEnd = new ArrayList<>(slots);
        nearAisleEnd.sort(Comparator.comparingDouble(slot -> slot.distanceToAisleEnd));
        List<SpaceSlot> spreadAcrossBlocks = new ArrayList<>();
        int largestBlock = blocks.stream().mapToInt(List::size).max().orElseThrow();
        for (int index = 0; index < largestBlock; index++) {
            for (List<SpaceSlot> block : blocks) {
                if (index < block.size()) {
                    spreadAcrossBlocks.add(block.get(index));
                }
            }
        }

        // Place the overlap before independent charging and accessibility quotas so it is counted once.
        for (Quota quota : quotas) {
            assign(nearHall, quota, quota.overlap, true, true, zoneCode);
        }
        for (Quota quota : quotas) {
            List<SpaceSlot> preferred = slots;
            if (quota.vehicle == VehicleType.LARGE_VEHICLE) {
                preferred = nearAisleEnd;
            } else if (quota.category == SpaceCategory.GENERAL_USE && quota.vehicle == VehicleType.CAR) {
                preferred = spreadAcrossBlocks;
            }
            assign(preferred, quota, quota.charging - quota.overlap, true, false, zoneCode);
        }
        for (Quota quota : quotas) {
            assign(nearHall, quota, quota.accessible - quota.overlap, false, true, zoneCode);
        }
        // A shared cursor fills the remaining slots in their layout order.
        int next = 0;
        for (Quota quota : quotas) {
            int remaining = quota.count - quota.charging - quota.accessible + quota.overlap;
            for (int index = 0; index < remaining; index++) {
                while (slots.get(next).category != null) {
                    next++;
                }
                slots.get(next++).assign(quota, false, false);
            }
        }
    }

    /**
     * Assigns a quota to eligible slots in the order of the supplied candidates.
     *
     * @param candidates the candidate positions in preferred placement order
     * @param quota      the space category, vehicle type, and requested quantities
     * @param count      the number of positions to assign
     * @param charging   whether the placement requires a charger
     * @param accessible whether the placement is designated as accessible
     * @param zoneCode   the configured zone code
     */
    private void assign(List<SpaceSlot> candidates, Quota quota, int count, boolean charging, boolean accessible,
                        String zoneCode) {
        if (count == 0) {
            return;
        }
        for (SpaceSlot slot : candidates) {
            if (slot.category == null && (!charging || slot.chargingAllowed)) {
                slot.assign(quota, charging, accessible);
                if (--count == 0) {
                    return;
                }
            }
        }
        throw new IllegalArgumentException("Zone " + zoneCode + ": not enough positions for configured facilities");
    }

    public static class SpaceSlot {
        final String code;
        final String blockCode;
        final int blockPosition;
        final long aisleId;
        final boolean chargingAllowed;
        final double drivingDistance;
        final double walkingDistance;
        final double distanceToAisleEnd;
        final ParkingLayout.Approach approach;
        SpaceCategory category;
        VehicleType vehicle;
        boolean charging;
        boolean accessible;

        SpaceSlot(String code, String blockCode, int blockPosition, long aisleId, boolean chargingAllowed,
                  double drivingDistance, double walkingDistance, double distanceToAisleEnd,
                  ParkingLayout.Approach approach) {
            this.code = code;
            this.blockCode = blockCode;
            this.blockPosition = blockPosition;
            this.aisleId = aisleId;
            this.chargingAllowed = chargingAllowed;
            this.drivingDistance = drivingDistance;
            this.walkingDistance = walkingDistance;
            this.distanceToAisleEnd = distanceToAisleEnd;
            this.approach = approach;
        }

        /**
         * Sets the category, vehicle type, and facilities for this space position.
         *
         * @param quota      the space category, vehicle type, and requested quantities
         * @param charging   whether the placement requires a charger
         * @param accessible whether the placement is designated as accessible
         */
        void assign(Quota quota, boolean charging, boolean accessible) {
            category = quota.category;
            vehicle = quota.vehicle;
            this.charging = charging;
            this.accessible = accessible;
        }
    }
}
