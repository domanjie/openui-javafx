package openui.fx;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import javafx.beans.property.SimpleStringProperty;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.text.Text;

public final class Renderer {
  /**
   * Called when the user types in a box that has no $variable: its Form ("" at
   * page level), its name and the text.
   */
  public interface FieldTyped {
    void accept(String form, String field, String text, String componentType);
  }

  private final BiConsumer<JsonNode, String> onAction;
  private final BiConsumer<String, String> onType;
  private final FieldTyped onField;

  /**
   * onAction: a button was clicked. Gets its action list and the name of its Form
   * ("" if none).
   * onType: the user typed into a box tied to a $variable. Gets the variable and
   * the text.
   * onField: the user typed into a box with no variable.
   */
  public Renderer(BiConsumer<JsonNode, String> onAction, BiConsumer<String, String> onType, FieldTyped onField) {
    this.onAction = onAction;
    this.onType = onType;
    this.onField = onField;
  }

  /**
   * Updates old to show tree, or returns a new control if old can't be reused.
   * variables fills the input boxes.
   */
  public Node sync(Node old, JsonNode tree, JsonNode variables) {
    return syncNode(old, tree, variables, "");
  }

  // form is the name of the nearest Form around this node, "" if there is none.
  private Node syncNode(Node old, JsonNode spec, JsonNode variables, String form) {
    String key = key(spec);
    if (old != null && key.equals(old.getUserData())) {
      if (spec.equals(old.getProperties().get("spec")) && !key.equals("Input"))
        return old;
      if (update(old, key, spec, variables, form)) {
        old.getProperties().put("spec", spec);
        return old;
      }
    }
    Node fresh = create(spec, key, variables, form);
    fresh.setUserData(key);
    fresh.getProperties().put("spec", spec);
    if (spec.has("type"))
      fresh.getStyleClass().add("openui-" + spec.get("type").asText().toLowerCase());
    return fresh;
  }

  private static String key(JsonNode spec) {
    if (spec.isNull())
      return "null";
    if (spec.isValueNode())
      return "value";
    if (spec.isArray())
      return "list";
    String type = spec.path("type").asText();
    boolean row = spec.path("props").path("direction").asText().equals("row");
    return row && type.equals("Stack") ? "Stack-row" : type;
  }

  private static Label label(String text, String styleClass) {
    Label label = new Label(text);
    label.setWrapText(true);
    label.setMinHeight(Region.USE_PREF_SIZE);
    if (styleClass != null)
      label.getStyleClass().add(styleClass);
    return label;
  }

  private Node create(JsonNode spec, String key, JsonNode variables, String form) {
    JsonNode p = spec.path("props");
    Node node;
    switch (key) {
      case "null" -> {
        return new VBox();
      }
      case "Stack-row" -> node = new HBox();
      case "list", "Stack", "Form" -> node = new VBox();
      case "Card" -> {
        VBox card = new VBox();
        card.getChildren().add(label("", "card-title"));
        node = card;
      }
      case "value", "Text", "Tag" -> {
        Label label = label("", null);
        if (key.equals("Tag"))
          label.setMaxWidth(Region.USE_PREF_SIZE); // a pill, not a full-width bar
        node = label;
      }
      case "Input" -> {
        TextField field = new TextField();
        // Report only what the user typed, not text the renderer set itself.
        field.textProperty().addListener((o, was, now) -> {
          if (now.equals(field.getProperties().get("shown")))
            return;
          Object variable = field.getProperties().get("variable");
          if (variable != null) {
            onType.accept((String) variable, now);
          } else {
            onField.accept((String) field.getProperties().get("form"),
                (String) field.getProperties().get("name"), now, "input");
          }
        });
        node = field;
      }
      case "Select" -> {
        ComboBox<String> combo = new ComboBox<>();
        combo.getSelectionModel().selectedIndexProperty().addListener((o, was, now) -> {
          List<String> values = (List<String>) combo.getProperties().get("values");
          int at = now.intValue();
          if (combo.getProperties().containsKey("quiet") || values == null
              || at < 0 || at >= values.size())
            return;
          Object variable = combo.getProperties().get("variable");
          if (variable != null) {
            onType.accept((String) variable, values.get(at));
          } else {
            onField.accept((String) combo.getProperties().get("form"),
                (String) combo.getProperties().get("name"), values.get(at), "select");
          }
        });
        node = combo;
      }
      case "Metric" -> {
        return new VBox(label(p.path("label").asText(), "metric-label"),
            label(p.path("value").asText(), "metric-value"));
      }
      case "Button" -> {
        JsonNode action = p.path("action");
        Button button = new Button(p.path("label").asText());
        button.getStyleClass().add("variant-" + p.path("variant").asText("secondary"));
        button.setOnAction(e -> onAction.accept(action, form));
        return button;
      }
      case "Table" -> {
        return table(p.path("columns"));
      }
      default -> {
        return label("Unsupported: " + key, null);
      }
    }
    if (node instanceof Pane)
      node.getStyleClass().add("openui-stack");
    update(node, key, spec, variables, form);
    return node;
  }

