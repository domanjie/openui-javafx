package openui.fx;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.util.Iterator;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.List;

/**
 * Talks to OpenUI Cloud: sends the conversation and streams back the AI's
 * OpenUI Lang.
 */
final class Ai {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String URL = "https://api.thesys.dev/v1/chat/completions";
  private final HttpClient http = HttpClient.newHttpClient();
  private final String key = System.getenv("THESYS_API_KEY");
  private final String model = System.getenv().getOrDefault("OPENUI_MODEL", "google/gemini-3.6-flash-free");
  private final String system;
  // The gateway rejects any library key outside this list, "version" for example.
  private static final List<String> LIBRARY_KEYS = List.of("id", "root", "schema", "functions", "actions");

  /** The gateway builds its real instructions from the library we send here. */
  Ai(JsonNode library) {
    ObjectNode chatLibrary = JSON.createObjectNode();
    for (String key : LIBRARY_KEYS)
      if (library.has(key))
        chatLibrary.set(key, library.get(key));
    ObjectNode wrapper = JSON.createObjectNode();
    wrapper.set("chatLibrary", chatLibrary);
    system = "]]>openui:config\n" + wrapper;
  }

  boolean ready() {
    return key != null && !key.isBlank();
  }

  /**
   * Sends the conversation. After each piece arrives, calls onText with all the
   * text so far. Blocks until done.
   */
  String stream(ArrayNode conversation, Consumer<String> onText) throws Exception {
    ObjectNode body = JSON.createObjectNode();
    body.put("model", model);
    body.put("stream", true);
    ArrayNode messages = body.putArray("messages");
    messages.addObject().put("role", "system").put("content", system);
    messages.addAll(conversation);

    HttpRequest request = HttpRequest.newBuilder(URI.create(URL))
        .header("Authorization", "Bearer " + key)
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
        .build();
    HttpResponse<Stream<String>> response = http.send(request, HttpResponse.BodyHandlers.ofLines());
    if (response.statusCode() != 200)
      throw new IllegalStateException("status " + response.statusCode() + " "
          + response.body().collect(Collectors.joining()));

    StringBuilder text = new StringBuilder();
    Iterator<String> lines = response.body().iterator();
    while (lines.hasNext()) {
      String line = lines.next();
      if (!line.startsWith("data:"))
        continue;
      String data = line.substring(5).trim();
      if (data.equals("[DONE]"))
        break;
      String piece = JSON.readTree(data).path("choices").path(0).path("delta").path("content").asText("");
      if (!piece.isEmpty()) {
        text.append(piece);
        onText.accept(text.toString());
      }
    }
    return text.toString();
  }

  /**
   * AI answers sometimes arrive inside a ``` code fence. The reader only wants
   * the code.
   */
  static String withoutFences(String text) {
    return text.lines().filter(line -> !line.stripLeading().startsWith("```"))
        .collect(Collectors.joining("\n"));
  }
}
