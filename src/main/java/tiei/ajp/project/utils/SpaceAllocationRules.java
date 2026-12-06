/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.utils;

import tiei.ajp.project.model.SpaceCategory;
import tiei.ajp.project.model.VehicleType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Converts zone quotas into whole spaces using deterministic largest-remainder rounding.
 */
public class SpaceAllocationRules {
    private final Map<SpaceCategory, Integer> categoryPercentages;
    private final Map<SpaceCategory, Map<VehicleType, Integer>> vehiclePercentages;
    private final int chargingPercentage;
    private final int accessiblePercentage;
    private final int overlapPercentage;
    private final Map<SpaceCategory, Integer> accessibleCategories;
    final boolean allowBackToBackCharging;

    SpaceAllocationRules(LayoutJson root) {
        LayoutJson categories = root.field("spaceCategoryPercentagesPerZone");
        categoryPercentages = ParkingLayoutLoader.percentages(categories, SpaceCategory.class);
        categories.require(categoryPercentages.size() == SpaceCategory.values().length,
                "every space category must have a percentage");

        LayoutJson vehicles = root.field("vehicleTypePercentagesByCategory");
        vehiclePercentages = new EnumMap<>(SpaceCategory.class);
        LayoutJson general = vehicles.field("GENERAL_USE");
        Map<VehicleType, Integer> generalMix = ParkingLayoutLoader.percentages(general, VehicleType.class);
        general.require(!generalMix.containsKey(VehicleType.LARGE_VEHICLE),
                "general-use spaces support cars and motorcycles");
        vehiclePercentages.put(SpaceCategory.GENERAL_USE, generalMix);
        vehiclePercentages.put(SpaceCategory.LONG_TERM,
                ParkingLayoutLoader.percentages(vehicles.field("LONG_TERM"), VehicleType.class));
        vehicles.fields().forEachRemaining(entry -> vehicles.require(
                entry.getKey().equals("GENERAL_USE") || entry.getKey().equals("LONG_TERM"),
                "unexpected vehicle mix for " + entry.getKey()));
        vehiclePercentages.put(SpaceCategory.AIRPORT_EMPLOYEE, Map.of(VehicleType.CAR, 100));
        vehiclePercentages.put(SpaceCategory.AIRLINE_STAFF, Map.of(VehicleType.CAR, 100));
        vehiclePercentages.put(SpaceCategory.COMMERCIAL, Map.of(VehicleType.LARGE_VEHICLE, 100));

        LayoutJson charging = root.field("chargingSpaces");
        chargingPercentage = charging.field("percentagePerZone").percentage();
        LayoutJson order = charging.field("allocationOrder");
        order.require(order.strings().equals(List.of("category", "vehicleType")), "expected category, then vehicleType");
        charging.field("rounding").expect("largest-remainder");
        LayoutJson preferences = charging.field("placementPreferences");
        preferences.field("generalUseCars").expect("distribute-across-blocks");
        preferences.field("largeVehicles").expect("near-aisle-entrances");
        allowBackToBackCharging = preferences.field("allowBetweenBackToBackRows").flag();

        LayoutJson accessible = root.field("accessibleSpaces");
        accessiblePercentage = accessible.field("percentagePerZone").percentage();
        overlapPercentage = accessible.field("chargingOverlapPercentage").percentage();
        accessible.field("vehicleType").expect("CAR");
        accessible.field("rounding").expect("largest-remainder");
        accessible.field("placementPreference").expect("near-hall-walking-entrances");
        LayoutJson distribution = accessible.field("categoryPercentages");
        accessibleCategories = ParkingLayoutLoader.percentages(distribution, SpaceCategory.class);
        distribution.require(accessibleCategories.keySet().stream().allMatch(category ->
                        category == SpaceCategory.GENERAL_USE || category == SpaceCategory.AIRPORT_EMPLOYEE),
                "accessible spaces require general-use or airport employee car spaces");
    }

