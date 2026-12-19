package net.vulkanmod.shaderpack;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** A dependency-free GLSL preprocessor for shader-pack source text. */
public final class GlslPreprocessor {
    private static final int MAX_INCLUDE_DEPTH = 128;
    private static final int MAX_EXPANSIONS = 1_000_000;
    private static final Pattern INTEGER = Pattern.compile("(?:0[xX][0-9a-fA-F]+|0[bB][01]+|[0-9]+)[uUlL]*");

    private GlslPreprocessor() {
    }

    @FunctionalInterface
    public interface IncludeResolver {
        /** Returns a readable file-system path for the requested include. */
        String resolve(String includingPath, String include, boolean relative) throws IOException;
    }

    /**
     * Preprocesses GLSL source. Initial defines are object-like macros and may be redefined by source.
     * Comments become whitespace; strings and character literals are preserved verbatim.
     */
    public static String preprocess(String source, String path, Map<String, String> defines,
                                    IncludeResolver includeResolver) throws IOException {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(defines, "defines");
        return new Preprocessor(defines, includeResolver).run(source, path);
    }

    private static final class Preprocessor {
        private final Map<String, Macro> macros = new HashMap<>();
        private final IncludeResolver includeResolver;
        private final List<String> versions = new ArrayList<>();
        private final List<String> extensions = new ArrayList<>();

        private Preprocessor(Map<String, String> defines, IncludeResolver includeResolver) {
            this.includeResolver = includeResolver;
            for (Map.Entry<String, String> entry : defines.entrySet()) {
                String name = Objects.requireNonNull(entry.getKey(), "define name");
                if (!isIdentifier(name)) {
                    throw new IllegalArgumentException("Invalid initial define name: " + name);
                }
                String value = Objects.requireNonNull(entry.getValue(), "define value for " + name);
                macros.put(name, new Macro(name, null, tokenize(value.trim())));
            }
        }

        private String run(String source, String path) throws IOException {
            String normalized = source.replace("\r\n", "\n").replace('\r', '\n');
            Deque<String> active = new ArrayDeque<>();
            active.push(pathKey(path));
            String body = processUnit(normalized, path, active);
            StringBuilder result = new StringBuilder();
            for (String version : versions) {
                result.append(version).append('\n');
            }
            for (String extension : extensions) {
                result.append(extension).append('\n');
            }
            return result.append(body).toString();
        }

        private String processUnit(String source, String path, Deque<String> active) throws IOException {
            List<LogicalLine> lines = logicalLines(source);
            LineScanner scanner = new LineScanner(path);
            List<Conditional> conditionals = new ArrayList<>();
            StringBuilder output = new StringBuilder();
            for (int index = 0; index < lines.size(); index++) {
                LogicalLine line = lines.get(index);
                String code = scanner.scan(line.text(), line.number());
                String directive = directiveName(code);
                if (directive == null) {
                    if (isActive(conditionals)) {
                        output.append(expand(code, path, line.number()))
                                .append("\n".repeat(line.physicalLines()));
                    } else {
                        output.append("\n".repeat(line.physicalLines()));
                    }
                    continue;
                }
                String argument = directiveArgument(code, directive);
                boolean branchActive = isActive(conditionals);
                switch (directive) {
                    case "if", "ifdef", "ifndef" -> {
                        boolean condition = false;
                        if (branchActive) {
                            condition = switch (directive) {
                                case "if" -> evaluate(argument, path, line.number());
                                case "ifdef" -> macros.containsKey(requireIdentifier(argument, path, line.number(), "ifdef"));
                                default -> !macros.containsKey(requireIdentifier(argument, path, line.number(), "ifndef"));
                            };
                        }
                        conditionals.add(new Conditional(branchActive, condition, false, path, line.number()));
                    }
                    case "elif" -> {
                        Conditional conditional = requireConditional(conditionals, path, line.number());
                        if (conditional.elseSeen) {
                            throw error(path, line.number(), "#elif after #else");
                        }
                        boolean condition = conditional.parentActive && !conditional.taken
                                ? evaluate(argument, path, line.number()) : false;
                        conditional.active = conditional.parentActive && !conditional.taken && condition;
                        conditional.taken |= condition;
                    }
                    case "else" -> {
                        Conditional conditional = requireConditional(conditionals, path, line.number());
                        requireEmpty(argument, path, line.number(), "else");
                        if (conditional.elseSeen) {
                            throw error(path, line.number(), "duplicate #else");
                        }
                        conditional.active = conditional.parentActive && !conditional.taken;
                        conditional.taken = true;
                        conditional.elseSeen = true;
                    }
                    case "endif" -> {
                        requireConditional(conditionals, path, line.number());
                        requireEmpty(argument, path, line.number(), "endif");
                        conditionals.remove(conditionals.size() - 1);
                    }
                    case "define" -> {
                        if (branchActive) {
                            define(argument, path, line.number());
                        }
                    }
                    case "undef" -> {
                        if (branchActive) {
                            String name = requireIdentifier(argument, path, line.number(), "undef");
                            macros.remove(name);
                        }
                    }
                    case "include" -> {
                        if (branchActive) {
                            String included = include(argument, path, line.number(), active);
                            output.append(included);
                            if (included.isEmpty()) {
                                output.append('\n');
                            } else {
                                if (!included.endsWith("\n")) {
                                    output.append('\n');
                                }
                                output.append("\n".repeat(Math.max(0, line.physicalLines() - 1)));
                            }
                        } else {
                            output.append("\n".repeat(line.physicalLines()));
                        }
                        continue;
                    }
                    case "version" -> {
                        if (branchActive) {
                            if (argument.isBlank()) {
                                throw error(path, line.number(), "#version requires an argument");
                            }
                            versions.add(code.strip());
                        }
                    }
                    case "extension" -> {
                        if (branchActive) {
                            if (argument.isBlank()) {
                                throw error(path, line.number(), "#extension requires an argument");
                            }
                            extensions.add(code.strip());
                        }
                    }
                    default -> {
                        if (branchActive) {
                            output.append(code.stripTrailing()).append("\n".repeat(line.physicalLines()));
                            continue;
                        }
                    }
                }
                output.append("\n".repeat(line.physicalLines()));
            }
            scanner.finish(lines.isEmpty() ? 1 : lines.get(lines.size() - 1).number());
            if (!conditionals.isEmpty()) {
                Conditional conditional = conditionals.get(conditionals.size() - 1);
                throw error(conditional.path, conditional.line, "Unterminated conditional block");
            }
            return output.toString();
        }

