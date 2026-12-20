package openui.lang;

import java.util.*;
import java.util.regex.*;

public final class Lexer {
    public enum Type { NAME, STATE, AT, STRING, NUMBER, SYMBOL, NEWLINE, EOF }
    public record Token(Type type, String text) {}

    private static final Pattern NAME = Pattern.compile("[$@]?[a-zA-Z_][a-zA-Z0-9_]*");
    private static final Pattern NUM = Pattern.compile("-?[0-9]+(\\.[0-9]+)?([eE][+-]?[0-9]+)?");
    private static final List<String> PAIRS = List.of("==", "!=", ">=", "<=", "&&", "||");

    public static List<Token> lex(String s) {
        List<Token> out = new ArrayList<>();
        int i = 0, depth = 0;
        Matcher name = NAME.matcher(s), num = NUM.matcher(s);
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '#' || s.startsWith("//", i)) {
                while (i < s.length() && s.charAt(i) != '\n') i++;
            } else if (c == '\n') {
                if (depth == 0) out.add(new Token(Type.NEWLINE, "\n"));
                i++;
            } else if (c == '"' || c == '\'') {
                i = string(s, i, out);
            } else if (name.region(i, s.length()).lookingAt()) {
                Type t = c == '$' ? Type.STATE : c == '@' ? Type.AT : Type.NAME;
                out.add(new Token(t, name.group()));
                i = name.end();
            } else if ((Character.isDigit(c) || c == '-' && !endsValue(out))
                    && num.region(i, s.length()).lookingAt()) {
                out.add(new Token(Type.NUMBER, num.group()));
                i = num.end();
            } else if (i + 1 < s.length() && PAIRS.contains(s.substring(i, i + 2))) {
                out.add(new Token(Type.SYMBOL, s.substring(i, i + 2)));
                i += 2;
            } else {
                if ("([{".indexOf(c) >= 0) depth++;
                if (")]}".indexOf(c) >= 0 && depth > 0) depth--;
                if (c == '&' || c == '|') out.add(new Token(Type.SYMBOL, "" + c + c));
                else if ("=><+-*/%!?:.,()[]{}".indexOf(c) >= 0) out.add(new Token(Type.SYMBOL, "" + c));
                i++;
            }
        }
        out.add(new Token(Type.EOF, ""));
        return out;
    }

    private static boolean endsValue(List<Token> out) {
        if (out.isEmpty()) return false;
        Token t = out.get(out.size() - 1);
        return switch (t.type()) {
            case NAME, STATE, STRING, NUMBER -> true;
            case SYMBOL -> t.text().equals(")") || t.text().equals("]");
            default -> false;
        };
    }

    // An unterminated string simply ends here, which is what streaming needs.
    private static int string(String s, int i, List<Token> out) {
        char quote = s.charAt(i++);
        StringBuilder b = new StringBuilder();
        while (i < s.length() && s.charAt(i) != quote) {
            char c = s.charAt(i++);
            if (c != '\\' || i >= s.length()) { b.append(c); continue; }
            char e = s.charAt(i++);
            if (e == 'n') b.append('\n');
            else if (e == 't') b.append('\t');
            else if (e == '\\' || e == quote) b.append(e);
            else if (e == 'u' && quote == '"' && i + 4 <= s.length()
                    && s.substring(i, i + 4).matches("[0-9a-fA-F]{4}")) {
                b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                i += 4;
            } else b.append('\\').append(e);
        }
        out.add(new Token(Type.STRING, b.toString()));
        return i + 1;
    }
}
