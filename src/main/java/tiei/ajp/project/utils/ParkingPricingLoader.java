/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.utils;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import tiei.ajp.project.model.ParkingPenalty;
import tiei.ajp.project.model.ParkingPricing;
import tiei.ajp.project.model.ParkingPricing.Settlement;
import tiei.ajp.project.model.ParkingPricing.UserPolicy;
import tiei.ajp.project.model.UserType;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Currency;
import java.util.EnumMap;
import java.util.List;

/**
 * Reads the bundled or supplied parking-pricing configuration.
 */
public class ParkingPricingLoader {
    private static final String RESOURCE = "/data/parking-pricing.json";
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private static ParkingPricing defaultPricing;

    /**
     * Loads the policy packaged with the application once per process.
     *
     * @return the configured default policy
     */
    public static synchronized ParkingPricing loadDefault() {
        if (defaultPricing == null) {
            try (InputStream input = ParkingPricingLoader.class.getResourceAsStream(RESOURCE)) {
                if (input == null) {
                    throw new IOException("Missing pricing resource: " + RESOURCE);
                }
                defaultPricing = load(input, RESOURCE);
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        }
        return defaultPricing;
    }

    /**
     * Loads a pricing policy from JSON. The caller owns the stream.
     *
     * @param input  the JSON input
     * @param source the source name used for validation errors
     * @return the validated policy
     * @throws IOException if the JSON or policy is invalid
     */
    public static ParkingPricing load(InputStream input, String source) throws IOException {
        try {
            LayoutJson root = new LayoutJson(JSON.readTree(input), "$");
            LayoutJson schema = root.field("schemaVersion");
            schema.require(schema.positiveInt() == 1, "unsupported schema version");
            LayoutJson currencyField = root.field("currency");
            currencyField.expect("CNY");
            Currency currency = Currency.getInstance(currencyField.text());

            LayoutJson rates = root.field("parkingRates");
            rates.field("durationBasis").expect("ACTUAL_SPACE_OCCUPANCY");
            rates.field("partialHourRounding").expect("ROUND_UP");
            rates.field("partialHoursCap").expect("NEXT_DAY_OR_WEEK_RATE");
            rates.field("wholeWeekRule").expect("CHARGE_WHOLE_WEEKS_FIRST");
            rates.field("remainingDaysRule").expect("USE_THREE_DAY_BLOCKS_FIRST");
            LayoutJson daily = rates.field("dailyRates");
            BigDecimal dayOne = daily.field("1").money();
            BigDecimal dayTwo = daily.field("2").money();
            BigDecimal dayThree = daily.field("3").money();
            daily.require(dayOne.compareTo(dayTwo) <= 0 && dayTwo.compareTo(dayThree) <= 0,
                    "daily rates must be nondecreasing");
            BigDecimal week = rates.field("weeklyRate").money();
            rates.field("weeklyRate").require(week.compareTo(dayThree.multiply(BigDecimal.TWO)) >= 0,
                    "weekly rate must cover at least two three-day blocks");

            LayoutJson monthly = root.field("monthlySettlement");
            monthly.field("period").expect("CALENDAR_MONTH");
            monthly.field("employeeBillingMonth").expect("EXIT_MONTH");

            LayoutJson users = root.field("userPolicies");
            var policies = new EnumMap<UserType, UserPolicy>(UserType.class);
            for (UserType type : UserType.values()) {
                LayoutJson user = users.field(type.name());
                Settlement settlement = switch (type) {
                    case OCCASIONAL -> Settlement.ELECTRONIC_PAYMENT_AT_EXIT;
                    case SUBSCRIBER -> Settlement.AUTOMATIC_DEBIT_PER_VISIT;
                    case AIRPORT_EMPLOYEE, AIRLINE_STAFF -> Settlement.MONTHLY_AUTOMATIC_DEBIT;
                    case TRANSPORT_OPERATOR -> Settlement.MONTHLY_PASS;
                };
                user.field("settlement").expect(settlement.name());
                int discount = type == UserType.TRANSPORT_OPERATOR ? 0 : user.field("discountPercent").percentage();
                Duration limit = type == UserType.AIRPORT_EMPLOYEE
                        ? Duration.ofHours(user.field("discountAppliesBelowHours").positiveInt()) : null;
                policies.put(type, new UserPolicy(settlement, discount, limit));
            }
            LayoutJson transport = users.field(UserType.TRANSPORT_OPERATOR.name());
            transport.field("excessPricing").expect("STANDARD_RATE_ON_EXCESS_DURATION");
            transport.field("excessSettlement").expect(Settlement.ELECTRONIC_PAYMENT_AT_EXIT.name());
            BigDecimal passPrice = transport.field("monthlyPassPricePerVehicle").money();
            Duration includedStay = Duration.ofHours(transport.field("includedHoursPerVisit").positiveInt());

            LayoutJson fines = root.field("fines");
            fines.field("settlement").expect(Settlement.ELECTRONIC_PAYMENT_AT_EXIT.name());
            LayoutJson discounts = fines.field("discountsApply");
            discounts.require(!discounts.flag(), "fines are excluded from discounts");
            var fineAmounts = new EnumMap<ParkingPenalty.Type, BigDecimal>(ParkingPenalty.Type.class);
            for (ParkingPenalty.Type type : ParkingPenalty.Type.values()) {
                fineAmounts.put(type, fines.field("amounts").field(type.name()).money());
            }
            return new ParkingPricing(currency, rates.field("hourlyRate").money(), List.of(dayOne, dayTwo, dayThree),
                    week, policies, passPrice, includedStay, fineAmounts);
        } catch (IllegalArgumentException | IOException error) {
            throw new IOException("Cannot load parking pricing " + source + ": " + error.getMessage(), error);
        }
    }

}