        private void define(String argument, String path, int line) throws IOException {
            int offset = skipWhitespace(argument, 0);
            if (offset >= argument.length() || !isIdentifierStart(argument.charAt(offset))) {
                throw error(path, line, "Expected macro name after #define");
            }
            int end = offset + 1;
            while (end < argument.length() && isIdentifierPart(argument.charAt(end))) {
                end++;
            }
            String name = argument.substring(offset, end);
            List<String> parameters = null;
            int bodyStart = end;
            if (end < argument.length() && argument.charAt(end) == '(') {
                parameters = new ArrayList<>();
                int close = argument.indexOf(')', end + 1);
                if (close < 0) {
                    throw error(path, line, "Unterminated parameter list for macro '" + name + "'");
                }
                String parameterText = argument.substring(end + 1, close).trim();
                if (!parameterText.isEmpty()) {
                    for (String parameter : parameterText.split(",", -1)) {
                        String trimmed = parameter.trim();
                        if (!isIdentifier(trimmed)) {
                            throw error(path, line, "Invalid parameter '" + trimmed + "' for macro '" + name + "'");
                        }
                        if (parameters.contains(trimmed)) {
                            throw error(path, line, "Duplicate parameter '" + trimmed + "' for macro '" + name + "'");
                        }
                        parameters.add(trimmed);
                    }
                }
                bodyStart = close + 1;
            }
            List<Token> body = tokenize(argument.substring(bodyStart).trim());
            if (parameters != null) {
                validateMacroBody(body, parameters, name, path, line);
            }
            macros.put(name, new Macro(name, parameters == null ? null : List.copyOf(parameters), body));
        }

        private String include(String argument, String includingPath, int line,
                               Deque<String> active) throws IOException {
            String text = argument.trim();
            boolean relative;
            String include;
            char close;
            if (text.startsWith("\"")) {
                relative = true;
                close = '"';
            } else if (text.startsWith("<")) {
                relative = false;
                close = '>';
            } else {
                throw error(includingPath, line, "Expected #include \"file\" or #include <file>, got: " + text);
            }
            int end = text.indexOf(close, 1);
            if (end < 0) {
                throw error(includingPath, line, "Unterminated #include '" + text + "'");
            }
            include = text.substring(1, end);
            if (include.isEmpty() || !text.substring(end + 1).isBlank()) {
                throw error(includingPath, line, "Invalid #include '" + text + "'");
            }
            if (includeResolver == null) {
                throw error(includingPath, line, "Cannot resolve include '" + include + "': no include resolver");
            }
            if (active.size() > MAX_INCLUDE_DEPTH) {
                throw error(includingPath, line, "Include cycle or excessive recursion while resolving '" + include + "'");
            }
            final String resolved;
            try {
                resolved = includeResolver.resolve(includingPath, include, relative);
            } catch (IOException cause) {
                throw new IOException(includingPath + ":" + line + ": Failed to resolve include '" + include
                        + "': " + cause.getMessage(), cause);
            }
            if (resolved == null || resolved.isBlank()) {
                throw error(includingPath, line, "Include '" + include + "' resolved to an empty path");
            }
            final Path file;
            try {
                file = Path.of(resolved);
            } catch (InvalidPathException cause) {
                throw new IOException(includingPath + ":" + line + ": Include '" + include
                        + "' returned an invalid path: " + resolved, cause);
            }
            String key = pathKey(file.toString());
            final String content;
            try {
                content = Files.readString(file, StandardCharsets.UTF_8);
            } catch (IOException cause) {
                throw new IOException(includingPath + ":" + line + ": Failed to read include '" + include
                        + "' from " + resolved + ": " + cause.getMessage(), cause);
            }
            active.push(key);
            try {
                return processUnit(content.replace("\r\n", "\n").replace('\r', '\n'), resolved, active);
            } finally {
                active.pop();
            }
        }

