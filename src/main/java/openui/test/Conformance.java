package openui.test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;
import openui.lang.Evaluator;

public class Conformance {
  public static void main(String[] args) throws Exception {
    Path dir = Path.of(args[0]);
    ObjectMapper json = new ObjectMapper();
    JsonNode library = json.readTree(dir.resolve("library.json").toFile());
    List<Path> cases;
    try (var walk = Files.walk(dir, 2)) {
      cases = walk.filter(p -> Files.isDirectory(p)
          && dir.relativize(p).getNameCount() == 2).sorted().toList();
    }
    int passed = 0;
    for (Path c : cases) {
      String name = dir.relativize(c).toString();
      Path expected = c.resolve("expected.json");
      if (!Files.exists(expected) || Files.exists(c.resolve("patch.oui"))) {
        System.out.println("SKIP " + name);
        continue;
      }
      try {
        String source;
        if (Files.exists(c.resolve("chunks.json"))) {
          JsonNode chunks = json.readTree(c.resolve("chunks.json").toFile());
          if (chunks.has("chunks"))
            chunks = chunks.get("chunks");
          StringBuilder b = new StringBuilder();
          chunks.forEach(x -> b.append(x.asText()));
          source = b.toString();
        } else {
          source = Files.readString(c.resolve("input.oui"));
        }
        JsonNode want = json.readTree(expected.toFile());
        JsonNode got = Evaluator.evaluate(source, library);
        List<String> wrong = new ArrayList<>();
        want.fieldNames().forEachRemaining(k -> {
          if (!k.equals("errorObjects") && !same(k, want.get(k), got.get(k)))
            wrong.add(k);
        });
        if (wrong.isEmpty())
          passed++;
        else
          System.out.println("FAIL " + name + " " + wrong);
      } catch (Exception e) {
        System.out.println("CRASH " + name + " " + e);
      }
    }
    System.out.println("Passed " + passed + " of " + cases.size());
  }

  private static boolean same(String key, JsonNode want, JsonNode got) {
    if (got == null)
      return false;
    if (key.equals("unresolved") || key.equals("orphans")) {
      Set<JsonNode> a = new HashSet<>(), b = new HashSet<>();
      want.forEach(a::add);
      got.forEach(b::add);
      return a.equals(b);
    }
    if (key.equals("errors")) {
      List<JsonNode> left = new ArrayList<>();
      got.forEach(left::add);
      if (want.size() != left.size())
        return false;
      for (JsonNode w : want) {
        JsonNode match = left.stream().filter(g -> g.get("code").equals(w.get("code"))
            && (!w.has("statementId") || w.get("statementId").equals(g.get("statementId"))))
            .findFirst().orElse(null);
        if (match == null)
          return false;
        left.remove(match);
      }
      return true;
    }
    return want.equals(got);
  }
}
