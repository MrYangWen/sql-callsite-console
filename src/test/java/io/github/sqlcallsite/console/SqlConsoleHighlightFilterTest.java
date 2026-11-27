package io.github.sqlcallsite.console;

import com.intellij.execution.filters.Filter;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.testFramework.LightPlatformTestCase;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertNotEquals;

public final class SqlConsoleHighlightFilterTest extends LightPlatformTestCase {
    private final SqlConsoleHighlightFilter filter = new SqlConsoleHighlightFilter();

    public void testHighlightsSqlAndMetadataAtDocumentOffsets() {
        String line = "[SQL] 8 ms | SeLeCt account_id FROM accounts WHERE account_id = 495 AND name = 'Alice'\n";

        Map<String, TextAttributes> highlights = highlights(line, 121);

        assertContainsElements(highlights.keySet(), "[SQL]", "8 ms", "SeLeCt", "FROM", "WHERE", "495", "AND", "'Alice'");
        assertNotEquals(highlights.get("SeLeCt").getForegroundColor(), highlights.get("'Alice'").getForegroundColor());
    }

    public void testDistinguishesFailureAndBatchMarkersFromSql() {
        String line = "[SQL] 42 ms | failed (java.sql.SQLException) | batch 1/2 | UPDATE accounts SET enabled = 0\n";

        Map<String, TextAttributes> highlights = highlights(line, 0);

        assertContainsElements(highlights.keySet(), "[SQL]", "42 ms", "failed (java.sql.SQLException)", "batch 1/2", "UPDATE", "SET", "0");
        assertNotEquals(highlights.get("[SQL]").getForegroundColor(), highlights.get("failed (java.sql.SQLException)").getForegroundColor());
    }

    public void testDoesNotHighlightKeywordsInsideQuotesAndComments() {
        String line = "[SQL] 0 ms | SELECT `ORDER`, \"GROUP\", 'O''Reilly FROM', 'it\\'s DELETE' /* JOIN */ -- LIMIT\n";

        Map<String, TextAttributes> highlights = highlights(line, 0);

        assertContainsElements(highlights.keySet(), "SELECT", "'O''Reilly FROM'", "'it\\'s DELETE'", "/* JOIN */", "-- LIMIT");
        assertDoesntContain(highlights.keySet(), "ORDER", "GROUP", "FROM", "DELETE", "JOIN", "LIMIT");
    }

    public void testHighlightsThroughTheEndOfLongSql() {
        String line = "[SQL] 1 ms | SELECT " + "customer_lifetime_value, ".repeat(200) + "id FROM accounts WHERE id = 495\n";

        assertContainsElements(highlights(line, 80).keySet(), "SELECT", "FROM", "WHERE", "495");
    }

    public void testIgnoresRegularLogsAndNativeSourceFrames() {
        for (String line : new String[] {
            "Application output: [SQL] 8 ms | SELECT 1\n",
            "[SQL] datasource initialized\n",
            "[SQL] fast ms | SELECT 1\n",
            "[SQL] 8 ms| SELECT 1\n",
            "    at com.example.Service.findUsers(Service.java:42)\n"
        }) {
            assertNull(line, filter.applyFilter(line, 120 + line.length()));
        }
    }

    private Map<String, TextAttributes> highlights(String line, int offset) {
        Filter.Result result = filter.applyFilter(line, offset + line.length());
        assertNotNull(result);
        assertEquals(Filter.NextAction.CONTINUE_FILTERING, result.getNextAction());
        Map<String, TextAttributes> highlights = new HashMap<>();
        int previousEnd = offset;
        for (Filter.ResultItem item : result.getResultItems()) {
            int start = item.getHighlightStartOffset();
            int end = item.getHighlightEndOffset();
            assertTrue(start >= previousEnd && end > start && end <= offset + line.length());
            assertNull(item.getHyperlinkInfo());
            TextAttributes attributes = item.getHighlightAttributes();
            assertNotNull(attributes);
            assertNotNull(attributes.getForegroundColor());
            String text = line.substring(start - offset, end - offset);
            assertFalse(text.contains("\n"));
            highlights.put(text, attributes);
            previousEnd = end;
        }
        return highlights;
    }
}