        private boolean evaluate(String expression, String path, int line) throws IOException {
            if (expression.isBlank()) {
                throw error(path, line, "Expected expression after #if/#elif");
            }
            String expanded = expand(expression, path, line, true);
            return new ExpressionParser(tokenize(expanded), macros, path, line).evaluate() != 0;
        }

        private String expand(String text, String path, int line) throws IOException {
            return expand(text, path, line, false);
        }

        private String expand(String text, String path, int line, boolean expression) throws IOException {
            return new Expander(this, path, line, expression).expand(text);
        }

        private static final class Expander {
            private final Preprocessor owner;
            private final String path;
            private final int line;
            private final boolean expression;
            private int expansions;

            private Expander(Preprocessor owner, String path, int line, boolean expression) {
                this.owner = owner;
                this.path = path;
                this.line = line;
                this.expression = expression;
            }

            private String expand(String text) throws IOException {
                List<EToken> input = wrap(tokenize(text), Set.of());
                return renderTokens(expandTokens(input, 0));
            }

            private List<EToken> expandTokens(List<EToken> input, int depth) throws IOException {
                if (depth > MAX_INCLUDE_DEPTH) {
                    throw error(path, line, "Macro expansion depth exceeded");
                }
                int index = 0;
                while (index < input.size()) {
                    EToken current = input.get(index);
                    Token token = current.token();
                    if (token.type() != TokenType.IDENT) {
                        index++;
                        continue;
                    }
                    if (expression && token.text().equals("defined")) {
                        int copiedThrough = copyDefinedOperand(input, index);
                        index = copiedThrough + 1;
                        continue;
                    }
                    Macro macro = owner.macros.get(token.text());
                    if (macro == null || current.disabled().contains(macro.name())) {
                        index++;
                        continue;
                    }
                    if (++expansions > MAX_EXPANSIONS) {
                        throw error(path, line, "Macro expansion limit exceeded");
                    }
                    List<EToken> replacement;
                    if (macro.parameters() == null) {
                        replacement = wrap(macro.body(), union(current.disabled(), macro.name()));
                    } else {
                        int open = nextSignificant(input, index + 1);
                        if (open < 0 || !input.get(open).token().text().equals("(")) {
                            index++;
                            continue;
                        }
                        Invocation invocation = parseInvocation(input, open, macro);
                        List<List<EToken>> arguments = new ArrayList<>();
                        for (List<EToken> argument : invocation.arguments()) {
                            arguments.add(expandTokens(new ArrayList<>(argument), depth + 1));
                        }
                        replacement = substitute(macro, invocation.arguments(), arguments,
                                union(current.disabled(), macro.name()));
                    }
                    List<EToken> spliced = new ArrayList<>(input.subList(0, index));
                    if (!spliced.isEmpty()) {
                        spliced.add(space());
                    }
                    spliced.addAll(replacement);
                    spliced.add(space());
                    spliced.addAll(input.subList(replacementEnd(input, index, macro), input.size()));
                    if (spliced.size() > MAX_EXPANSIONS * 2L) {
                        throw error(path, line, "Macro expansion produced too many tokens");
                    }
                    input = spliced;
                    index = 0;
                }
                return input;
            }

            private int replacementEnd(List<EToken> input, int start, Macro macro) {
                if (macro.parameters() == null) {
                    return start + 1;
                }
                int open = nextSignificant(input, start + 1);
                int depth = 0;
                for (int i = open; i < input.size(); i++) {
                    String text = input.get(i).token().text();
                    if (text.equals("(")) {
                        depth++;
                    } else if (text.equals(")") && --depth == 0) {
                        return i + 1;
                    }
                }
                throw new IllegalStateException("Invocation end disappeared");
            }

            private int copyDefinedOperand(List<EToken> input, int start) {
                int next = nextSignificant(input, start + 1);
                if (next < 0) {
                    return start;
                }
                if (input.get(next).token().text().equals("(")) {
                    int name = nextSignificant(input, next + 1);
                    int close = name < 0 ? -1 : nextSignificant(input, name + 1);
                    if (name >= 0 && input.get(name).token().type() == TokenType.IDENT
                            && close >= 0 && input.get(close).token().text().equals(")")) {
                        return close;
                    }
                } else if (input.get(next).token().type() == TokenType.IDENT) {
                    return next;
                }
                return start;
            }

