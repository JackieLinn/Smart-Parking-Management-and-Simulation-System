/*
 * Group members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.utils;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/** Reads typed values and preserves their location for configuration errors. */
class LayoutJson {
    private final JsonNode node;
    private final String path;

    LayoutJson(JsonNode node, String path) {
        this.node = node;
        this.path = path;
    }

    LayoutJson field(String name) {
        require(node != null && node.isObject(), "expected an object");
        LayoutJson field = new LayoutJson(node.get(name), path + "." + name);
        field.require(field.node != null && !field.node.isNull(), "required field is missing");
        return field;
    }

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

    Iterator<Map.Entry<String, JsonNode>> fields() {
        require(node.isObject(), "expected an object");
        return node.properties().iterator();
    }

    String text() {
        require(node.isTextual() && !node.textValue().isBlank(), "expected a nonempty string");
        require(node.textValue().equals(node.textValue().strip()), "unexpected leading or trailing whitespace");
        return node.textValue();
    }

    List<String> strings() {
        return elements().stream().map(LayoutJson::text).toList();
    }

    long id() {
        require(node.isIntegralNumber() && node.canConvertToLong() && node.longValue() > 0,
                "expected a positive integer ID");
        return node.longValue();
    }

    int positiveInt() {
        require(node.isIntegralNumber() && node.canConvertToInt() && node.intValue() > 0,
                "expected a positive integer");
        return node.intValue();
    }

    int percentage() {
        require(node.isIntegralNumber() && node.canConvertToInt() && node.intValue() >= 0 && node.intValue() <= 100,
                "expected an integer percentage from 0 to 100");
        return node.intValue();
    }

    double meters(boolean allowZero) {
        double value = node.doubleValue();
        require(node.isNumber() && Double.isFinite(value) && (allowZero ? value >= 0 : value > 0),
                allowZero ? "expected nonnegative meters" : "expected positive meters");
        return value;
    }

    boolean flag() {
        require(node.isBoolean(), "expected a boolean");
        return node.booleanValue();
    }

    void expect(String supported) {
        require(text().equals(supported), "expected " + supported);
    }

    void expectTrue() {
        require(flag(), "expected true for this layout");
    }

    void require(boolean valid, String message) {
        if (!valid) {
            throw error(message);
        }
    }

    IllegalArgumentException error(String message) {
        return new IllegalArgumentException(path + ": " + message);
    }
}
