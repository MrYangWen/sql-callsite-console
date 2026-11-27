package io.github.sqlcallsite.console;

import com.intellij.execution.filters.ExceptionInfoCache;
import com.intellij.execution.filters.ExceptionWorker;
import com.intellij.execution.filters.Filter;
import com.intellij.execution.filters.HyperlinkInfo;
import com.intellij.execution.ui.ConsoleViewContentType;
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.psi.search.GlobalSearchScope;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.Color;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SqlConsoleHighlightFilter implements Filter, DumbAware {
    private static final String IDENTIFIER = "\\p{javaJavaIdentifierStart}[\\p{javaJavaIdentifierPart}&&[^\\p{Cc}]]*+";
    private static final String THREAD = "\\[(?:[^\\[\\]\\\\|\\p{Cc}\\p{Zl}\\p{Zp}]++|\\\\(?:[\\[\\]\\\\|nrt]|u[0-9a-fA-F]{4}))*+\\]";
    private static final String TIMESTAMP = "[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}\\.[0-9]{3}";
    private static final String FAILURE = "failed \\([^()\\[\\]|\\p{Cc}\\p{Zl}\\p{Zp}]+\\)";
    private static final String BATCH = "batch [0-9]+/[0-9]+";
    private static final Pattern HEADER = Pattern.compile(
        "(?<timestamp>" + TIMESTAMP + ")(?<separator> (?:\\| )?)(?<thread>" + THREAD + ")\\k<separator>"
            + "(?<methodPath>(?:" + IDENTIFIER + "\\.)++(?:" + IDENTIFIER + "|<init>|<clinit>)) "
            + "\\[(?<location>[^\\[\\]:|\\p{Cc}\\p{Zl}\\p{Zp}]+:[1-9][0-9]{0,8})\\]\\k<separator>"
            + "(?<label>\\[SQL) (?<duration>[0-9]+ ms)(?:\\k<separator>(?<failure>" + FAILURE + "))?"
            + "(?:\\k<separator>(?<batch>" + BATCH + "))?\\] ");
    private static final Pattern LEGACY_HEADER = Pattern.compile(
        "(?<label>\\[SQL\\]) (?<duration>[0-9]+ ms) \\| (?:(?<failure>" + FAILURE + ") \\| )?(?:(?<batch>" + BATCH + ") \\| )?");
    private static final Pattern NUMBER = Pattern.compile(
        "0[xX][0-9a-fA-F]+|0[bB][01]+|(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?");
    private static final Set<String> KEYWORDS = Set.of(
        "ALL", "ALTER", "AND", "AS", "ASC", "BETWEEN", "BY", "CASE", "CAST", "COMMIT", "CREATE", "CROSS", "DELETE",
        "DESC", "DISTINCT", "DROP", "ELSE", "END", "EXCEPT", "EXISTS", "FALSE", "FETCH", "FOR", "FROM", "FULL",
        "GROUP", "HAVING", "IN", "INNER", "INSERT", "INTERSECT", "INTO", "IS", "JOIN", "LEFT", "LIKE", "LIMIT", "LOCK",
        "MERGE", "NOT", "NULL", "OFFSET", "ON", "OR", "ORDER", "OUTER", "OVER", "PARTITION", "RECURSIVE", "RETURNING",
        "RIGHT", "ROLLBACK", "SELECT", "SET", "TABLE", "THEN", "TRUE", "TRUNCATE", "UNION", "UPDATE", "USING", "VALUES",
        "WHEN", "WHERE", "WINDOW", "WITH");
    private static final int MAX_KEYWORD_LENGTH = KEYWORDS.stream().mapToInt(String::length).max().orElseThrow();

    private final Project project;
    private final ExceptionInfoCache sourceCache;

    SqlConsoleHighlightFilter(Project project) {
        this(project, GlobalSearchScope.allScope(project));
    }

    SqlConsoleHighlightFilter(Project project, GlobalSearchScope searchScope) {
        this.project = project;
        sourceCache = new ExceptionInfoCache(project, searchScope);
    }

    @Override
    public @Nullable Result applyFilter(@NotNull String line, int entireLength) {
        boolean legacy = line.startsWith("[SQL] ");
        if (!legacy && (line.length() <= 7 || line.charAt(4) != '-' || line.charAt(7) != '-')) {
            return null;
        }
        Matcher header = (legacy ? LEGACY_HEADER : HEADER).matcher(line);
        if (!header.lookingAt()) {
            return null;
        }

        int offset = entireLength - line.length();
        int end = line.length();
        while (end > header.end() && (line.charAt(end - 1) == '\n' || line.charAt(end - 1) == '\r')) {
            end--;
        }

        EditorColorsScheme scheme = EditorColorsManager.getInstance().getGlobalScheme();
        List<ResultItem> highlights = new ArrayList<>();
        if (!legacy) {
            addMetadata(highlights, offset, header, "timestamp", scheme, DefaultLanguageHighlighterColors.LINE_COMMENT, Font.PLAIN);
            addMetadata(highlights, offset, header, "thread", scheme, DefaultLanguageHighlighterColors.CONSTANT, Font.PLAIN);
            addSourceLink(highlights, offset, header);
        }
        addMetadata(highlights, offset, header, "label", scheme, DefaultLanguageHighlighterColors.KEYWORD, Font.BOLD);
        addMetadata(highlights, offset, header, "duration", scheme, DefaultLanguageHighlighterColors.NUMBER, Font.PLAIN);
        addMetadata(highlights, offset, header, "failure", scheme, ConsoleViewContentType.LOG_ERROR_OUTPUT_KEY, Font.BOLD);
        addMetadata(highlights, offset, header, "batch", scheme, DefaultLanguageHighlighterColors.LINE_COMMENT, Font.PLAIN);
        highlightSql(line, header.end(), end, offset, scheme, highlights);

        Result result = new Result(highlights);
        result.setNextAction(NextAction.CONTINUE_FILTERING);
        return result;
    }

    private void addSourceLink(List<ResultItem> highlights, int offset, Matcher header) {
        if (DumbService.isDumb(project)) {
            return;
        }
        String location = header.group("location");
        String frame = "at " + header.group("methodPath") + '(' + location + ')';
        Result source = new ExceptionWorker(sourceCache).execute(frame, frame.length());
        HyperlinkInfo link = source == null ? null : source.getFirstHyperlinkInfo();
        if (link != null) {
            int fileEnd = location.lastIndexOf(':');
            int extensionStart = location.lastIndexOf('.', fileEnd - 1);
            int nameEnd = extensionStart > 0 ? extensionStart : fileEnd;
            int nameStart = offset + header.start("location");
            highlights.add(new ResultItem(nameStart, nameStart + nameEnd, link));
        }
    }

    private static void addMetadata(List<ResultItem> highlights, int offset, Matcher header, String group,
                                    EditorColorsScheme scheme, TextAttributesKey color, int font) {
        int start = header.start(group);
        if (start >= 0) {
            add(highlights, offset, start, header.end(group), foreground(scheme, color, font));
        }
    }

    private static void highlightSql(String line, int start, int end, int offset, EditorColorsScheme scheme, List<ResultItem> highlights) {
        TextAttributes keywords = scheme.getAttributes(DefaultLanguageHighlighterColors.KEYWORD);
        TextAttributes strings = scheme.getAttributes(DefaultLanguageHighlighterColors.STRING);
        TextAttributes numbers = scheme.getAttributes(DefaultLanguageHighlighterColors.NUMBER);
        TextAttributes blockComments = scheme.getAttributes(DefaultLanguageHighlighterColors.BLOCK_COMMENT);
        TextAttributes lineComments = scheme.getAttributes(DefaultLanguageHighlighterColors.LINE_COMMENT);
        Matcher number = NUMBER.matcher(line);

        for (int index = start; index < end; ) {
            int tokenStart = index;
            char character = line.charAt(index);
            if (character == '\'' || character == '"' || character == '`') {
                index = quotedEnd(line, index, end, character);
                if (character == '\'') {
                    add(highlights, offset, tokenStart, index, strings);
                }
            } else if (line.startsWith("/*", index)) {
                int close = line.indexOf("*/", index + 2);
                index = close < 0 ? end : Math.min(end, close + 2);
                add(highlights, offset, tokenStart, index, blockComments);
            } else if (character == '#' || line.startsWith("--", index)
                && (index + 2 == end || Character.isWhitespace(line.charAt(index + 2)))) {
                add(highlights, offset, index, end, lineComments);
                return;
            } else if ((character == '.' || character >= '0' && character <= '9')
                && number.region(index, end).lookingAt() && (number.end() == end || !isWordChar(line.charAt(number.end())))) {
                index = number.end();
                add(highlights, offset, tokenStart, index, numbers);
            } else if (isWordChar(character)) {
                do {
                    index++;
                } while (index < end && isWordChar(line.charAt(index)));
                if (index - tokenStart <= MAX_KEYWORD_LENGTH && KEYWORDS.contains(line.substring(tokenStart, index).toUpperCase(Locale.ROOT))) {
                    add(highlights, offset, tokenStart, index, keywords);
                }
            } else {
                index++;
            }
        }
    }

    private static int quotedEnd(String line, int start, int end, char quote) {
        for (int index = start + 1; index < end; index++) {
            char character = line.charAt(index);
            if (character == '\\' && quote != '`') {
                index++;
            } else if (character == quote) {
                if (index + 1 == end || line.charAt(index + 1) != quote) {
                    return index + 1;
                }
                index++;
            }
        }
        return end;
    }

    private static boolean isWordChar(char character) {
        return character == '_' || character == '$' || Character.isUnicodeIdentifierPart(character) && !Character.isIdentifierIgnorable(character);
    }

    private static TextAttributes foreground(EditorColorsScheme scheme, TextAttributesKey key, int font) {
        TextAttributes attributes = scheme.getAttributes(key);
        Color color = attributes == null ? null : attributes.getForegroundColor();
        return new TextAttributes(color == null ? scheme.getDefaultForeground() : color, null, null, null, font);
    }

    private static void add(List<ResultItem> highlights, int offset, int start, int end, @Nullable TextAttributes attributes) {
        if (attributes != null) {
            highlights.add(new ResultItem(offset + start, offset + end, null, attributes));
        }
    }
}