            private Invocation parseInvocation(List<EToken> input, int open, Macro macro) throws IOException {
                List<List<EToken>> arguments = new ArrayList<>();
                List<EToken> current = new ArrayList<>();
                int depth = 1;
                for (int i = open + 1; i < input.size(); i++) {
                    EToken token = input.get(i);
                    String text = token.token().text();
                    if (text.equals("(")) {
                        depth++;
                    } else if (text.equals(")")) {
                        depth--;
                        if (depth == 0) {
                            if (!current.isEmpty() || !arguments.isEmpty() || !macro.parameters().isEmpty()) {
                                arguments.add(current);
                            }
                            if (macro.parameters().isEmpty() && arguments.size() == 1 && arguments.get(0).isEmpty()) {
                                arguments.clear();
                            }
                            if (arguments.size() != macro.parameters().size()) {
                                throw error(path, line, "Macro '" + macro.name() + "' expects "
                                        + macro.parameters().size() + " arguments, got " + arguments.size());
                            }
                            return new Invocation(i + 1, arguments);
                        }
                    } else if (text.equals(",") && depth == 1) {
                        arguments.add(current);
                        current = new ArrayList<>();
                        continue;
                    }
                    current.add(token);
                }
                throw error(path, line, "Unterminated invocation of macro '" + macro.name() + "'");
            }

            private List<EToken> substitute(Macro macro, List<List<EToken>> rawArguments,
                                            List<List<EToken>> expandedArguments, Set<String> disabled)
                    throws IOException {
                List<EToken> result = new ArrayList<>();
                List<Token> body = macro.body();
                for (int i = 0; i < body.size(); i++) {
                    Token token = body.get(i);
                    int parameter = macro.parameters().indexOf(token.text());
                    if (token.text().equals("#")) {
                        if (i + 1 >= body.size()) {
                            throw error(path, line, "'#' must be followed by a macro parameter");
                        }
                        String parameterName = body.get(i + 1).text();
                        int stringizedParameter = macro.parameters().indexOf(parameterName);
                        if (stringizedParameter < 0) {
                            throw error(path, line, "'#' must be followed by a macro parameter");
                        }
                        result.add(new EToken(new Token(TokenType.STRING,
                                "\"" + stringize(rawArguments.get(stringizedParameter)) + "\"", token.spaceBefore()),
                                disabled));
                        i++;
                        continue;
                    }
                    if (token.text().equals("##")) {
                        result.add(new EToken(token, disabled));
                        continue;
                    }
                    if (parameter < 0) {
                        result.add(new EToken(token, disabled));
                        continue;
                    }
                    boolean adjacent = (i > 0 && body.get(i - 1).text().equals("##"))
                            || (i + 1 < body.size() && body.get(i + 1).text().equals("##"));
                    List<EToken> argument = adjacent ? rawArguments.get(parameter)
                            : expandedArguments.get(parameter);
                    for (EToken part : argument) {
                        result.add(new EToken(part.token(), union(disabled, part.disabled())));
                    }
                }
                return paste(result, macro.name());
            }

            private List<EToken> paste(List<EToken> input, String macroName) throws IOException {
                List<EToken> result = new ArrayList<>();
                for (int i = 0; i < input.size(); i++) {
                    EToken token = input.get(i);
                    if (!token.token().text().equals("##")) {
                        result.add(token);
                        continue;
                    }
                    if (result.isEmpty() || i + 1 >= input.size()) {
                        throw error(path, line, "'##' must have operands in macro '" + macroName + "'");
                    }
                    EToken left = result.remove(result.size() - 1);
                    EToken right = input.get(++i);
                    String text = left.token().text() + right.token().text();
                    result.add(new EToken(new Token(tokenType(text), text, left.token().spaceBefore()),
                            union(union(left.disabled(), right.disabled()), token.disabled())));
                }
                return result;
            }

            private EToken space() {
                return new EToken(new Token(TokenType.OTHER, " ", false), Set.of());
            }
        }

        private static List<LogicalLine> logicalLines(String source) {
            List<LogicalLine> result = new ArrayList<>();
            String[] physical = source.split("\n", -1);
            int count = physical.length;
            if (count > 0 && physical[count - 1].isEmpty()) {
                count--;
            }
            for (int i = 0; i < count; i++) {
                int start = i;
                StringBuilder text = new StringBuilder(physical[i]);
                while (text.toString().endsWith("\\") && i + 1 < count) {
                    text.deleteCharAt(text.length() - 1);
                    text.append(physical[++i]);
                }
                result.add(new LogicalLine(text.toString(), start + 1, i - start + 1));
            }
            return result;
        }

        private static final class LineScanner {
            private static final String[] MULTI_OPERATORS = {
                    "<<=", ">>=", "##", "&&", "||", "==", "!=", "<=", ">=", "<<", ">>",
                    "++", "--", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^="
            };
            private final String path;
            private boolean blockComment;
            private int lastLine;

            private LineScanner(String path) {
                this.path = path;
            }

