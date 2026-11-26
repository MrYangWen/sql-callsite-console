package io.github.sqlcallsite.example;

import io.github.sqlcallsite.runtime.JdbcEvents;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.regex.Pattern;

import static org.junit.Assert.assertTrue;

public class SqlConsoleOutputTest {
    @Test
    public void compactsMultilineSqlAndKeepsTheSourceOnItsOwnLine() throws Exception {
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

    private void assertDisplays(String original, String expected) throws Exception {
        assertDisplays(new SqlModes(false, false), original, expected);
    }

    private void assertDisplays(SqlModes statement, String original, String expected) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        PrintStream console = System.out;
        int sourceLine;
        JdbcEvents.configure("false:io.github.sqlcallsite.example");
        try (PrintStream capture = new PrintStream(buffer, true, "UTF-8")) {
            System.setOut(capture);
            sourceLine = new Throwable().getStackTrace()[0].getLineNumber() + 1;
            JdbcEvents.Execution execution = JdbcEvents.begin(statement, "com.mysql.cj.jdbc.StatementImpl", false, original);
            JdbcEvents.finish(execution, null);
        } finally {
            System.setOut(console);
            JdbcEvents.configure(null);
        }
        String output = buffer.toString("UTF-8");
        String source = "    at " + getClass().getName() + ".assertDisplays(SqlConsoleOutputTest.java:" + sourceLine + ")";
        assertTrue(output, output.matches("\\[SQL\\] \\d+ ms \\| " + Pattern.quote(expected + "\n" + source + System.lineSeparator())));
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
