package io.github.sqlcallsite.example;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.Arrays;
import java.util.Properties;
import java.util.regex.Pattern;

public final class AgentSmokeTest {
    private static final String TEMPLATE = "SELECT ? AS n, '?' AS literal, ? AS label /* ignored ? */, ? AS nil, ? AS payload";
    private static final String INSERT = "INSERT INTO sql_callsite_smoke (id, label) VALUES (?, ?)";
    private static final String TEXT = "O'Reilly 测试";
    private static final String DIRECT = "SELECT 42 AS direct_probe";
    private static final String FAILING = "SELECT missing_sql_callsite_column";
    private static final byte[] PAYLOAD = {0, 0x1A, (byte) 0xFF};

    private AgentSmokeTest() {
    }

    public static void main(String[] arguments) throws Exception {
        String url = System.getenv("SQL_CALLSITE_TEST_JDBC_URL");
        require(url != null && !url.isEmpty(), "Set SQL_CALLSITE_TEST_JDBC_URL to a disposable database before running this test.");
        boolean showValues = Boolean.parseBoolean(arguments[0]);
        for (boolean serverPrepared : new boolean[]{false, true}) {
            Properties properties = new Properties();
            properties.setProperty("user", System.getenv().getOrDefault("SQL_CALLSITE_TEST_USER", "root"));
            properties.setProperty("password", System.getenv().getOrDefault("SQL_CALLSITE_TEST_PASSWORD", ""));
            properties.setProperty("useServerPrepStmts", Boolean.toString(serverPrepared));
            properties.setProperty("rewriteBatchedStatements", "true");
            try (Connection connection = DriverManager.getConnection(url, properties)) {
                exercise(connection, showValues);
            }
        }
        System.out.println("Agent smoke test passed (showValues=" + showValues + ", client and server prepared statements).");
    }

    private static void exercise(Connection connection, boolean showValues) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        PrintStream console = System.out;
        int directLine;
        int preparedLine;
        int batchLine;
        int directBatchLine;
        int failureLine;
        int streamLine;

        try (PrintStream capture = new PrintStream(buffer, true, "UTF-8"); Statement statement = connection.createStatement()) {
            System.setOut(capture);
            statement.execute("CREATE TEMPORARY TABLE sql_callsite_smoke (id INT PRIMARY KEY, label VARCHAR(100))");

            directLine = nextLine();
            try (ResultSet result = statement.executeQuery(DIRECT)) {
                require(result.next() && result.getInt(1) == 42, "Direct query returned the wrong result");
            }

            try (PreparedStatement prepared = connection.prepareStatement(TEMPLATE)) {
                prepared.setInt(1, 7);
                prepared.setString(2, TEXT);
                prepared.setNull(3, Types.INTEGER);
                prepared.setBytes(4, PAYLOAD);
                preparedLine = nextLine();
                try (ResultSet result = prepared.executeQuery()) {
                    require(result.next() && TEXT.equals(result.getString("label")) && result.getObject("nil") == null
                        && Arrays.equals(PAYLOAD, result.getBytes("payload")), "Tracing changed a prepared statement result");
                }
            }

            try (PreparedStatement insert = connection.prepareStatement(INSERT)) {
                insert.setInt(1, 1);
                insert.setString(2, "batch_first");
                insert.addBatch();
                insert.setInt(1, 2);
                insert.setString(2, "batch_second");
                insert.addBatch();
                insert.clearParameters();
                batchLine = nextLine();
                require(insert.executeLargeBatch().length == 2, "Expected two prepared batch entries");
                require(insert.executeLargeBatch().length == 0, "Expected the batch to be cleared by the driver");
            }

            statement.addBatch("INSERT INTO sql_callsite_smoke VALUES (3, 'discarded_batch')");
            statement.clearBatch();
            statement.addBatch("INSERT INTO sql_callsite_smoke VALUES (3, 'direct_batch')");
            statement.addBatch("INSERT INTO sql_callsite_smoke VALUES (4, 'direct_batch_two')");
            directBatchLine = nextLine();
            require(statement.executeBatch().length == 2, "Expected two direct batch entries");

            try (PreparedStatement stream = connection.prepareStatement("SELECT ? AS stream_probe")) {
                stream.setBinaryStream(1, new ByteArrayInputStream(PAYLOAD), PAYLOAD.length);
                streamLine = nextLine();
                try (ResultSet result = stream.executeQuery()) {
                    require(result.next() && Arrays.equals(PAYLOAD, result.getBytes(1)), "Tracing consumed a bound stream");
                }
            }

            failureLine = nextLine() + 1;
            try {
                statement.executeQuery(FAILING);
                throw new AssertionError("The invalid query should fail");
            } catch (SQLException expected) {
                require(expected.getSQLState() != null, "Expected the original SQL exception");
            }
        } finally {
            System.setOut(console);
        }