            private String scan(String line, int lineNumber) throws IOException {
                StringBuilder result = new StringBuilder();
                int i = 0;
                lastLine = lineNumber;
                while (i < line.length()) {
                    if (blockComment) {
                        int end = line.indexOf("*/", i);
                        if (end < 0) {
                            blank(result, line.length() - i);
                            i = line.length();
                        } else {
                            blank(result, end + 2 - i);
                            i = end + 2;
                            blockComment = false;
                        }
                        continue;
                    }
                    char c = line.charAt(i);
                    if (c == '/' && i + 1 < line.length() && line.charAt(i + 1) == '/') {
                        blank(result, line.length() - i);
                        break;
                    }
                    if (c == '/' && i + 1 < line.length() && line.charAt(i + 1) == '*') {
                        int end = line.indexOf("*/", i + 2);
                        if (end < 0) {
                            blank(result, line.length() - i);
                            blockComment = true;
                            break;
                        }
                        blank(result, end + 2 - i);
                        i = end + 2;
                        continue;
                    }
                    if (c == '"' || c == '\'') {
                        char quote = c;
                        int start = i++;
                        boolean closed = false;
                        while (i < line.length()) {
                            char current = line.charAt(i++);
                            if (current == '\\' && i < line.length()) {
                                i++;
                            } else if (current == quote) {
                                closed = true;
                                break;
                            }
                        }
                        if (!closed) {
                            throw error(path, lastLine, "Unterminated string or character literal");
                        }
                        result.append(line, start, i);
                        continue;
                    }
                    result.append(c);
                    i++;
                }
                return result.toString();
            }

            private void finish(int line) throws IOException {
                if (blockComment) {
                    throw error(path, line, "Unterminated block comment");
                }
            }

            private static void blank(StringBuilder target, int count) {
                target.append(" ".repeat(count));
            }
        }

        private static List<Token> tokenize(String text) {
            List<Token> result = new ArrayList<>();
            int i = 0;
            boolean spaceBefore = false;
            while (i < text.length()) {
                char c = text.charAt(i);
                if (Character.isWhitespace(c)) {
                    spaceBefore = true;
                    i++;
                    continue;
                }
                int start = i;
                TokenType type;
                if (isIdentifierStart(c)) {
                    i++;
                    while (i < text.length() && isIdentifierPart(text.charAt(i))) {
                        i++;
                    }
                    type = TokenType.IDENT;
                } else if (Character.isDigit(c) || (c == '.' && i + 1 < text.length()
                        && Character.isDigit(text.charAt(i + 1)))) {
                    i++;
                    while (i < text.length()) {
                        char next = text.charAt(i);
                        if (Character.isLetterOrDigit(next) || next == '.' || next == '_') {
                            i++;
                        } else if ((next == '+' || next == '-') && i > start
                                && "eEpP".indexOf(text.charAt(i - 1)) >= 0) {
                            i++;
                        } else {
                            break;
                        }
                    }
                    type = TokenType.NUMBER;
                } else if (c == '"' || c == '\'') {
                    char quote = c;
                    i++;
                    boolean closed = false;
                    while (i < text.length()) {
                        char current = text.charAt(i++);
                        if (current == '\\' && i < text.length()) {
                            i++;
                        } else if (current == quote) {
                            closed = true;
                            break;
                        }
                    }
                    if (!closed) {
                        throw new IllegalArgumentException("Unterminated literal: " + text);
                    }
                    type = quote == '"' ? TokenType.STRING : TokenType.CHAR;
                } else {
                    i++;
                    type = TokenType.PUNCT;
                    for (String operator : LineScanner.MULTI_OPERATORS) {
                        if (text.startsWith(operator, start)) {
                            i = start + operator.length();
                            break;
                        }
                    }
                }
                result.add(new Token(type, text.substring(start, i), spaceBefore));
                spaceBefore = false;
            }
            return result;
        }

        private static String renderTokens(List<EToken> tokens) {
            StringBuilder result = new StringBuilder();
            Token previous = null;
            for (EToken wrapped : tokens) {
                Token token = wrapped.token();
                boolean separated = previous != null && token.spaceBefore()
                        && !Character.isWhitespace(result.charAt(result.length() - 1));
                if (separated) {
                    result.append(' ');
                }
                if (!separated && previous != null && needsSeparator(previous.text(), token.text())
                        && !Character.isWhitespace(result.charAt(result.length() - 1))) {
                    result.append(' ');
                }
                result.append(token.text());
                previous = token.text().isBlank() ? null : token;
            }
            return result.toString();
        }

        private static boolean needsSeparator(String left, String right) {
            if (left.isEmpty() || right.isEmpty() || left.endsWith(" ") || right.startsWith(" ")) {
                return false;
            }
            char a = left.charAt(left.length() - 1);
            char b = right.charAt(0);
            if (isIdentifierPart(a) && isIdentifierPart(b)) {
                return true;
            }
            if (Character.isDigit(a) && (Character.isDigit(b) || b == '.')) {
                return true;
            }
            if (a == '.' && Character.isDigit(b)) {
                return true;
            }
            if ((a == '/' && (b == '/' || b == '*')) || (b == '/' && (a == '/' || a == '*'))) {
                return true;
            }
            String boundary = "" + a + b;
            for (String operator : LineScanner.MULTI_OPERATORS) {
                if (operator.startsWith(boundary)) {
                    return true;
                }
            }
            return false;
        }

