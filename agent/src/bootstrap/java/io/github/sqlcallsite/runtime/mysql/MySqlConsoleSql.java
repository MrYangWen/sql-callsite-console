package io.github.sqlcallsite.runtime.mysql;

final class MySqlConsoleSql {
    private MySqlConsoleSql() {
    }

    static String format(String sql, boolean backslashEscapes, boolean ansiQuotes) {
        StringBuilder output = new StringBuilder(sql.length());
        boolean pendingSpace = false;
        for (int index = 0; index < sql.length(); index++) {
            char character = sql.charAt(index);
            if (isWhitespace(character)) {
                pendingSpace = true;
                continue;
            }
            if (pendingSpace && output.length() > 0 && output.charAt(output.length() - 1) != '('
                && character != ')' && character != ',') {
                output.append(' ');
            }
            pendingSpace = false;

            if (character == '\'' || character == '"' || character == '`') {
                boolean escapes = backslashEscapes && (character == '\'' || character == '"' && !ansiQuotes);
                index = appendQuoted(output, sql, index, escapes);
            } else if (character == '/' && index + 1 < sql.length() && sql.charAt(index + 1) == '*') {
                index = appendBlockComment(output, sql, index);
            } else if (startsLineComment(sql, index, character)) {
                index = appendLineComment(output, sql, index);
            } else {
                appendVisible(output, character);
            }
        }
        return output.toString();
    }

    private static int appendQuoted(StringBuilder output, String sql, int start, boolean backslashEscapes) {
        char quote = sql.charAt(start);
        output.append(quote);
        for (int index = start + 1; index < sql.length(); index++) {
            char character = sql.charAt(index);
            appendVisible(output, character);
            if (character == '\\' && backslashEscapes && index + 1 < sql.length()) {
                appendVisible(output, sql.charAt(++index));
            } else if (character == quote) {
                if (index + 1 == sql.length() || sql.charAt(index + 1) != quote) {
                    return index;
                }
                output.append(sql.charAt(++index));
            }
        }
        return sql.length() - 1;
    }

    private static int appendBlockComment(StringBuilder output, String sql, int start) {
        int closing = sql.indexOf("*/", start + 2);
        int end = closing < 0 ? sql.length() : closing + 2;
        for (int index = start; index < end; index++) {
            appendVisible(output, sql.charAt(index));
        }
        return end - 1;
    }

    private static boolean startsLineComment(String sql, int index, char character) {
        return character == '#' || (character == '-' && index + 2 < sql.length() && sql.charAt(index + 1) == '-'
            && (isWhitespace(sql.charAt(index + 2)) || Character.isISOControl(sql.charAt(index + 2))));
    }

    private static int appendLineComment(StringBuilder output, String sql, int start) {
        output.append("/* ");
        int index = start;
        for (; index < sql.length(); index++) {
            char character = sql.charAt(index);
            if (character == '\n' || character == '\r') {
                break;
            }
            appendVisible(output, character);
            if (index + 1 < sql.length()) {
                char next = sql.charAt(index + 1);
                if (character == '/' && next == '*' || character == '*' && next == '/') {
                    output.append(' ');
                }
            }
        }
        output.append(" */");
        return index - 1;
    }

    private static boolean isWhitespace(char character) {
        return character == ' ' || (character >= '\t' && character <= '\r');
    }

    private static void appendVisible(StringBuilder output, char character) {
        switch (character) {
            case '\n':
                output.append("\\n");
                break;
            case '\r':
                output.append("\\r");
                break;
            case '\t':
                output.append("\\t");
                break;
            default:
                if (Character.isISOControl(character) || character == '\u2028' || character == '\u2029') {
                    String hex = Integer.toHexString(character);
                    output.append("\\u").append("0000", 0, 4 - hex.length()).append(hex);
                } else {
                    output.append(character);
                }
        }
    }
}
