/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tiei.ajp.project.model.UserType;
import tiei.ajp.project.utils.ParkingPricingLoader;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks configured tariffs, discounts and the treatment of fines during settlement.
 */
public class ParkingPricingServiceTest {
    private final ParkingPricingService pricing = new ParkingPricingService(ParkingPricingLoader.loadDefault());

    @ParameterizedTest
    @CsvSource({
            "0, 0", "1, 2", "60, 2", "61, 4", "1199, 40", "1380, 40", "1440, 40", "1441, 42",
            "2879, 65", "2880, 65", "4320, 90", "5960, 138", "7200, 155", "8640, 180",
            "9240, 200", "10080, 200", "10081, 202", "11520, 240", "23040, 465"
    })
    void calculatesWholeDayAndWeekCombinationsAndCapsPartialHours(long minutes, int expected) {
        assertEquals(BigDecimal.valueOf(expected).setScale(2), pricing.standardFee(Duration.ofMinutes(minutes)));
    }

    @Test
    void usesExactDurationForTheAirportEmployeeDiscount() {
        Duration day = Duration.ofDays(1);
        assertEquals(new BigDecimal("20.00"),
                pricing.calculate(day.minusNanos(1), UserType.AIRPORT_EMPLOYEE, List.of()).parkingFee());
        assertEquals(new BigDecimal("40.00"),
                pricing.calculate(day, UserType.AIRPORT_EMPLOYEE, List.of()).parkingFee());
        assertEquals(new BigDecimal("20.00"),
                pricing.calculate(day, UserType.AIRLINE_STAFF, List.of()).parkingFee());
        assertEquals(new BigDecimal("2.00"), pricing.standardFee(Duration.ofNanos(1)));
    }

    @Test
    void reportsInvalidMoneyWithItsFileAndField() throws IOException {
        String invalid = bundledJson().replace("\"hourlyRate\": 2", "\"hourlyRate\": 2.001");
        IOException error = assertThrows(IOException.class, () -> ParkingPricingLoader.load(
                new ByteArrayInputStream(invalid.getBytes(StandardCharsets.UTF_8)), "test-pricing.json"));
        assertTrue(error.getMessage().contains("test-pricing.json"));
        assertTrue(error.getMessage().contains("$.parkingRates.hourlyRate"));
    }

    static String bundledJson() throws IOException {
        try (var input = ParkingPricingServiceTest.class.getResourceAsStream("/data/parking-pricing.json")) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
