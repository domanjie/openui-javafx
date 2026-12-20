package openui.lang;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import java.text.Collator;
import java.util.*;

/**
 * The @Name(...) built-ins. Each takes values and returns a value. No state, no
 * JavaFX.
 */
final class Functions {
  private static final Set<String> KNOWN = Set.of("Upper", "Lower", "Count", "Sort", "Filter");
  private static final Collator ALPHABETICAL = Collator.getInstance(Locale.ROOT);

  static boolean has(String name) {
    return KNOWN.contains(name);
  }

  static JsonNode call(String name, List<JsonNode> args) {
    JsonNode first = args.isEmpty() ? NullNode.instance : args.get(0);
    boolean missing = first.isNull();
    return switch (name) {
      case "Filter" -> filter(first, args); // no list gives []
      case "Count" -> Ops.num(first.isArray() ? first.size() : 0); // no list gives 0
      case "Upper" -> missing ? first : TextNode.valueOf(first.asText().toUpperCase(Locale.ROOT));
      case "Lower" -> missing ? first : TextNode.valueOf(first.asText().toLowerCase(Locale.ROOT));
      case "Sort" -> missing ? first
          : sort(first,
              args.size() > 1 ? args.get(1).asText("") : "",
              args.size() > 2 && args.get(2).asText().equals("desc"));
      default -> NullNode.instance;
    };
  }

  /**
   * Sorts a list. key "" sorts the items themselves, otherwise by that field. Not
   * a list: returned unchanged.
   */
  private static JsonNode sort(JsonNode list, String key, boolean descending) {
    if (!list.isArray())
      return list;
    List<JsonNode> items = new ArrayList<>();
    list.forEach(items::add);
    Comparator<JsonNode> order = (x, y) -> compare(sortKey(x, key), sortKey(y, key));
    items.sort(descending ? order.reversed() : order); // List.sort is stable
    ArrayNode out = JsonNodeFactory.instance.arrayNode();
    out.addAll(items);
    return out;
  }

  private static JsonNode sortKey(JsonNode item, String key) {
    return key.isEmpty() ? item : item.path(key);
  }

  /**
   * Empty first, then numbers by value (also "10" and "9"), then text in
   * dictionary order.
   */
  private static int compare(JsonNode x, JsonNode y) {
    boolean xEmpty = x.isNull() || x.isMissingNode();
    boolean yEmpty = y.isNull() || y.isMissingNode();
    if (xEmpty || yEmpty)
      return Boolean.compare(!xEmpty, !yEmpty);
    Double a = number(x), b = number(y);
    if (a != null && b != null)
      return Double.compare(a, b);
    return ALPHABETICAL.compare(x.asText(), y.asText());
  }

  private static Double number(JsonNode v) {
    if (v.isNumber())
      return v.doubleValue();
    if (v.isTextual() && v.asText().matches("-?[0-9]+(\\.[0-9]+)?"))
      return Double.parseDouble(v.asText());
    return null;
  }

  /**
   * @Filter(list, field, op, value): keeps the items whose field passes the test.
   * Not a list: [].
   */
  private static JsonNode filter(JsonNode list, List<JsonNode> args) {
    ArrayNode out = JsonNodeFactory.instance.arrayNode();
    if (!list.isArray())
      return out;
    String field = args.size() > 1 ? args.get(1).asText("") : "";
    String op = args.size() > 2 && !args.get(2).isNull() ? args.get(2).asText() : "==";
    JsonNode wanted = args.size() > 3 ? args.get(3) : NullNode.instance;
    for (JsonNode item : list) {
      JsonNode actual = item;
      if (!field.isEmpty())
        for (String part : field.split("\\."))
          actual = Ops.member(actual, TextNode.valueOf(part));
      if (matches(actual, op, wanted))
        out.add(item);
    }
    return out;
  }

  private static boolean matches(JsonNode actual, String op, JsonNode wanted) {
    return switch (op) {
      case "==" -> Ops.equal(actual, wanted);
      case "!=" -> !Ops.equal(actual, wanted);
      case ">" -> Ops.number(actual) > Ops.number(wanted);
      case "<" -> Ops.number(actual) < Ops.number(wanted);
      case ">=" -> Ops.number(actual) >= Ops.number(wanted);
      case "<=" -> Ops.number(actual) <= Ops.number(wanted);
      case "contains" -> actual.asText("").contains(wanted.asText(""));
      default -> false; // an unknown op matches nothing
    };
  }
}
