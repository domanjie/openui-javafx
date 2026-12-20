package openui.lang;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import java.util.*;
import java.util.function.Consumer;

/**
 * The running program's memory: the AI's text so far, the variables buttons
 * have changed, the text typed into form fields, and the messages sent out.
 **/
public final class Session {
  private final JsonNode library;
  private final Map<String, JsonNode> changed = new LinkedHashMap<>();
  // Typed text in inputs that have no $variable. Key is the form name, "" for
  // page level.
  private final Map<String, ObjectNode> fields = new LinkedHashMap<>();
  private final List<JsonNode> events = new ArrayList<>();
  private Consumer<JsonNode> appRequestListener = e -> {
  };
  private String source = "";
  private ObjectNode result;
  private Runnable changeListener = () -> {
  };

  public Session(JsonNode library) {
    this.library = library;
    evaluate();
  }

  /**
   * Starts a fresh screen: forgets the text, the changed variables and the
   * events.
   */
  public void restart() {
    changed.clear();
    events.clear();
    fields.clear();
    setSource("");
  }

  /**
   * Called when an action asks the surrounding app to do something, such as
   * sending a message to the AI or opening a link.
   */
  public void onAppRequest(Consumer<JsonNode> listener) {
    this.appRequestListener = listener;
  }

  public List<JsonNode> events() {
    return events;
  }

  public JsonNode tree() {
    return result.get("root");
  }

  public JsonNode state() {
    return result.get("state");
  }

  private void evaluate() {
    result = Evaluator.evaluate(source, library, changed);
  }

  /**
   * Called after the text or any variable changes. The only signal that the
   * screen is out of date.
   **/
  public void onChange(Runnable listener) {
    this.changeListener = listener;
  }

  public void setSource(String source) {
    this.source = source;
    evaluate();
    changeListener.run();
  }

  /**
   * Clicks the Button written as statement `id`. Used by the click-script tests.
   */
  public void clickButton(String id) {
    JsonNode button = statement(id);
    run(button.path("props").path("action"), formAround(tree(), button, ""));
  }

  /**
   * Types into the Input written as statement `id`. Used by the click-script
   * tests.
   */
  public void typeInto(String id, String text) {
    JsonNode input = statement(id);
    String variable = input.path("props").path("value").path("$binding").asText(null);
    if (variable != null) {
      type(variable, text);
      return;
    }
    typeField(formAround(tree(), input, ""), input.path("props").path("name").asText(), text);
  }

  /** The user typed text into a box tied to this $variable. */
  public void type(String variable, String text) {
    changed.put(variable, TextNode.valueOf(text));
    evaluate();
    changeListener.run();
  }

  /**
   * The user typed into a field that has no $variable. form is the Form it is in
   * "" at page level. Nothing on screen depends on this text, so no redraw.
   */
  /**
   * The user typed into a field that has no $variable. form is its Form, "" at
   * page level. No redraw.
   */
  public void typeField(String form, String name, String text) {
    typeField(form, name, text, "input");
  }

  public void typeField(String form, String name, String text, String componentType) {
    ObjectNode field = JsonNodeFactory.instance.objectNode();
    field.put("value", text).put("componentType", componentType);
    fieldsOf(form).set(name, field);
  }

  public void run(JsonNode action) {
    run(action, "");
  }

  /**
   * Runs the action list in order. Set and Reset change variables; the others
   * create events for the listener. form is the name of the Form the button is
   * in, or "" if it is not in one.
   **/
  public void run(JsonNode action, String form) {
    runAll(action, form);
    changeListener.run();
  }

  private void runAll(JsonNode action, String form) {
    if (action.isArray()) {
      action.forEach(a -> runAll(a, form));
      return;
    }
    for (JsonNode step : action.path("actions"))
      runStep(step, form);
  }

  private void runStep(JsonNode step, String form) {
    String name = step.path("action").asText();
    JsonNode args = step.path("args");
    switch (name) {
      case "Set" -> {
        changed.put(args.path(0).asText(), args.size() > 1 ? args.get(1) : NullNode.instance);
        evaluate();
      }
      case "Reset" -> {
        args.forEach(a -> changed.remove(a.asText()));
        evaluate();
      }
      case "ToAssistant" -> {
        ObjectNode e = event("continue_conversation", args.path(0).asText());
        if (args.size() > 1)
          e.putObject("params").set("context", args.get(1));
        emit(e, form);
      }
      case "OpenUrl" -> {
        ObjectNode e = event("open_url", "");
        e.putObject("params").set("url", args.path(0));
        emit(e, form);
      }
      case "Run" -> {
      } // queries and mutations come later
      default -> {
        ObjectNode e = event(name, "");
        ObjectNode params = e.putObject("params");
        Iterator<String> keys = library.path("schema").path("actions").path(name)
            .path("params").path("properties").fieldNames();
        for (JsonNode arg : args) {
          if (!keys.hasNext())
            break;
          params.set(keys.next(), arg);
        }
        emit(e, form);
      }
    }
  }

  private ObjectNode event(String type, String message) {
    ObjectNode e = JsonNodeFactory.instance.objectNode();
    e.put("type", type);
    e.put("humanFriendlyMessage", message);
    return e;
  }

  /**
   * formState = the variables now, plus the typed fields of the button's form (or
   * the page's fields).
   */
  private void emit(ObjectNode e, String form) {
    ObjectNode formState = state().deepCopy();
    if (form.isEmpty()) {
      formState.setAll(fieldsOf("").deepCopy());
    } else {
      e.put("formName", form);
      formState.set(form, fieldsOf(form).deepCopy());
    }
    e.set("formState", formState);
    events.add(e);
    appRequestListener.accept(e);
  }

  private ObjectNode fieldsOf(String form) {
    return fields.computeIfAbsent(form, k -> JsonNodeFactory.instance.objectNode());
  }

  private JsonNode statement(String id) {
    JsonNode found = result.path("named").path(id);
    if (found.isMissingNode())
      throw new IllegalArgumentException("no statement named " + id);
    return found;
  }

  /**
   * Name of the Form around target, "" if it is at page level, null if it is not
   * in the tree.
   */
  private static String formAround(JsonNode at, JsonNode target, String form) {
    if (at.equals(target))
      return form;
    if (at.path("type").asText().equals("Form"))
      form = at.path("props").path("name").asText();
    for (JsonNode child : at.isArray() ? at : at.path("props").path("children")) {
      String found = formAround(child, target, form);
      if (found != null)
        return found;
    }
    return null;
  }
}
