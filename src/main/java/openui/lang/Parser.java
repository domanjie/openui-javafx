package openui.lang;

import java.util.*;
import openui.lang.Lexer.Token;
import openui.lang.Lexer.Type;

public final class Parser {
  private static final Map<String, Integer> LEVEL = Map.ofEntries(
      Map.entry("||", 1), Map.entry("&&", 2), Map.entry("==", 3), Map.entry("!=", 3),
      Map.entry(">", 4), Map.entry("<", 4), Map.entry(">=", 4), Map.entry("<=", 4),
      Map.entry("+", 5), Map.entry("-", 5), Map.entry("*", 6), Map.entry("/", 6),
      Map.entry("%", 6));

  private final List<Token> tokens;
  private int pos;

  private Parser(String source) {
    tokens = Lexer.lex(source);
  }

  /** Statements by name. A broken statement is dropped, a later name wins. */
  public static Map<String, Node> parse(String source) {
    Parser p = new Parser(source);
    Map<String, Node> out = new LinkedHashMap<>();
    while (p.peek().type() != Type.EOF) {
      Token t = p.next();
      if ((t.type() == Type.NAME || t.type() == Type.STATE) && p.accept("=")) {
        try {
          out.put(t.text(), p.expression());
        } catch (IllegalStateException broken) {
          /* drop it */ }
      }
      if (t.type() != Type.NEWLINE) {
        while (p.peek().type() != Type.NEWLINE && p.peek().type() != Type.EOF)
          p.next();
      }
    }
    return out;
  }

  private Token peek() {
    return tokens.get(pos);
  }

  private Token next() {
    Token t = tokens.get(pos);
    if (t.type() != Type.EOF)
      pos++;
    return t;
  }

  private boolean is(String symbol) {
    return peek().type() == Type.SYMBOL && peek().text().equals(symbol);
  }

  private boolean accept(String symbol) {
    if (!is(symbol))
      return false;
    pos++;
    return true;
  }

  private void newlines() {
    while (peek().type() == Type.NEWLINE)
      pos++;
  }

  private Node expression() {
    Node test = binary(1);
    int mark = pos;
    newlines();
    if (!accept("?")) {
      pos = mark;
      return test;
    }
    newlines();
    Node yes = expression();
    newlines();
    if (!accept(":"))
      throw new IllegalStateException("missing :");
    newlines();
    return new Node.Ternary(test, yes, expression());
  }

  private Node binary(int min) {
    Node left = unary();
    while (peek().type() == Type.SYMBOL && LEVEL.getOrDefault(peek().text(), 0) >= min) {
      String op = next().text();
      left = new Node.Binary(op, left, binary(LEVEL.get(op) + 1));
    }
    return left;
  }

  private Node unary() {
    if (is("!") || is("-"))
      return new Node.Unary(next().text(), unary());
    Node node = primary();
    while (true) {
      if (accept(".")) {
        node = new Node.Member(node, new Node.Literal(next().text()));
      } else if (accept("[")) {
        node = new Node.Member(node, expression());
        accept("]");
      } else
        return node;
    }
  }

  private Node primary() {
    if (peek().type() == Type.NEWLINE)
      throw new IllegalStateException("line ended early");
    Token t = next();
    switch (t.type()) {
      case STRING:
        return new Node.Literal(t.text());
      case NUMBER:
        return new Node.Literal(Double.parseDouble(t.text()));
      case STATE:
        return new Node.Ref(t.text());
      case NAME, AT:
        if (t.text().equals("true"))
          return new Node.Literal(true);
        if (t.text().equals("false"))
          return new Node.Literal(false);
        if (t.text().equals("null"))
          return new Node.Literal(null);
        boolean callable = t.type() == Type.AT || Character.isUpperCase(t.text().charAt(0));
        if (callable && accept("("))
          return new Node.Call(t.text(), list(")"));
        return new Node.Ref(t.text());
      case SYMBOL:
        if (t.text().equals("["))
          return new Node.Arr(list("]"));
        if (t.text().equals("{"))
          return object();
        if (t.text().equals("(")) {
          Node inner = expression();
          accept(")");
          return inner;
        }
        break;
      default:
    }
    throw new IllegalStateException("unexpected " + t.text());
  }

  // End of input closes any open bracket.
  private List<Node> list(String close) {
    List<Node> items = new ArrayList<>();
    while (peek().type() != Type.EOF && !accept(close)) {
      if (!accept(","))
        items.add(expression());
    }
    return items;
  }

  private Node object() {
    Map<String, Node> entries = new LinkedHashMap<>();
    while (peek().type() != Type.EOF && !accept("}")) {
      if (accept(","))
        continue;
      String key = next().text().replace("$", "");
      if (!accept(":"))
        throw new IllegalStateException("missing :");
      entries.put(key, expression());
    }
    return new Node.Obj(entries);
  }
}
