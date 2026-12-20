package openui.lang;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.*;
import java.util.*;

public final class Evaluator {
  private final ObjectMapper json = new ObjectMapper();
  private final Map<String, Node> program;
  private final JsonNode schema;
  private final Set<String> unresolved = new LinkedHashSet<>();
  private final Set<String> reached = new HashSet<>();
  private final Set<String> path = new HashSet<>();
  private final Map<String, JsonNode> state = new LinkedHashMap<>();
  private final Map<String, JsonNode> named = new LinkedHashMap<>();
  private final ArrayNode errors = json.createArrayNode();
  private String statement;
  private final boolean complete;

  private Evaluator(String source, JsonNode library) {
    program = Parser.parse(source);
    schema = library.get("schema");
    complete = !unclosed(source);
  }

  public static ObjectNode evaluate(String source, JsonNode library) {
    return evaluate(source, library, Map.of());
  }

  public static ObjectNode evaluate(String source, JsonNode library, Map<String, JsonNode> current) {
    Evaluator s = new Evaluator(source, library);
    s.program.forEach((name, node) -> {
      if (name.startsWith("$"))
        s.state.put(name, s.orNull(node));
    });
    current.forEach(s.state::put);
    s.errors.removeAll();
    s.unresolved.clear();

    String entry = s.program.containsKey("root") ? "root" : null;
    if (entry == null) {
      String rootType = library.get("root").asText();
      entry = s.program.keySet().stream()
          .filter(k -> s.program.get(k) instanceof Node.Call c && c.name().equals(rootType))
          .findFirst().orElse(null);
      s.error("no-root", null);
    }
    JsonNode root = entry == null ? null : s.value(new Node.Ref(entry));
    if ("root".equals(entry) && (root == null || !root.has("type"))) {
      s.error("no-root", null);
      root = null;
    }
    ObjectNode out = s.json.createObjectNode();
    out.set("root", root == null ? NullNode.instance : root);
    out.set("errors", s.errors);
    ArrayNode missing = out.putArray("unresolved");
    s.unresolved.forEach(missing::add);
    ArrayNode orphans = out.putArray("orphans");
    if (entry != null) {
      s.mark(new Node.Ref(entry));
      s.program.keySet().stream()
          .filter(k -> !k.startsWith("$") && !s.reached.contains(k) && !isTool(s.program.get(k)))
          .forEach(orphans::add);
    }
    out.put("incomplete", unclosed(source));
    ObjectNode states = out.putObject("state");
    s.state.forEach((k, v) -> states.set(k, v));
    ObjectNode names = out.putObject("named");
    s.named.forEach(names::set);
    return out;
  }

  private void error(String code, String id) {
    ObjectNode e = errors.addObject().put("code", code);
    if (id != null)
      e.put("statementId", id);
  }

  // Records every statement the screen mentions, used or not.
  private void mark(Node n) {
    if (n instanceof Node.Ref r) {
      if (program.containsKey(r.name()) && reached.add(r.name()))
        mark(program.get(r.name()));
    } else if (n instanceof Node.Call c)
      c.args().forEach(this::mark);
    else if (n instanceof Node.Arr a)
      a.items().forEach(this::mark);
    else if (n instanceof Node.Obj o)
      o.entries().values().forEach(this::mark);
    else if (n instanceof Node.Unary u)
      mark(u.value());
    else if (n instanceof Node.Binary b) {
      mark(b.left());
      mark(b.right());
    } else if (n instanceof Node.Ternary t) {
      mark(t.test());
      mark(t.yes());
      mark(t.no());
    } else if (n instanceof Node.Member m) {
      mark(m.target());
      mark(m.key());
    }
  }

  private JsonNode orNull(Node node) {
    JsonNode v = value(node);
    return v == null ? NullNode.instance : v;
  }