        String output = buffer.toString("UTF-8");
        console.print(output);
        require(hasLog(output, directLine, "", DIRECT), "Missing direct SQL or source line");
        require(hasLog(output, failureLine, " \\| failed \\(java\\.sql\\.[^)]+\\)", FAILING), "Missing failed SQL or source line");
        require(hasLog(output, directBatchLine, " \\| batch 1/2", "INSERT INTO sql_callsite_smoke VALUES (3, 'direct_batch')")
            && hasLog(output, directBatchLine, " \\| batch 2/2", "INSERT INTO sql_callsite_smoke VALUES (4, 'direct_batch_two')")
            && !output.contains("discarded_batch"), "Incorrect direct batch output or source line");
        require(count(output, " | batch ") == 4, "Expected each batch entry once");

        if (showValues) {
            String normalized = output.replace("O\\'Reilly", "O''Reilly");
            require(hasLog(normalized, preparedLine, "",
                "SELECT 7 AS n, '?' AS literal, 'O''Reilly 测试' AS label /* ignored ? */, NULL AS nil, X'001AFF' AS payload"),
                "Wrong prepared SQL or source line");
            require(hasLog(output, batchLine, " \\| batch 1/2", "INSERT INTO sql_callsite_smoke (id, label) VALUES (1, 'batch_first')")
                && hasLog(output, batchLine, " \\| batch 2/2", "INSERT INTO sql_callsite_smoke (id, label) VALUES (2, 'batch_second')"),
                "Prepared batch binding snapshots or line are incorrect");
            require(hasLog(output, streamLine, "", "SELECT ? /* stream or LOB */ AS stream_probe"), "Missing stream marker");
        } else {
            require(hasLog(output, preparedLine, "", TEMPLATE) && hasLog(output, batchLine, " \\| batch 1/2", INSERT)
                && hasLog(output, batchLine, " \\| batch 2/2", INSERT) && hasLog(output, streamLine, "", "SELECT ? AS stream_probe"),
                "Missing redacted template or source line");
            require(!output.contains("Reilly") && !output.contains("001AFF") && !output.contains("batch_first") && !output.contains("batch_second"),
                "Bound values leaked while value display was disabled");
        }
    }

    private static int nextLine() {
        return new Throwable().getStackTrace()[1].getLineNumber() + 1;
    }

    private static boolean hasLog(String output, int line, String metadata, String sql) {
        String source = AgentSmokeTest.class.getName() + ".exercise [AgentSmokeTest.java:" + line + "]";
        String timestamp = "[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}\\.[0-9]{3}";
        return Pattern.compile("^" + timestamp + Pattern.quote(" | [main] | " + source + " | [SQL ")
            + "[0-9]+ ms" + metadata + Pattern.quote("] " + sql) + "$", Pattern.MULTILINE).matcher(output).find();
    }

    private static int count(String text, String sought) {
        int total = 0;
        for (int offset = text.indexOf(sought); offset >= 0; offset = text.indexOf(sought, offset + sought.length())) {
            total++;
        }
        return total;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
