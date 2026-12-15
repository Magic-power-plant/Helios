package net.vulkanmod.glredirect;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Strict minimal JSON reader for the bundled redirect tables. The service layer cannot rely on a JSON library
 * being visible, and the tables are small, so objects become maps, arrays lists, numbers Long/Double.
 */
final class MiniJson {
    private final String text;
    private int position;

    private MiniJson(String text) {
        this.text = text;
    }

    static Object parse(String text) {
        MiniJson reader = new MiniJson(text);
        Object value = reader.value();
        reader.whitespace();
        if (reader.position != text.length()) throw reader.error("trailing content");
        return value;
    }

    private Object value() {
        whitespace();
        if (position >= text.length()) throw error("unexpected end");
        char c = text.charAt(position);
        return switch (c) {
            case '{' -> object();
            case '[' -> array();
            case '"' -> string();
            case 't' -> literal("true", Boolean.TRUE);
            case 'f' -> literal("false", Boolean.FALSE);
            case 'n' -> literal("null", null);
            default -> number();
        };
    }

    private Map<String, Object> object() {
        Map<String, Object> result = new LinkedHashMap<>();
        position++;
        whitespace();
        if (peek('}')) return result;
        while (true) {
            whitespace();
            if (!peekChar('"')) throw error("object key must be a string");
            String key = string();
            whitespace();
            expect(':');
            if (result.containsKey(key)) throw error("duplicate key " + key);
            result.put(key, value());
            whitespace();
            if (peek('}')) return result;
            expect(',');
        }
    }

    private List<Object> array() {
        List<Object> result = new ArrayList<>();
        position++;
        whitespace();
        if (peek(']')) return result;
        while (true) {
            result.add(value());
            whitespace();
            if (peek(']')) return result;
            expect(',');
        }
    }

    private String string() {
        expect('"');
        StringBuilder builder = new StringBuilder();
        while (true) {
            if (position >= text.length()) throw error("unterminated string");
            char c = text.charAt(position++);
            if (c == '"') return builder.toString();
            if (c < 0x20) throw error("control character in string");
            if (c != '\\') {
                builder.append(c);
                continue;
            }
            if (position >= text.length()) throw error("unterminated escape");
            char escape = text.charAt(position++);
            switch (escape) {
                case '"', '\\', '/' -> builder.append(escape);
                case 'b' -> builder.append('\b');
                case 'f' -> builder.append('\f');
                case 'n' -> builder.append('\n');
                case 'r' -> builder.append('\r');
                case 't' -> builder.append('\t');
                case 'u' -> {
                    if (position + 4 > text.length()) throw error("short unicode escape");
                    builder.append((char) Integer.parseInt(text.substring(position, position + 4), 16));
                    position += 4;
                }
                default -> throw error("invalid escape \\" + escape);
            }
        }
    }

    private Object number() {
        int start = position;
        if (peekChar('-')) position++;
        while (position < text.length() && "0123456789.eE+-".indexOf(text.charAt(position)) >= 0) position++;
        String token = text.substring(start, position);
        if (token.isEmpty() || token.equals("-")) throw error("unexpected character");
        try {
            if (token.contains(".") || token.contains("e") || token.contains("E")) return Double.parseDouble(token);
            return Long.parseLong(token);
        } catch (NumberFormatException e) {
            throw error("invalid number " + token);
        }
    }

    private Object literal(String word, Object value) {
        if (!text.startsWith(word, position)) throw error("invalid literal");
        position += word.length();
        return value;
    }

    private void whitespace() {
        while (position < text.length() && Character.isWhitespace(text.charAt(position))) position++;
    }

    private boolean peekChar(char c) {
        return position < text.length() && text.charAt(position) == c;
    }

    private boolean peek(char c) {
        if (!peekChar(c)) return false;
        position++;
        return true;
    }

    private void expect(char c) {
        if (!peek(c)) throw error("expected '" + c + "'");
    }

    private IllegalArgumentException error(String message) {
        return new IllegalArgumentException("JSON " + message + " at offset " + position);
    }
}