        private static List<EToken> wrap(List<Token> tokens, Set<String> disabled) {
            List<EToken> result = new ArrayList<>(tokens.size());
            for (Token token : tokens) {
                result.add(new EToken(token, disabled));
            }
            return result;
        }

        private static Set<String> union(Set<String> left, String right) {
            Set<String> result = new HashSet<>(left);
            result.add(right);
            return Set.copyOf(result);
        }

        private static Set<String> union(Set<String> left, Set<String> right) {
            if (right.isEmpty()) {
                return left;
            }
            Set<String> result = new HashSet<>(left);
            result.addAll(right);
            return Set.copyOf(result);
        }

        private static int nextSignificant(List<EToken> tokens, int start) {
            for (int i = start; i < tokens.size(); i++) {
                if (!tokens.get(i).token().text().isBlank()) {
                    return i;
                }
            }
            return -1;
        }

        private static String stringize(List<EToken> argument) {
            StringBuilder result = new StringBuilder();
            Token previous = null;
            for (EToken wrapped : argument) {
                Token token = wrapped.token();
                if (token.text().isBlank()) {
                    continue;
                }
                if (previous != null && (token.spaceBefore() || needsSeparator(previous.text(), token.text()))) {
                    result.append(' ');
                }
                result.append(token.text());
                previous = token;
            }
            return result.toString().replace("\\", "\\\\").replace("\"", "\\\"");
        }

        private static TokenType tokenType(String text) {
            if (text.isEmpty()) {
                return TokenType.OTHER;
            }
            char first = text.charAt(0);
            if (isIdentifierStart(first)) {
                return TokenType.IDENT;
            }
            if (Character.isDigit(first) || (first == '.' && text.length() > 1 && Character.isDigit(text.charAt(1)))) {
                return TokenType.NUMBER;
            }
            if (first == '"') {
                return TokenType.STRING;
            }
            if (first == '\'') {
                return TokenType.CHAR;
            }
            return TokenType.PUNCT;
        }

        private static void validateMacroBody(List<Token> body, List<String> parameters, String name,
                                              String path, int line) throws IOException {
            for (int i = 0; i < body.size(); i++) {
                String text = body.get(i).text();
                if (text.equals("#")) {
                    if (i + 1 >= body.size() || !parameters.contains(body.get(i + 1).text())) {
                        throw error(path, line, "'#' in macro '" + name + "' must precede a parameter");
                    }
                    i++;
                } else if (text.equals("##")) {
                    if (i == 0 || i + 1 >= body.size()) {
                        throw error(path, line, "'##' in macro '" + name + "' must have two operands");
                    }
                    if (body.get(i - 1).text().equals("##") || body.get(i + 1).text().equals("##")) {
                        throw error(path, line, "Invalid '##' sequence in macro '" + name + "'");
                    }
                }
            }
        }

        private static String directiveName(String code) {
            int offset = skipWhitespace(code, 0);
            if (offset >= code.length() || code.charAt(offset) != '#') {
                return null;
            }
            offset = skipWhitespace(code, offset + 1);
            int start = offset;
            while (offset < code.length() && isIdentifierPart(code.charAt(offset))) {
                offset++;
            }
            return offset == start ? "" : code.substring(start, offset);
        }

        private static String directiveArgument(String code, String directive) {
            int offset = skipWhitespace(code, 0);
            offset = skipWhitespace(code, offset + 1);
            int start = offset;
            while (offset < code.length() && isIdentifierPart(code.charAt(offset))) {
                offset++;
            }
            return code.substring(Math.max(start, offset)).trim();
        }

        private static String requireIdentifier(String text, String path, int line, String directive)
                throws IOException {
            String name = text.trim();
            if (!isIdentifier(name)) {
                throw error(path, line, "Expected one identifier after #" + directive + ", got: " + text);
            }
            return name;
        }

        private static void requireEmpty(String text, String path, int line, String directive) throws IOException {
            if (!text.isBlank()) {
                throw error(path, line, "Unexpected tokens after #" + directive + ": " + text);
            }
        }

        private static Conditional requireConditional(List<Conditional> conditionals, String path, int line)
                throws IOException {
            if (conditionals.isEmpty()) {
                throw error(path, line, "Unexpected conditional directive without matching #if");
            }
            return conditionals.get(conditionals.size() - 1);
        }

        private static boolean isActive(List<Conditional> conditionals) {
            return conditionals.isEmpty() || conditionals.get(conditionals.size() - 1).active;
        }

        private static int skipWhitespace(String text, int offset) {
            while (offset < text.length() && Character.isWhitespace(text.charAt(offset))) {
                offset++;
            }
            return offset;
        }

