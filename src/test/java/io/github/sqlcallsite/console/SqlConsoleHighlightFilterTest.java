package io.github.sqlcallsite.console;

import com.intellij.execution.filters.Filter;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.testFramework.LightPlatformTestCase;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertNotEquals;

public final class SqlConsoleHighlightFilterTest extends LightPlatformTestCase {
    private static final String TIMESTAMP = "2026-11-27 14:30:21.087";
    private static final String THREAD = "[worker-1]";
    private static final String SOURCE_LOCATION = "UserService.java:42";
    private static final String SOURCE = "com.example.UserService.findActive [" + SOURCE_LOCATION + "]";

    public void testHighlightsSqlAndMetadataAtDocumentOffsets() {
        String line = sqlLine("[SQL 8 ms] SeLeCt account_id FROM accounts WHERE account_id = 495 AND name = 'Alice | Bob'");

        Map<String, TextAttributes> highlights = highlights(line, 121);

        assertContainsElements(highlights.keySet(), TIMESTAMP, THREAD, "[SQL", "8 ms", "SeLeCt", "FROM", "WHERE", "495", "AND", "'Alice | Bob'");
        assertNotEquals(highlights.get("SeLeCt").getForegroundColor(), highlights.get("'Alice | Bob'").getForegroundColor());
    }

    public void testDistinguishesFailureAndBatchMarkersFromSql() {
        String line = sqlLine("[SQL 42 ms failed (java.sql.SQLException) batch 1/2] UPDATE accounts SET enabled = 0");

        Map<String, TextAttributes> highlights = highlights(line, 0);

        assertContainsElements(highlights.keySet(), "[SQL", "42 ms", "failed (java.sql.SQLException)", "batch 1/2", "UPDATE", "SET", "0");
        assertNotEquals(highlights.get("[SQL").getForegroundColor(), highlights.get("failed (java.sql.SQLException)").getForegroundColor());
    }

    public void testHighlightsEscapedAndEmptyThreadNames() {
        String thread = "[请求 \\[pool\\] \\| queue \\\\ \\r\\n\\t \\u2028 \\u2029]";

        assertContainsElements(highlights(sqlLine(thread, "[SQL 0 ms] SELECT 1"), 33).keySet(), thread, "SELECT", "1");
        assertContainsElements(highlights(sqlLine("[]", "[SQL 0 ms] SELECT 1"), 0).keySet(), "[]", "SELECT", "1");
    }

    public void testDoesNotHighlightKeywordsInsideQuotesAndComments() {
        String line = sqlLine("[SQL 0 ms] SELECT `ORDER`, \"GROUP\", 'O''Reilly FROM', 'it\\'s DELETE' /* JOIN */ -- LIMIT");

        Map<String, TextAttributes> highlights = highlights(line, 0);

        assertContainsElements(highlights.keySet(), "SELECT", "'O''Reilly FROM'", "'it\\'s DELETE'", "/* JOIN */", "-- LIMIT");
        assertDoesntContain(highlights.keySet(), "ORDER", "GROUP", "FROM", "DELETE", "JOIN", "LIMIT");
    }

    public void testHighlightsThroughTheEndOfLongSql() {
        String line = sqlLine("[SQL 1 ms] SELECT " + "customer_lifetime_value, ".repeat(200) + "id FROM accounts WHERE id = 495");

        assertContainsElements(highlights(line, 80).keySet(), "SELECT", "FROM", "WHERE", "495");
    }

    public void testStillHighlightsLegacySqlOutput() {
        assertContainsElements(highlights("[SQL] 8 ms | SELECT 1\n", 7).keySet(), "[SQL]", "8 ms", "SELECT", "1");
    }

    public void testStillHighlightsPipeSeparatedSqlOutput() {
        String line = TIMESTAMP + " | " + THREAD + " | " + SOURCE
            + " | [SQL 42 ms | failed (java.sql.SQLException) | batch 1/2] SELECT 1\n";
        assertContainsElements(highlights(line, 27).keySet(), TIMESTAMP, THREAD, "[SQL", "42 ms",
            "failed (java.sql.SQLException)", "batch 1/2", "SELECT", "1");
    }

    public void testIgnoresRegularLogsAndNativeSourceFrames() {
        SqlConsoleHighlightFilter filter = new SqlConsoleHighlightFilter(getProject());
        for (String line : new String[] {
            "Application output: " + sqlLine("[SQL 8 ms] SELECT 1"),
            sqlLine("[SQL 8 ms] SELECT 1").replace(TIMESTAMP, "2026-11-27 14:30:21.87"),
            sqlLine("[worker\n1]", "[SQL 8 ms] SELECT 1"),
            sqlLine("[SQL fast ms] SELECT 1"),
            sqlLine("[SQL 8 ms]SELECT 1"),
            sqlLine("[SQL 8 ms] SELECT 1").replace(SOURCE, "service ready"),
            "[SQL] datasource initialized\n",
            "[SQL] fast ms | SELECT 1\n",
            "    at com.example.Service.findUsers(Service.java:42)\n"
        }) {
            assertNull(line, filter.applyFilter(line, 120 + line.length()));
        }
    }

    private static String sqlLine(String sql) {
        return sqlLine(THREAD, sql);
    }

    private static String sqlLine(String thread, String sql) {
        return TIMESTAMP + " " + thread + " " + SOURCE + " " + sql + "\n";
    }

    private Map<String, TextAttributes> highlights(String line, int offset) {
        SqlConsoleHighlightFilter filter = new SqlConsoleHighlightFilter(getProject());
        Filter.Result result = filter.applyFilter(line, offset + line.length());
        assertNotNull(result);
        assertEquals(Filter.NextAction.CONTINUE_FILTERING, result.getNextAction());
        Map<String, TextAttributes> highlights = new HashMap<>();
        int previousEnd = offset;
        for (Filter.ResultItem item : result.getResultItems()) {
            int start = item.getHighlightStartOffset();
            int end = item.getHighlightEndOffset();
            assertTrue(start >= previousEnd && end > start && end <= offset + line.length());
            String text = line.substring(start - offset, end - offset);
            assertFalse(text.contains("\n"));
            if (item.getHyperlinkInfo() == null) {
                TextAttributes attributes = item.getHighlightAttributes();
                assertNotNull(attributes);
                assertNotNull(attributes.getForegroundColor());
                highlights.put(text, attributes);
            } else {
                assertEquals(SOURCE_LOCATION, text);
                assertEquals(line.indexOf(SOURCE) + SOURCE.indexOf(SOURCE_LOCATION), start - offset);
            }
            previousEnd = end;
        }
        return highlights;
    }
}
