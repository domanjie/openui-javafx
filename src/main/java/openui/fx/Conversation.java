package openui.fx;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.util.function.Consumer;
import javafx.application.Platform;
import openui.lang.Session;

/**
 * The chat with the AI: remembers what was said, sends messages and streams
 * each answer onto the screen.
 */
final class Conversation {
  private final ArrayNode history = new ObjectMapper().createArrayNode();
  private final Ai ai;
  private final Session session;
  private final Consumer<String> status;
  private final Runnable beforeAsk;

  /**
   * status shows messages to the user. beforeAsk runs just before each question,
   * to stop anything else drawing.
   */
  Conversation(Ai ai, Session session, Consumer<String> status, Runnable beforeAsk) {
    this.ai = ai;
    this.session = session;
    this.status = status;
    this.beforeAsk = beforeAsk;
  }

  /** A brand new question typed by the user. Forgets the earlier conversation. */
  void start(String question) {
    history.removeAll();
    ask(question);
  }

  /**
   * The screen asked the app to do something. Only "continue the conversation" is
   * handled: it goes back to the AI with the form values.
   */
  void handleAppRequest(JsonNode request) {
    if (!request.path("type").asText().equals("continue_conversation"))
      return;
    String text = request.path("humanFriendlyMessage").asText();
    JsonNode context = request.path("params").path("context");
    if (!context.isMissingNode())
      text += "\n\nContext: " + context;
    if (request.path("formState").size() > 0)
      text += "\n\nCurrent values: " + request.path("formState");
    ask(text);
  }

  /**
   * Sends a message on a background thread and streams the AI's answer onto the
   * screen.
   */
  private void ask(String message) {
    if (message.isBlank())
      return;
    if (!ai.ready()) {
      status.accept("Set the THESYS_API_KEY environment variable to use the live AI.");
      return;
    }
    beforeAsk.run();
    history.addObject().put("role", "user").put("content", message);
    session.restart();
    status.accept("Waiting for the AI...");
    Thread worker = new Thread(() -> {
      try {
        String reply = ai.stream(history,
            text -> Platform.runLater(() -> session.setSource(Ai.withoutFences(text))));
        Platform.runLater(() -> {
          history.addObject().put("role", "assistant").put("content", reply);
          status.accept("");
        });
      } catch (Exception ex) {
        Platform.runLater(() -> status.accept("AI request failed: " + ex.getMessage()));
      }
    });
    worker.setDaemon(true);
    worker.start();
  }
}