  // Java null means "leave it out". NullNode means the value is null.
  private JsonNode value(Node node) {
    if (node instanceof Node.Literal l) {
      if (l.value() instanceof Double d)
        return Ops.num(d);
      return json.valueToTree(l.value());
    }
    if (node instanceof Node.Ref r) {
      if (r.name().startsWith("$")) {
        return state.computeIfAbsent(r.name(), k -> NullNode.instance);
      }
      if (!program.containsKey(r.name()) || path.contains(r.name())) {
        unresolved.add(r.name());
        return null;
      }
      String previous = statement;
      statement = r.name();
      path.add(r.name());
      Node body = program.get(r.name());
      JsonNode result = isTool(body) ? query((Node.Call) body) : value(body);
      if (result != null)
        named.put(r.name(), result);
      path.remove(r.name());
      statement = previous;
      return result;
    }
    if (node instanceof Node.Arr a) {
      ArrayNode out = json.createArrayNode();
      for (Node item : a.items()) {
        if (inlineTool(item))
          continue;
        JsonNode v = value(item);
        if (v != null)
          out.add(v);
      }
      return out;
    }
    if (node instanceof Node.Obj o) {
      ObjectNode out = json.createObjectNode();
      o.entries().forEach((k, n) -> {
        JsonNode v = value(n);
        if (v != null)
          out.set(k, v);
      });
      return out;
    }
    if (node instanceof Node.Unary u) {
      JsonNode v = orNull(u.value());
      return u.op().equals("!") ? BooleanNode.valueOf(!Ops.truthy(v)) : Ops.num(-Ops.number(v));
    }
    if (node instanceof Node.Binary b) {
      JsonNode left = orNull(b.left());
      if (b.op().equals("&&"))
        return Ops.truthy(left) ? orNull(b.right()) : left;
      if (b.op().equals("||"))
        return Ops.truthy(left) ? left : orNull(b.right());
      return Ops.apply(b.op(), left, orNull(b.right()));
    }
    if (node instanceof Node.Ternary t) {
      return value(Ops.truthy(orNull(t.test())) ? t.yes() : t.no());
    }
    if (node instanceof Node.Member m)
      return Ops.member(orNull(m.target()), orNull(m.key()));
    if (node instanceof Node.Call c)
      return component(c);
    return null;
  }

  private JsonNode component(Node.Call call) {
    String called = call.name();
    if (called.startsWith("@") && Functions.has(called.substring(1)))
      return function(call);
    if (called.equals("Query") || called.equals("Mutation"))
      return NullNode.instance; // inline, these are null. Only a statement carries data.
    if (called.startsWith("@") || called.equals("Action"))
      return action(call);
    if (!schema.get("properties").has(called)) {
      error("unknown-component", statement);
      return null;
    }
    return build(call);
  }

  // Turns Name(args) into {type, props}, or null when a required prop is
  // unusable.
  private JsonNode build(Node.Call call) {
    JsonNode def = schema.get("$defs").get(call.name());
    Iterator<String> names = def.get("properties").fieldNames();
    boolean bindable = call.name().equals("Input") || call.name().equals("Select");
    List<JsonNode> values = new ArrayList<>();
    Map<String, JsonNode> bound = new LinkedHashMap<>();
    for (Node arg : call.args()) {
      String name = names.hasNext() ? names.next() : "";
      if (bindable && name.equals("value") && arg instanceof Node.Ref r && r.name().startsWith("$")) {
        state.putIfAbsent(r.name(), NullNode.instance);
        bound.put(name, json.createObjectNode().put("$binding", r.name()));
        values.add(null);
      } else if (inlineTool(arg)) {
        values.add(null);
      } else {
        values.add(value(arg));
      }
    }
    ObjectNode props = check(def, values, false);
    if (props == null)
      return null;
    bound.forEach(props::set);
    ObjectNode out = json.createObjectNode().put("type", call.name());
    out.set("props", props);
    return out;
  }

  // @Name(args): work out the arguments, check them if the library describes the
  // function, then compute.
  private JsonNode function(Node.Call call) {
    String name = call.name().substring(1);
    List<JsonNode> raw = new ArrayList<>();
    for (Node arg : call.args())
      raw.add(value(arg));
    JsonNode params = schema.path("functions").path(name).path("params");
    List<JsonNode> args = new ArrayList<>();
    if (params.has("properties")) {
      ObjectNode accepted = check(params, raw, true);
      if (accepted == null)
        return NullNode.instance;
      params.get("properties").fieldNames().forEachRemaining(
          p -> args.add(accepted.has(p) ? accepted.get(p) : NullNode.instance));
    } else {
      raw.forEach(v -> args.add(v == null ? NullNode.instance : v));
    }
    return Functions.call(name, args);
  }

  // Lines values up with a schema's props in order. Records problems and returns
  // the
  // accepted values by prop name, or null when a required prop failed and the
  // call is dropped.
  // A null given to a function is normal (a variable that is not set yet), so
  // only components report it.
  private ObjectNode check(JsonNode def, List<JsonNode> values, boolean function) {
    JsonNode propDefs = def.get("properties");
    List<String> names = new ArrayList<>();
    propDefs.fieldNames().forEachRemaining(names::add);
    Set<String> required = new HashSet<>();
    def.path("required").forEach(r -> required.add(r.asText()));
    ObjectNode accepted = json.createObjectNode();
    if (values.size() > names.size())
      error("excess-args", statement);
    for (int i = 0; i < Math.min(values.size(), names.size()); i++) {
      String name = names.get(i);
      JsonNode v = values.get(i);
      if (v == null)
        continue; // written but not resolved yet, so it is listed under "unresolved"
      if (v.isNull()) {
        if (required.contains(name) && !function)
          error("null-required", statement);
        continue;
      }
      JsonNode fixed = fit(v, propDefs.get(name));
      if (fixed != null)
        accepted.set(name, fixed);
    }
    boolean dropped = false;
    for (String name : required) {
      if (accepted.has(name))
        continue;
      boolean written = names.indexOf(name) < values.size();
      if (!written && complete)
        error("missing-required", statement);
      dropped = true;
    }
    return dropped ? null : accepted;
  }

