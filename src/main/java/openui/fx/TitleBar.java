package openui.fx;

import java.util.List;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.*;
import javafx.stage.Screen;
import javafx.stage.Stage;

/**
 * Our own title bar, since the window has no system one: a title you can drag,
 * plus minimize, maximize and close.
 */
final class TitleBar extends HBox {
  private final Stage stage;
  private double[] normalBounds; // x, y, width, height before maximizing. null when not maximized.
  private double grabX, grabY;

  TitleBar(Stage stage, String title) {
    this.stage = stage;
    getStyleClass().add("title-bar");
    Label name = new Label(title);
    name.getStyleClass().add("title-text");
    Region spacer = new Region();
    HBox.setHgrow(spacer, Priority.ALWAYS);
    getChildren().addAll(name, spacer,
        button("–", "minimize", () -> stage.setIconified(true)),
        button("□", "maximize", this::toggleMaximize),
        button("×", "close", stage::close));
    // Only the title and the empty space move the window, so the buttons stay
    // clickable.
    for (Node handle : List.of(name, spacer))
      makeDragHandle(handle);
  }

  private void makeDragHandle(Node handle) {
    handle.setOnMousePressed(e -> {
      grabX = e.getScreenX() - stage.getX();
      grabY = e.getScreenY() - stage.getY();
    });
    handle.setOnMouseDragged(e -> {
      if (normalBounds != null)
        return; // a maximized window stays put
      stage.setX(e.getScreenX() - grabX);
      stage.setY(e.getScreenY() - grabY);
    });
    handle.setOnMouseClicked(e -> {
      if (e.getClickCount() == 2)
        toggleMaximize();
    });
  }

  private static Button button(String glyph, String style, Runnable action) {
    Button button = new Button(glyph);
    button.getStyleClass().addAll("title-button", style);
    button.setFocusTraversable(false);
    button.setOnAction(e -> action.run());
    return button;
  }

  private void toggleMaximize() {
    if (normalBounds != null) { // restore
      stage.setX(normalBounds[0]);
      stage.setY(normalBounds[1]);
      stage.setWidth(normalBounds[2]);
      stage.setHeight(normalBounds[3]);
      normalBounds = null;
      return;
    }
    normalBounds = new double[] { stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight() };
    Rectangle2D area = Screen.getPrimary().getVisualBounds(); // the screen minus the taskbar
    stage.setX(area.getMinX());
    stage.setY(area.getMinY());
    stage.setWidth(area.getWidth());
    stage.setHeight(area.getHeight());
  }

  /**
   * A small corner handle for resizing, since the window has no system border.
   */
  static Region resizeGrip(Stage stage) {
    Region grip = new Region();
    grip.setPrefSize(16, 16);
    grip.setMaxSize(16, 16);
    grip.setCursor(Cursor.SE_RESIZE);
    StackPane.setAlignment(grip, Pos.BOTTOM_RIGHT);
    grip.setOnMouseDragged(e -> {
      stage.setWidth(Math.max(520, e.getScreenX() - stage.getX()));
      stage.setHeight(Math.max(380, e.getScreenY() - stage.getY()));
    });
    return grip;
  }
}
