package openui.lang;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;

final class Ops {
  static boolean truthy(JsonNode v) {
    if (v.isNull())
      return false;
    if (v.isBoolean())
      return v.asBoolean();
    if (v.isNumber())
      return v.asDouble() != 0;
    if (v.isTextual())
      return !v.asText().isEmpty();
    return true;
  }

  private static double parse(JsonNode v) {
    if (v.isNumber())
      return v.asDouble();
    if (v.isBoolean())
      return v.asBoolean() ? 1 : 0;
    String s = v.asText().trim();
    if (s.isEmpty())
      return 0;
    try {
      return Double.parseDouble(s);
    } catch (NumberFormatException e) {
      return Double.NaN;
    }
  }

  static double number(JsonNode v) {
    if (v.isNull() || v.isContainerNode())
      return 0;
    double d = parse(v);
    return Double.isNaN(d) ? 0 : d;
  }

  static JsonNode num(double d) {
    if (Double.isNaN(d) || Double.isInfinite(d))
      return IntNode.valueOf(0);
    if (d != Math.rint(d) || Math.abs(d) > 9e15)
      return DoubleNode.valueOf(d);
    if (Math.abs(d) <= Integer.MAX_VALUE)
      return IntNode.valueOf((int) d);
    return LongNode.valueOf((long) d);
  }

  private static String text(JsonNode v) {
    if (v.isNull())
      return "";
    if (v.isNumber())
      return num(v.asDouble()).asText();
    return v.asText();
  }

  static boolean equal(JsonNode a, JsonNode b) {
    if (a.isNull() || b.isNull())
      return a.isNull() && b.isNull();
    if (a.isContainerNode() || b.isContainerNode())
      return a == b;
    if (a.isTextual() && b.isTextual())
      return a.asText().equals(b.asText());
    return parse(a) == parse(b);
  }

  static JsonNode apply(String op, JsonNode a, JsonNode b) {
    double x = number(a), y = number(b);
    return switch (op) {
      case "+" -> a.isTextual() || b.isTextual()
          ? TextNode.valueOf(text(a) + text(b))
          : num(x + y);
      case "-" -> num(x - y);
      case "*" -> num(x * y);
      case "/" -> num(y == 0 ? 0 : x / y);
      case "%" -> num(y == 0 ? 0 : x % y);
      case "==" -> BooleanNode.valueOf(equal(a, b));
      case "!=" -> BooleanNode.valueOf(!equal(a, b));
      case ">" -> BooleanNode.valueOf(x > y);
      case "<" -> BooleanNode.valueOf(x < y);
      case ">=" -> BooleanNode.valueOf(x >= y);
      case "<=" -> BooleanNode.valueOf(x <= y);
      default -> NullNode.instance;
    };
  }

  /**
   * a.b or a[b]. On a list, a number picks an item and a name collects that field
   * from every item.
   */
  static JsonNode member(JsonNode target, JsonNode key) {
    if (target.isArray() && key.isNumber()) {
      JsonNode item = target.get(key.asInt());
      return item == null ? NullNode.instance : item;
    }
    if (target.isArray() && key.asText().equals("length"))
      return num(target.size());
    if (target.isArray()) {
      ArrayNode out = JsonNodeFactory.instance.arrayNode();
      target.forEach(item -> out.add(field(item, key.asText())));
      return out;
    }
    return field(target, key.asText());
  }

  /**
   * One field of one value. On a list, a digit name like "0" means that position.
   */
  private static JsonNode field(JsonNode target, String name) {
    JsonNode found;
    if (target.isArray())
      found = name.matches("[0-9]{1,9}") ? target.get(Integer.parseInt(name)) : null;
    else if (target.has("type") && target.has("props"))
      found = null; // a component has no fields
    else
      found = target.get(name);
    return found == null ? NullNode.instance : found;
  }
}
