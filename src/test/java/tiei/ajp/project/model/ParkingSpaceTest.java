/*
 * Group members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParkingSpaceTest {
    @Test
    void existingConstructorCreatesAGeneralUseCarSpace() {
        ParkingSpace space = new ParkingSpace(101L, "B-X9");

        assertEquals(SpaceCategory.GENERAL_USE, space.category());
        assertEquals(VehicleType.CAR, space.vehicleType());
        assertFalse(space.hasCharger());
        assertFalse(space.accessible());
    }

    @Test
    void everyCategorySupportsACharger() {
        for (SpaceCategory category : SpaceCategory.values()) {
            VehicleType vehicleType = category == SpaceCategory.COMMERCIAL ? VehicleType.LARGE_VEHICLE : VehicleType.CAR;
            ParkingSpace space = new ParkingSpace(101L, "B-X9", category, vehicleType, true, false);

            assertTrue(space.hasCharger());
            assertFalse(space.accessible());
        }
    }

    @Test
    void generalUseAndAirportEmployeeSpacesCanBeAccessibleAndHaveACharger() {
        ParkingSpace general = new ParkingSpace(101L, "B-X9", SpaceCategory.GENERAL_USE, VehicleType.CAR, true, true);
        ParkingSpace employee = new ParkingSpace(102L, "B-X10", SpaceCategory.AIRPORT_EMPLOYEE,
                VehicleType.CAR, true, true);

        assertTrue(general.accessible());
        assertTrue(general.hasCharger());
        assertTrue(employee.accessible());
        assertTrue(employee.hasCharger());
    }

    @Test
    void generalUseSupportsMotorcyclesAndLongTermSupportsAllVehicleTypes() {
        ParkingSpace motorcycleSpace = new ParkingSpace(101L, "B-X9", SpaceCategory.GENERAL_USE,
                VehicleType.MOTORCYCLE, false, false);
        assertEquals(VehicleType.MOTORCYCLE, motorcycleSpace.vehicleType());

        for (VehicleType vehicleType : VehicleType.values()) {
            ParkingSpace space = new ParkingSpace(102L, "B-X10", SpaceCategory.LONG_TERM, vehicleType, false, false);
            assertEquals(vehicleType, space.vehicleType());
        }
    }

    @Test
    void rejectsInvalidCategoryAndFeatureCombinations() {
        assertThrows(IllegalArgumentException.class, () -> new ParkingSpace(101L, "B-X9",
                SpaceCategory.GENERAL_USE, VehicleType.LARGE_VEHICLE, false, false));
        assertThrows(IllegalArgumentException.class, () -> new ParkingSpace(102L, "B-X10",
                SpaceCategory.COMMERCIAL, VehicleType.CAR, false, false));
        assertThrows(IllegalArgumentException.class, () -> new ParkingSpace(103L, "B-X11",
                SpaceCategory.LONG_TERM, VehicleType.CAR, true, true));
    }
}
