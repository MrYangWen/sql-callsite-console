package io.github.sqlcallsite.example;

import io.github.sqlcallsite.runtime.JdbcEvents;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SqlConsoleOutputTest {
    private static final String TIMESTAMP = "[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}\\.[0-9]{3}";

    @Test
    public void compactsMultilineSqlAndKeepsTheSourceInline() throws Exception {
        assertDisplays(
            "\r\n  SELECT id, ent_id, module_id, active_status, active_time, deleted, create_time, update_time\r\n"
                + "    FROM dyn_module_active\n        WHERE deleted = 0\n        AND ent_id = 495\n\t"
                + "AND module_id IN\n (\n 1\n , 2\n , 3\n , 5\n , 4\n , 6\n , 7\n , 8\n , 9\n , 11\n )\n ",
            "SELECT id, ent_id, module_id, active_status, active_time, deleted, create_time, update_time "
                + "FROM dyn_module_active WHERE deleted = 0 AND ent_id = 495 AND module_id IN (1, 2, 3, 5, 4, 6, 7, 8, 9, 11)"
        );
    }

    @Test
    public void preservesQuotedWhitespaceAndEscapesPhysicalLineBreaks() throws Exception {
        assertDisplays(
            "SELECT\n 'O\\'Reilly  x\r\n\t' ,\n 'it''s  ok', \"two  words\", `column``  name`, 'a\u2028b'",
            "SELECT 'O\\'Reilly  x\\r\\n\\t', 'it''s  ok', \"two  words\", `column``  name`, 'a\\u2028b'"
        );
    }

    @Test
    public void respectsSqlModesThatDisableBackslashEscapes() throws Exception {
        assertDisplays(new SqlModes(true, false), "SELECT 'ends\\',\n  'two  words'", "SELECT 'ends\\', 'two  words'");
        assertDisplays(new SqlModes(false, true), "SELECT \"ends\\\",\n  \"two  words\"", "SELECT \"ends\\\", \"two  words\"");
    }

    @Test
    public void keepsSqlAfterLineCommentsVisible() throws Exception {
        assertDisplays(
            "SELECT\n-- note with */ and /*\r\n 1--2,\n 5 # second\n FROM users /*+ hint('two  words')\n*/",
            "SELECT /* -- note with * / and / * */ 1--2, 5 /* # second */ FROM users /*+ hint('two  words')\\n*/"
        );
    }

    @Test
    public void preservesPipesInTheSqlBody() throws Exception {
        assertDisplays("SELECT 'a | b', 1 | 2, 0 || 1", "SELECT 'a | b', 1 | 2, 0 || 1");
    }

    @Test
    public void escapesThreadNamesWithoutAddingFieldsOrLines() throws Exception {
        Thread thread = Thread.currentThread();
        String originalName = thread.getName();
        try {
            thread.setName("后台 | [pool]\\worker\r\n\t\033\u2028\u2029\u0085");
            assertLogs(new SqlModes(false, false), false, "SELECT 1", null,
                "后台 \\| \\[pool\\]\\\\worker\\r\\n\\t\\u001b\\u2028\\u2029\\u0085", "] SELECT 1");
            thread.setName("");
            assertLogs(new SqlModes(false, false), false, "SELECT 2", null, "", "] SELECT 2");
        } finally {
            thread.setName(originalName);
        }
    }

    @Test
    public void usesOneTimestampAndCallsiteForAllEntriesOfAFailedBatch() throws Exception {
        assertLogs(new BatchStatement(), true, null, new SQLException(), Thread.currentThread().getName(),
            " failed (java.sql.SQLException) batch 1/2] UPDATE users SET active = 0",
            " failed (java.sql.SQLException) batch 2/2] UPDATE users SET active = 1");
    }

    private void assertDisplays(String original, String expected) throws Exception {
        assertDisplays(new SqlModes(false, false), original, expected);
    }

    private void assertDisplays(SqlModes statement, String original, String expected) throws Exception {
        assertLogs(statement, false, original, null, Thread.currentThread().getName(), "] " + expected);
    }

    private void assertLogs(Object statement, boolean batch, String original, Throwable failure, String threadName, String... expected)
        throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        PrintStream console = System.out;
        int sourceLine;
        JdbcEvents.configure("false:io.github.sqlcallsite.example");
        try (PrintStream capture = new PrintStream(buffer, true, "UTF-8")) {
            System.setOut(capture);
            sourceLine = new Throwable().getStackTrace()[0].getLineNumber() + 1;
            JdbcEvents.Execution execution = JdbcEvents.begin(statement, "com.mysql.cj.jdbc.StatementImpl", batch, original);
            JdbcEvents.finish(execution, failure);
        } finally {
            System.setOut(console);
            JdbcEvents.configure(null);
        }
        String output = buffer.toString("UTF-8");
        String[] lines = output.split("\\R", -1);
        assertEquals(output, expected.length + 1, lines.length);
        assertEquals("", lines[expected.length]);
        String source = getClass().getName() + ".assertLogs [SqlConsoleOutputTest.java:" + sourceLine + "]";
        Pattern header = Pattern.compile(TIMESTAMP + Pattern.quote(" [" + threadName + "] " + source + " [SQL ") + "[0-9]+ ms");
        String firstHeader = null;
        for (int index = 0; index < expected.length; index++) {
            Matcher matcher = header.matcher(lines[index]);
            assertTrue(lines[index], matcher.lookingAt());
            if (index == 0) {
                firstHeader = matcher.group();
            } else {
                assertEquals(firstHeader, matcher.group());
            }
            assertEquals(expected[index], lines[index].substring(matcher.end()));
        }
    }

    public static final class BatchStatement {
        public BatchStatement getQuery() {
            return this;
        }

        public List<String> getBatchedArgs() {
            return Arrays.asList("UPDATE users SET active = 0", "UPDATE users SET active = 1");
        }
    }

    public static final class SqlModes {
        private final boolean noBackslashEscapes;
        private final boolean ansiQuotes;

        private SqlModes(boolean noBackslashEscapes, boolean ansiQuotes) {
            this.noBackslashEscapes = noBackslashEscapes;
            this.ansiQuotes = ansiQuotes;
        }

        public SqlModes getSession() {
            return this;
        }

        public SqlModes getServerSession() {
            return this;
        }

        public boolean isNoBackslashEscapesSet() {
            return noBackslashEscapes;
        }

        public boolean useAnsiQuotedIdentifiers() {
            return ansiQuotes;
        }
    }
}