    /**
     * Calculates and validates category, vehicle, and facility counts for a zone.
     *
     * @param capacity the total number of spaces generated for the zone
     * @param zoneCode the configured zone code
     * @return the nonempty quotas for the zone
     */
    List<Quota> quotas(int capacity, String zoneCode) {
        Map<SpaceCategory, Integer> categoryCounts = distribute(capacity, categoryPercentages, SpaceCategory.class);
        Map<SpaceCategory, Integer> chargingCounts = distribute(applyPercent(capacity, chargingPercentage),
                categoryCounts, SpaceCategory.class);
        int accessibleCount = applyPercent(capacity, accessiblePercentage);
        Map<SpaceCategory, Integer> accessibleCounts = distribute(accessibleCount, accessibleCategories, SpaceCategory.class);
        Map<SpaceCategory, Integer> overlapCounts = distribute(applyPercent(accessibleCount, overlapPercentage),
                accessibleCounts, SpaceCategory.class);

        List<Quota> quotas = new ArrayList<>();
        for (SpaceCategory category : SpaceCategory.values()) {
            Map<VehicleType, Integer> vehicles = distribute(categoryCounts.get(category), vehiclePercentages.get(category),
                    VehicleType.class);
            Map<VehicleType, Integer> chargers = distribute(chargingCounts.get(category), vehicles, VehicleType.class);
            for (VehicleType vehicle : VehicleType.values()) {
                Quota quota = new Quota(category, vehicle, vehicles.get(vehicle), chargers.get(vehicle),
                        vehicle == VehicleType.CAR ? accessibleCounts.get(category) : 0,
                        vehicle == VehicleType.CAR ? overlapCounts.get(category) : 0);
                if (quota.overlap > Math.min(quota.charging, quota.accessible)
                        || (long) quota.charging + quota.accessible - quota.overlap > quota.count) {
                    throw new IllegalArgumentException("Zone " + zoneCode + " has incompatible chargingSpaces and "
                            + "accessibleSpaces quotas for " + category + "/" + vehicle);
                }
                if (quota.count > 0) {
                    quotas.add(quota);
                }
            }
        }
        return quotas;
    }

    /**
     * Converts a percentage into a whole-space count, rounding halves up.
     *
     * @param total   the number of spaces being allocated
     * @param percent the percentage of those spaces to allocate
     * @return the rounded count
     */
    private static int applyPercent(int total, int percent) {
        return (int) ((total * (long) percent + 50) / 100);
    }

    /**
     * Apportions a total by weight using largest-remainder rounding and enum order for ties.
     *
     * @param <E>     the enum type used for allocation keys
     * @param total   the number of spaces being allocated
     * @param weights the relative weights for the allocation
     * @param type    the enum class defining the supported keys
     * @return the allocated counts by enum value
     */
    private static <E extends Enum<E>> Map<E, Integer> distribute(int total, Map<E, Integer> weights, Class<E> type) {
        long weightSum = weights.values().stream().mapToLong(Integer::longValue).sum();
        Map<E, Integer> result = new EnumMap<>(type);
        for (E key : type.getEnumConstants()) {
            int weight = weights.getOrDefault(key, 0);
            result.put(key, weightSum == 0 ? 0 : (int) ((long) total * weight / weightSum));
        }
        if (total > 0) {
            List<E> ordered = weights.keySet().stream().filter(key -> weights.get(key) > 0)
                    .sorted(Comparator.<E>comparingLong(key -> (long) total * weights.get(key) % weightSum)
                            .reversed().thenComparingInt(Enum::ordinal))
                    .toList();
            int left = total - result.values().stream().mapToInt(Integer::intValue).sum();
            for (int index = 0; index < left; index++) {
                result.merge(ordered.get(index), 1, Integer::sum);
            }
        }
        return result;
    }

    public static class Quota {
        final SpaceCategory category;
        final VehicleType vehicle;
        final int count;
        final int charging;
        final int accessible;
        final int overlap;

        Quota(SpaceCategory category, VehicleType vehicle, int count, int charging, int accessible, int overlap) {
            this.category = category;
            this.vehicle = vehicle;
            this.count = count;
            this.charging = charging;
            this.accessible = accessible;
            this.overlap = overlap;
        }
    }
}
