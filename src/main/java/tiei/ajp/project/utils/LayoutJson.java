/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.utils;

import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Reads typed values and preserves their location for configuration errors.
 */
public class LayoutJson {
    private final JsonNode node;
    private final String path;

    LayoutJson(JsonNode node, String path) {
        this.node = node;
        this.path = path;
    }

    /**
     * Reads a required property from a JSON object.
     *
     * @param name the name of the required field
     * @return the child value with its configuration path
     */
    LayoutJson field(String name) {
        require(node != null && node.isObject(), "expected an object");
        LayoutJson field = new LayoutJson(node.get(name), path + "." + name);
        field.require(field.node != null && !field.node.isNull(), "required field is missing");
        return field;
    }

    /**
     * Reads a nonempty JSON array.
     *
     * @return the array elements in source order
     */
    List<LayoutJson> elements() {
        require(node.isArray() && !node.isEmpty(), "expected a nonempty array");
        List<LayoutJson> items = new ArrayList<>();
        for (int index = 0; index < node.size(); index++) {
            LayoutJson item = new LayoutJson(node.get(index), path + "[" + index + "]");
            item.require(!item.node.isNull(), "array element cannot be null");
            items.add(item);
        }
        return items;
    }

    /**
     * Iterates over the properties of a JSON object.
     *
     * @return an iterator over property names and their raw values
     */
    Iterator<Map.Entry<String, JsonNode>> fields() {
        require(node.isObject(), "expected an object");
        return node.properties().iterator();
    }

    /**
     * Reads a nonblank string with no leading or trailing whitespace.
     *
     * @return the validated string
     */
    String text() {
        require(node.isTextual() && !node.textValue().isBlank(), "expected a nonempty string");
        require(node.textValue().equals(node.textValue().strip()), "unexpected leading or trailing whitespace");
        return node.textValue();
    }

    /**
     * Reads an array of nonblank strings.
     *
     * @return the strings in source order
     */
    List<String> strings() {
        return elements().stream().map(LayoutJson::text).toList();
    }

    /**
     * Reads a positive integer ID.
     *
     * @return the ID as a {@code long}
     */
    long id() {
        require(node.isIntegralNumber() && node.canConvertToLong() && node.longValue() > 0,
                "expected a positive integer ID");
        return node.longValue();
    }

    /**
     * Reads a positive integer.
     *
     * @return the validated integer
     */
    int positiveInt() {
        require(node.isIntegralNumber() && node.canConvertToInt() && node.intValue() > 0,
                "expected a positive integer");
        return node.intValue();
    }

    /**
     * Reads a whole percentage from zero through one hundred.
     *
     * @return the validated percentage
     */
    int percentage() {
        require(node.isIntegralNumber() && node.canConvertToInt() && node.intValue() >= 0 && node.intValue() <= 100,
                "expected an integer percentage from 0 to 100");
        return node.intValue();
    }

    /**
     * Reads a nonnegative currency amount with at most two fractional digits.
     *
     * @return the amount with scale two
     */
    BigDecimal money() {
        require(node.isNumber(), "expected a numeric amount");
        BigDecimal amount = node.decimalValue();
        require(amount.signum() >= 0 && amount.stripTrailingZeros().scale() <= 2,
                "expected a nonnegative amount with at most two fractional digits");
        return amount.setScale(2);
    }

    /**
     * Reads a finite distance in meters and checks its lower bound.
     *
     * @param allowZero whether zero is an acceptable distance
     * @return the validated distance in meters
     */
    double meters(boolean allowZero) {
        double value = node.doubleValue();
        require(node.isNumber() && Double.isFinite(value) && (allowZero ? value >= 0 : value > 0),
                allowZero ? "expected nonnegative meters" : "expected positive meters");
        return value;
    }

    /**
     * Reads a JSON boolean.
     *
     * @return the configured boolean
     */
    boolean flag() {
        require(node.isBoolean(), "expected a boolean");
        return node.booleanValue();
    }

    /**
     * Checks that a JSON string matches the supported configuration value.
     *
     * @param supported the expected setting value
     */
    void expect(String supported) {
        require(text().equals(supported), "expected " + supported);
    }

    /**
     * Checks that a setting required by the current layout model is enabled.
     */
    void expectTrue() {
        require(flag(), "expected true for this layout");
    }

    /**
     * Reports a failed validation at the current JSON path.
     *
     * @param valid   whether the configuration rule is satisfied
     * @param message the validation failure to report
     */
    void require(boolean valid, String message) {
        if (!valid) {
            throw error(message);
        }
    }

    /**
     * Creates a validation exception that includes the current JSON path.
     *
     * @param message the validation failure to report
     * @return an exception describing the invalid value
     */
    IllegalArgumentException error(String message) {
        return new IllegalArgumentException(path + ": " + message);
    }
}