        private static boolean isIdentifier(String text) {
            if (text.isEmpty() || !isIdentifierStart(text.charAt(0))) {
                return false;
            }
            for (int i = 1; i < text.length(); i++) {
                if (!isIdentifierPart(text.charAt(i))) {
                    return false;
                }
            }
            return true;
        }

        private static boolean isIdentifierStart(char c) {
            return c == '_' || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
        }

        private static boolean isIdentifierPart(char c) {
            return isIdentifierStart(c) || c >= '0' && c <= '9';
        }

        private static String pathKey(String path) {
            try {
                return Path.of(path).toAbsolutePath().normalize().toString();
            } catch (InvalidPathException ignored) {
                return path;
            }
        }

        private static IOException error(String path, int line, String message) {
            return new IOException(path + ":" + line + ": " + message);
        }
    }

    private static IOException error(String path, int line, String message) {
        return new IOException(path + ":" + line + ": " + message);
    }

    private static final class ExpressionParser {
        private final List<Token> tokens;
        private final Map<String, Macro> macros;
        private final String path;
        private final int line;
        private int index;

        private ExpressionParser(List<Token> tokens, Map<String, Macro> macros, String path, int line) {
            this.tokens = tokens;
            this.macros = macros;
            this.path = path;
            this.line = line;
        }

        private long evaluate() throws IOException {
            long value = parseOr();
            if (index < tokens.size()) {
                throw error(path, line, "Unexpected token '" + tokens.get(index).text() + "' in expression");
            }
            return value;
        }

        private long parseOr() throws IOException {
            long value = parseAnd();
            while (match("||")) {
                if (value == 0) {
                    value = booleanValue(parseAnd() != 0);
                } else {
                    skipShortCircuitedOperand("||");
                }
            }
            return value;
        }

        private long parseAnd() throws IOException {
            long value = parseBitwiseOr();
            while (match("&&")) {
                if (value != 0) {
                    value = booleanValue(parseBitwiseOr() != 0);
                } else {
                    skipShortCircuitedOperand("&&", "||");
                }
            }
            return value;
        }

        private void skipShortCircuitedOperand(String... stopOperators) throws IOException {
            int start = index;
            int depth = 0;
            while (index < tokens.size()) {
                String text = tokens.get(index).text();
                boolean stop = false;
                for (String operator : stopOperators) {
                    stop |= operator.equals(text);
                }
                if (depth == 0 && stop) {
                    break;
                }
                if (text.equals("(")) {
                    depth++;
                } else if (text.equals(")")) {
                    depth--;
                    if (depth < 0) {
                        throw error(path, line, "Unexpected ')' in preprocessor expression");
                    }
                }
                index++;
            }
            if (depth != 0) {
                throw error(path, line, "Unterminated parentheses in preprocessor expression");
            }
            if (index == start) {
                throw error(path, line, "Expected expression after logical operator");
            }
        }

        private long parseBitwiseOr() throws IOException {
            long value = parseBitwiseXor();
            while (match("|")) {
                value |= parseBitwiseXor();
            }
            return value;
        }

        private long parseBitwiseXor() throws IOException {
            long value = parseBitwiseAnd();
            while (match("^")) {
                value ^= parseBitwiseAnd();
            }
            return value;
        }

        private long parseBitwiseAnd() throws IOException {
            long value = parseEquality();
            while (match("&")) {
                value &= parseEquality();
            }
            return value;
        }

        private long parseEquality() throws IOException {
            long value = parseRelational();
            while (true) {
                if (match("==")) {
                    value = booleanValue(value == parseRelational());
                } else if (match("!=")) {
                    value = booleanValue(value != parseRelational());
                } else {
                    return value;
                }
            }
        }

        private long parseRelational() throws IOException {
            long value = parseShift();
            while (true) {
                if (match("<=")) {
                    value = booleanValue(value <= parseShift());
                } else if (match(">=")) {
                    value = booleanValue(value >= parseShift());
                } else if (match("<")) {
                    value = booleanValue(value < parseShift());
                } else if (match(">")) {
                    value = booleanValue(value > parseShift());
                } else {
                    return value;
                }
            }
        }

        private long parseShift() throws IOException {
            long value = parseAdditive();
            while (true) {
                if (match("<<")) {
                    value = shift(value, parseAdditive());
                } else if (match(">>")) {
                    value = value >> parseAdditive();
                } else {
                    return value;
                }
            }
        }

        private long parseAdditive() throws IOException {
            long value = parseMultiplicative();
            while (true) {
                if (match("+")) {
                    value = add(value, parseMultiplicative());
                } else if (match("-")) {
                    value = add(value, -parseMultiplicative());
                } else {
                    return value;
                }
            }
        }

