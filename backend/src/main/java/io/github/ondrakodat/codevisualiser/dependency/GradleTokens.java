package io.github.ondrakodat.codevisualiser.dependency;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

final class GradleTokens {

    private GradleTokens() {
    }

    static List<Token> read(String source) throws IOException {
        List<Token> tokens = new ArrayList<>();
        for (int i = 0; i < source.length();) {
            char character = source.charAt(i);
            char following = i + 1 < source.length() ? source.charAt(i + 1) : 0;
            if (character == '\r' || character == '\n') {
                tokens.add(new Token(Kind.BREAK, ""));
                i += character == '\r' && following == '\n' ? 2 : 1;
            } else if (Character.isWhitespace(character)) {
                i++;
            } else if (character == '/' && following == '/') {
                while (i < source.length() && source.charAt(i) != '\n' && source.charAt(i) != '\r') {
                    i++;
                }
            } else if (character == '/' && following == '*') {
                int end = commentEnd(source, i + 2);
                if (source.substring(i, end).codePoints().anyMatch(value -> value == '\r' || value == '\n')) {
                    tokens.add(new Token(Kind.BREAK, ""));
                }
                i = end;
            } else if (character == '\'' || character == '"') {
                String delimiter = String.valueOf(character).repeat(3);
                if (source.startsWith(delimiter, i)) {
                    int end = source.indexOf(delimiter, i + 3);
                    if (end < 0) {
                        throw invalidScript();
                    }
                    tokens.add(new Token(Kind.OPAQUE, ""));
                    i = end + 3;
                } else {
                    int end = quotedEnd(source, i + 1, character);
                    String text = source.substring(i + 1, end);
                    Kind kind = text.indexOf('\\') >= 0 ? Kind.OPAQUE
                            : character == '"' ? Kind.DOUBLE_QUOTED : Kind.SINGLE_QUOTED;
                    tokens.add(new Token(kind, text));
                    i = end + 1;
                }
            } else if (word(character)) {
                int end = i + 1;
                while (end < source.length() && word(source.charAt(end))) {
                    end++;
                }
                tokens.add(new Token(Kind.WORD, source.substring(i, end)));
                i = end;
            } else {
                tokens.add(new Token(Kind.SYMBOL, String.valueOf(character)));
                i++;
            }
        }
        return tokens;
    }

    static List<List<Token>> statements(List<Token> tokens) throws IOException {
        List<List<Token>> statements = new ArrayList<>();
        List<Token> current = new ArrayList<>();
        var closers = new java.util.ArrayDeque<String>();
        for (Token token : tokens) {
            if (closers.isEmpty() && (token.kind() == Kind.BREAK || token.symbol(";"))) {
                if (!current.isEmpty()) {
                    statements.add(current);
                    current = new ArrayList<>();
                }
                continue;
            }
            if (token.kind() == Kind.BREAK) {
                // Preserve line breaks inside a block for parsing declarations within that block.
                current.add(token);
                continue;
            }
            if (token.symbol("(") || token.symbol("{") || token.symbol("[")) {
                closers.push(switch (token.text()) {
                    case "(" -> ")";
                    case "{" -> "}";
                    default -> "]";
                });
            } else if (token.symbol(")") || token.symbol("}") || token.symbol("]")) {
                if (closers.isEmpty() || !closers.pop().equals(token.text())) {
                    throw invalidScript();
                }
            }
            current.add(token);
        }
        if (!closers.isEmpty()) {
            throw invalidScript();
        }
        if (!current.isEmpty()) {
            statements.add(current);
        }
        return statements;
    }

    private static boolean word(char value) {
        return Character.isJavaIdentifierPart(value) || value == '.';
    }

    private static int commentEnd(String source, int index) throws IOException {
        int depth = 1;
        while (index < source.length()) {
            if (source.startsWith("*/", index)) {
                index += 2;
                if (--depth == 0) {
                    return index;
                }
            } else if (source.startsWith("/*", index)) {
                depth++;
                index += 2;
            } else {
                index++;
            }
        }
        throw invalidScript();
    }

    private static int quotedEnd(String source, int index, char quote) throws IOException {
        while (index < source.length()) {
            char character = source.charAt(index++);
            if (character == quote) {
                return index - 1;
            }
            if (character == '\\') {
                index++;
            }
            if (character == '\n' || character == '\r') {
                break;
            }
        }
        throw invalidScript();
    }

    private static IOException invalidScript() {
        return new IOException("Invalid Gradle script");
    }

    enum Kind { WORD, SINGLE_QUOTED, DOUBLE_QUOTED, SYMBOL, BREAK, OPAQUE }

    record Token(Kind kind, String text) {
        boolean symbol(String value) {
            return kind == Kind.SYMBOL && text.equals(value);
        }

        boolean word(String value) {
            return kind == Kind.WORD && text.equals(value);
        }

        boolean quoted() {
            return kind == Kind.SINGLE_QUOTED || kind == Kind.DOUBLE_QUOTED;
        }
    }
}
