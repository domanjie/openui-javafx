package openui.fx;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.animation.*;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import javafx.util.Duration;
import javafx.scene.Node;
import javafx.stage.StageStyle;
import openui.lang.Session;

public class Demo extends Application {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String SAMPLE = """
      $n = 0
      $sel = "a"
      $name = ""
      root = Stack([title, hello, box, shown, count, row])
      title = Text("Click the buttons")
      hello = Text("Hello, " + $name)
      box = Input("name", "Type your name", $name)
      shown = Text($sel == "a" ? "Selected: A" : "Selected: B")
      count = Text("Asked the AI " + $n + " time(s)")
      row = Stack([pick, ask, reset], "row")
      pick = Button("Pick B", @Set($sel, "b"))
      ask = Button("Ask the AI", Action([@Set($n, $n + 1), @ToAssistant("Hello from JavaFX")]))
      reset = Button("Reset", Action([@Reset($n, $sel, $name)]))
      """;

  private final Label status = new Label();
  private Session session;
  private Renderer renderer;
  private ScrollPane page;
  private Timeline replay;
  private Conversation conversation;

  @Override
  public void start(Stage stage) throws Exception {
    JsonNode library = JSON.readTree(getClass().getResourceAsStream("/library.json"));
    session = new Session(library);
    session.onChange(this::refresh);
    var ai = new Ai(library);
    conversation = new Conversation(ai, session, status::setText, this::stopReplay);
    session.onAppRequest(conversation::handleAppRequest);
    renderer = new Renderer(session::run, session::type, session::typeField);

    page = new ScrollPane();
    page.setFitToWidth(true);
    page.getStyleClass().add("openui-root");

    TextField prompt = new TextField();
    prompt.setPromptText("Ask for a screen, e.g. compare three phones under ₦300,000");
    HBox.setHgrow(prompt, Priority.ALWAYS);
    Button generate = new Button("Generate");
    Button sample = new Button("Replay sample");
    generate.setOnAction(e -> conversation.start(prompt.getText()));
    prompt.setOnAction(generate.getOnAction());
    sample.setOnAction(e -> replaySample());
    HBox bar = new HBox(8, prompt, generate, sample);
    bar.getStyleClass().add("toolbar");
    generate.getStyleClass().add("primary");
    status.getStyleClass().add("status");

    stage.initStyle(StageStyle.UNDECORATED); // we draw our own title bar
    BorderPane layout = new BorderPane(page);
    layout.setTop(new VBox(new TitleBar(stage, "OpenUI JavaFX"), bar));
    layout.setBottom(status);
    StackPane window = new StackPane(layout, TitleBar.resizeGrip(stage));
    window.getStyleClass().add("window");
    Scene scene = new Scene(window, 1280, 720);
    scene.getStylesheets().add(getClass().getResource("/openui.css").toExternalForm());
    stage.setScene(scene);
    stage.setTitle("OpenUI JavaFX");
    stage.show();
    if (ai.ready())
      status.setText("Type a request above and press Generate.");
    else
      replaySample();
  }

  /**
   * Feeds the built-in example in a few letters at a time, like a stream.
   */
  private void replaySample() {
    stopReplay();
    session.restart();
    int[] length = { 0 };
    replay = new Timeline(new KeyFrame(Duration.millis(20),
        e -> session.setSource(SAMPLE.substring(0, ++length[0]))));
    replay.setCycleCount(SAMPLE.length());
    replay.play();
  }

  private void stopReplay() {
    if (replay != null)
      replay.stop();
  }

  private void refresh() {
    Node screen = renderer.sync(page.getContent(), session.tree(), session.state());
    if (!screen.getStyleClass().contains("screen"))
      screen.getStyleClass().add("screen"); // gives the whole screen its padding
    page.setContent(screen);
  }

  public static void main(String[] args) {
    launch(args);
  }
}