        private long parseMultiplicative() throws IOException {
            long value = parseUnary();
            while (true) {
                if (match("*")) {
                    value = multiply(value, parseUnary());
                } else if (match("/")) {
                    long divisor = parseUnary();
                    if (divisor == 0) {
                        throw error(path, line, "Division by zero in preprocessor expression");
                    }
                    value = divide(value, divisor);
                } else if (match("%")) {
                    long divisor = parseUnary();
                    if (divisor == 0) {
                        throw error(path, line, "Division by zero in preprocessor expression");
                    }
                    value %= divisor;
                } else {
                    return value;
                }
            }
        }

        private long parseUnary() throws IOException {
            if (match("!")) {
                return booleanValue(parseUnary() == 0);
            }
            if (match("~")) {
                return ~parseUnary();
            }
            if (match("+")) {
                return parseUnary();
            }
            if (match("-")) {
                try {
                    return Math.negateExact(parseUnary());
                } catch (ArithmeticException cause) {
                    throw error(path, line, "Integer overflow in preprocessor expression");
                }
            }
            return parsePrimary();
        }

        private long parsePrimary() throws IOException {
            if (match("(")) {
                long value = parseOr();
                expect(")");
                return value;
            }
            if (index >= tokens.size()) {
                throw error(path, line, "Unexpected end of preprocessor expression");
            }
            Token token = tokens.get(index++);
            if (token.type() == TokenType.NUMBER) {
                return parseInteger(token.text());
            }
            if (token.type() == TokenType.IDENT) {
                if (token.text().equals("defined")) {
                    return parseDefined();
                }
                return 0;
            }
            throw error(path, line, "Unexpected token '" + token.text() + "' in preprocessor expression");
        }

        private long parseDefined() throws IOException {
            boolean parenthesized = match("(");
            if (index >= tokens.size() || tokens.get(index).type() != TokenType.IDENT) {
                throw error(path, line, "defined() requires an identifier");
            }
            boolean defined = macros.containsKey(tokens.get(index++).text());
            if (parenthesized) {
                expect(")");
            }
            return booleanValue(defined);
        }

        private long parseInteger(String text) throws IOException {
            if (!INTEGER.matcher(text).matches()) {
                throw error(path, line, "Only integer constants are allowed in preprocessor expressions: '" + text + "'");
            }
            String digits = text.replaceAll("[uUlL]+$", "");
            try {
                if (digits.startsWith("0x") || digits.startsWith("0X")) {
                    return Long.parseLong(digits.substring(2), 16);
                }
                if (digits.startsWith("0b") || digits.startsWith("0B")) {
                    return Long.parseLong(digits.substring(2), 2);
                }
                if (digits.length() > 1 && digits.startsWith("0")) {
                    return Long.parseLong(digits.substring(1), 8);
                }
                return Long.parseLong(digits, 10);
            } catch (NumberFormatException cause) {
                throw error(path, line, "Invalid integer constant in preprocessor expression: '" + text + "'");
            }
        }

        private boolean match(String text) {
            if (index < tokens.size() && tokens.get(index).text().equals(text)) {
                index++;
                return true;
            }
            return false;
        }

        private void expect(String text) throws IOException {
            if (!match(text)) {
                String found = index < tokens.size() ? "'" + tokens.get(index).text() + "'" : "end of expression";
                throw error(path, line, "Expected '" + text + "' in preprocessor expression, got " + found);
            }
        }

        private long add(long left, long right) throws IOException {
            try {
                return Math.addExact(left, right);
            } catch (ArithmeticException cause) {
                throw error(path, line, "Integer overflow in preprocessor expression");
            }
        }

        private long multiply(long left, long right) throws IOException {
            try {
                return Math.multiplyExact(left, right);
            } catch (ArithmeticException cause) {
                throw error(path, line, "Integer overflow in preprocessor expression");
            }
        }

        private long divide(long left, long right) throws IOException {
            if (left == Long.MIN_VALUE && right == -1) {
                throw error(path, line, "Integer overflow in preprocessor expression");
            }
            return left / right;
        }

        private static long shift(long value, long distance) {
            return value << (distance & 0x3f);
        }

        private static long booleanValue(boolean value) {
            return value ? 1 : 0;
        }
    }

    private record LogicalLine(String text, int number, int physicalLines) {
    }

    private record Token(TokenType type, String text, boolean spaceBefore) {
    }

    private enum TokenType {
        IDENT, NUMBER, STRING, CHAR, PUNCT, OTHER
    }

    private record EToken(Token token, Set<String> disabled) {
    }

    private record Macro(String name, List<String> parameters, List<Token> body) {
    }

    private record Invocation(int end, List<List<EToken>> arguments) {
    }

    private static final class Conditional {
        private final boolean parentActive;
        private final String path;
        private final int line;
        private boolean active;
        private boolean taken;
        private boolean elseSeen;

        private Conditional(boolean parentActive, boolean active, boolean elseSeen, String path, int line) {
            this.parentActive = parentActive;
            this.active = active;
            this.taken = active;
            this.elseSeen = elseSeen;
            this.path = path;
            this.line = line;
        }
    }
}
