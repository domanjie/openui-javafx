package openui.lang;

import java.util.*;

public interface Node {
    record Literal(Object value) implements Node {}
    record Ref(String name) implements Node {}
    record Call(String name, List<Node> args) implements Node {}
    record Arr(List<Node> items) implements Node {}
    record Obj(Map<String, Node> entries) implements Node {}
    record Unary(String op, Node value) implements Node {}
    record Binary(String op, Node left, Node right) implements Node {}
    record Ternary(Node test, Node yes, Node no) implements Node {}
    record Member(Node target, Node key) implements Node {}
}