  // Does v match the prop's type? Returns it (list items cleaned up) or null
  // after recording type-mismatch.
  private JsonNode fit(JsonNode v, JsonNode type) {
    String kind = type.path("type").asText("");
    boolean ok = switch (kind) {
      case "string" -> v.isTextual();
      case "number" -> v.isNumber();
      case "boolean" -> v.isBoolean();
      case "array" -> v.isArray();
      case "object" -> v.isObject();
      default -> true; // actions and other references are not checked here
    };
    if (ok && complete && type.has("enum")) { // half-typed text could look wrong
      ok = false;
      for (JsonNode allowed : type.get("enum"))
        if (allowed.equals(v))
          ok = true;
    }
    if (!ok) {
      error("type-mismatch", statement);
      return null;
    }
    JsonNode items = type.path("items");
    if (!kind.equals("array") || !(items.has("anyOf") || items.has("$ref")))
      return v;
    ArrayNode kept = json.createArrayNode();
    for (JsonNode item : v) {
      if (item.isNull() || (item.isObject() && item.has("type") && item.has("props")))
        kept.add(item);
      else
        error("type-mismatch", statement); // a list of components holds only components
    }
    return kept;
  }

  // Query("tool", args, defaults): until a real tool answers, its value is the
  // defaults.
  private JsonNode query(Node.Call call) {
    return call.args().size() > 2 ? orNull(call.args().get(2)) : NullNode.instance;
  }

  private static boolean isTool(Node n) {
    return n instanceof Node.Call c && (c.name().equals("Query") || c.name().equals("Mutation"));
  }

  // A Query/Mutation as a direct argument or list item is an error and gives
  // nothing.
  private boolean inlineTool(Node n) {
    if (!isTool(n))
      return false;
    error("inline-reserved", statement);
    return true;
  }

  private static final Set<String> ACTIONS = Set.of("Set", "Reset", "Run", "ToAssistant", "OpenUrl");
  // Built-ins from the spec that are not written yet.
  private static final Set<String> RESERVED = Set.of("First", "Last", "Sum", "Avg", "Min", "Max",
      "Round", "Abs", "Floor", "Ceil", "Each");

  // Every action turns into {"actions": [ {action, args} ]}.
  private JsonNode action(Node.Call call) {
    if (call.name().equals("Action")) {
      ArrayNode all = json.createArrayNode();
      if (!call.args().isEmpty() && call.args().get(0) instanceof Node.Arr list) {
        for (Node item : list.items()) {
          JsonNode one = value(item);
          if (one != null && one.has("actions"))
            all.addAll((ArrayNode) one.get("actions"));
        }
      }
      return json.createObjectNode().set("actions", all);
    }
    String name = call.name().substring(1);
    if (RESERVED.contains(name))
      return null;
    if (!ACTIONS.contains(name) && !schema.path("actions").has(name)) {
      error("unknown-function", statement);
      return NullNode.instance;
    }

    ArrayNode args = json.createArrayNode();
    for (int i = 0; i < call.args().size(); i++) {
      Node arg = call.args().get(i);
      boolean target = name.equals("Run") || name.equals("Reset") || (name.equals("Set") && i == 0);
      if (target && arg instanceof Node.Ref r)
        args.add(r.name());
      else
        args.add(orNull(arg));
    }
    ObjectNode one = json.createObjectNode().put("action", name);
    one.set("args", args);
    return json.createObjectNode().set("actions", json.createArrayNode().add(one));
  }

  private static boolean unclosed(String s) {
    int depth = 0;
    char quote = 0;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (quote != 0) {
        if (c == '\\')
          i++;
        else if (c == quote)
          quote = 0;
      } else if (c == '#' || s.startsWith("//", i)) {
        while (i + 1 < s.length() && s.charAt(i + 1) != '\n')
          i++;
      } else if (c == '"' || c == '\'')
        quote = c;
      else if ("([{".indexOf(c) >= 0)
        depth++;
      else if (")]}".indexOf(c) >= 0)
        depth--;
    }
    return quote != 0 || depth > 0;
  }
}