  @SuppressWarnings("unchecked")
  private boolean update(Node old, String key, JsonNode spec, JsonNode variables, String form) {
    JsonNode p = spec.path("props");
    switch (key) {
      case "value" -> ((Label) old).setText(spec.asText());
      case "list" -> syncChildren((Pane) old, 0, spec, variables, form);
      case "Stack", "Stack-row" -> syncChildren((Pane) old, 0, p.path("children"), variables, form);
      // A Form gives its name to everything inside it.
      case "Form" -> syncChildren((Pane) old, 0, p.path("children"), variables, p.path("name").asText());
      case "Card" -> {
        Pane card = (Pane) old;
        ((Label) card.getChildren().get(0)).setText(p.path("title").asText());
        syncChildren(card, 1, p.path("children"), variables, form);
      }
      case "Text", "Tag" -> {
        Label label = (Label) old;
        label.setText(p.path("text").asText());
        label.getStyleClass().removeIf(c -> c.startsWith("variant-"));
        label.getStyleClass().add("variant-"
            + (key.equals("Tag") ? p.path("color").asText("gray") : p.path("variant").asText("body")));
      }
      case "Input" -> {
        TextField field = (TextField) old;
        field.setPromptText(p.path("placeholder").asText());
        field.getProperties().put("form", form);
        field.getProperties().put("name", p.path("name").asText());
        String variable = p.path("value").path("$binding").asText(null);
        if (variable == null) {
          field.getProperties().remove("variable");
          return true;
        }
        field.getProperties().put("variable", variable);
        String shown = variables.path(variable).asText("");
        field.getProperties().put("shown", shown);
        if (!field.getText().equals(shown))
          field.setText(shown);
      }
      case "Select" -> {
        ComboBox<String> combo = (ComboBox<String>) old;
        combo.setPromptText(p.path("name").asText());
        List<String> labels = new ArrayList<>();
        List<String> values = new ArrayList<>();
        p.path("items").forEach(i -> {
          String value = i.path("props").path("value").asText();
          String label = i.path("props").path("label").asText(value);
          values.add(value);
          labels.add(label.isEmpty() ? value : label);
        });
        combo.getProperties().put("values", values);
        combo.getProperties().put("form", form);
        combo.getProperties().put("name", p.path("name").asText());
        if (!combo.getItems().equals(labels)) {
          combo.getProperties().put("quiet", true); // the renderer changed the list, not the user
          combo.getItems().setAll(labels);
          combo.getProperties().remove("quiet");
        }
        String variable = p.path("value").path("$binding").asText(null);
        if (variable == null) {
          combo.getProperties().remove("variable");
          return true;
        }
        combo.getProperties().put("variable", variable);
        int wanted = values.indexOf(variables.path(variable).asText(""));
        if (wanted != combo.getSelectionModel().getSelectedIndex()) {
          combo.getProperties().put("quiet", true);
          if (wanted < 0)
            combo.getSelectionModel().clearSelection();
          else
            combo.getSelectionModel().select(wanted);
          combo.getProperties().remove("quiet");
        }
      }
      default -> {
        return false;
      } // Button, Table, Metric: just rebuilt
    }
    return true;
  }

  private void syncChildren(Pane box, int offset, JsonNode children, JsonNode variables, String form) {
    var kids = box.getChildren();
    int i = 0;
    for (JsonNode child : children) {
      int at = offset + i++;
      Node old = at < kids.size() ? kids.get(at) : null;
      Node now = syncNode(old, child, variables, form);
      if (old == null)
        kids.add(now);
      else if (now != old)
        kids.set(at, now);
    }
    while (kids.size() > offset + i)
      kids.remove(kids.size() - 1);
  }

  private static Node table(JsonNode columns) {
    TableView<Integer> table = new TableView<>();
    int rows = 0;
    for (JsonNode col : columns) {
      JsonNode data = col.path("props").path("data");
      rows = Math.max(rows, data.size());
      TableColumn<Integer, String> column = new TableColumn<>(col.path("props").path("label").asText());
      column.setCellValueFactory(cell -> new SimpleStringProperty(data.path(cell.getValue()).asText()));
      // Long text wraps inside its cell instead of ending in "...".
      column.setCellFactory(c -> new TableCell<>() {
        private final Text text = new Text();
        {
          text.getStyleClass().add("cell-text");
          text.wrappingWidthProperty().bind(widthProperty().subtract(24));
          setGraphic(text);
        }

        @Override
        protected void updateItem(String item, boolean empty) {
          super.updateItem(item, empty);
          text.setText(empty || item == null ? "" : item);
        }
      });
      table.getColumns().add(column);
    }
    for (int i = 0; i < rows; i++)
      table.getItems().add(i);
    table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
    table.setPrefHeight(Math.min(420, 34 + 38 * rows));
    return table;
  }
}
