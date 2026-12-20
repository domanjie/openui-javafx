package openui.test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;
import openui.lang.Session;

/**
 * Replays each interactions.json against a Session and compares events and
 * state.
 */
public class Interactions {
  public static void main(String[] args) throws Exception {
    Path dir = Path.of(args[0]);
    ObjectMapper json = new ObjectMapper();
    JsonNode library = json.readTree(dir.resolve("library.json").toFile());
    List<Path> cases;
    try (var walk = Files.walk(dir, 2)) {
      cases = walk.filter(p -> Files.isDirectory(p) && dir.relativize(p).getNameCount() == 2
          && Files.exists(p.resolve("interactions.json"))).sorted().toList();
    }
    int passed = 0, skipped = 0;
    for (Path c : cases) {
      String name = dir.relativize(c).toString();
      JsonNode script = json.readTree(c.resolve("interactions.json").toFile());
      if (usesTools(script)) {
        System.out.println("SKIP " + name + " (needs tools)");
        skipped++;
        continue;
      }
      try {
        Session session = new Session(library);
        session.setSource(Files.readString(c.resolve("input.oui")));
        for (JsonNode step : script.get("interactions")) {
          if (step.has("click"))
            session.clickButton(step.get("click").asText());
          else
            session.typeInto(step.get("type").get(0).asText(), step.get("type").get(1).asText());
        }
        List<String> wrong = check(script.get("expected"), session);
        if (wrong.isEmpty())
          passed++;
        else
          System.out.println("FAIL " + name + " " + wrong);
      } catch (Exception e) {
        System.out.println("CRASH " + name + " " + e);
      }
    }
    System.out.println("Passed " + passed + " of " + cases.size() + " (" + skipped + " skipped)");
  }

  private static boolean usesTools(JsonNode script) {
    for (JsonNode step : script.get("interactions"))
      if (step.has("tool"))
        return true;
    return script.get("expected").has("toolCalls");
  }

  private static List<String> check(JsonNode want, Session session) {
    List<String> wrong = new ArrayList<>();
    if (want.has("events")) {
      JsonNode wantEvents = want.get("events");
      List<JsonNode> got = session.events();
      if (got.size() != wantEvents.size()) {
        wrong.add("events: got " + got.size() + ", expected " + wantEvents.size());
      } else {
        for (int i = 0; i < got.size(); i++) {
          Iterator<String> keys = wantEvents.get(i).fieldNames();
          while (keys.hasNext()) {
            String key = keys.next();
            JsonNode w = wantEvents.get(i).get(key);
            JsonNode g = got.get(i).path(key);
            // "formName": null means the key is absent or null.
            boolean ok = w.isNull() ? g.isMissingNode() || g.isNull() : w.equals(g);
            if (!ok)
              wrong.add("events[" + i + "]." + key);
          }
        }
      }
    }
    if (want.has("state")) {
      want.get("state").fields().forEachRemaining(entry -> {
        if (!entry.getValue().equals(session.state().get(entry.getKey())))
          wrong.add("state " + entry.getKey());
      });
    }
    return wrong;
  }
}
