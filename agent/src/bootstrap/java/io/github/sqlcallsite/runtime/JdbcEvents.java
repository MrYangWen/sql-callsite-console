package io.github.sqlcallsite.runtime;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

public final class JdbcEvents {
    private static final ThreadLocal<Boolean> ACTIVE = new ThreadLocal<>();
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss.SSS", Locale.ROOT);
    private static volatile TraceOptions options = TraceOptions.parse(null);

    private JdbcEvents() {
    }

    public static void configure(String arguments) {
        options = TraceOptions.parse(arguments);
    }

    public static Execution begin(Object statement, String driverType, boolean batch, String directSql) throws ReflectiveOperationException {
        if (ACTIVE.get() != null) {
            return null;
        }
        TraceOptions currentOptions = options;
        StackTraceElement source = currentOptions.callsite(Thread.currentThread().getStackTrace());
        JdbcDriverAdapter adapter = DriverAdapters.find(driverType);
        if (source == null || adapter == null) {
            return null;
        }

        ACTIVE.set(Boolean.TRUE);
        boolean started = false;
        try {
            List<String> queries = adapter.capture(statement, batch, directSql, currentOptions.showValues);
            if (queries.isEmpty()) {
                return null;
            }
            Execution execution = new Execution(queries, source, batch, System.nanoTime());
            started = true;
            return execution;
        } finally {
            if (!started) {
                ACTIVE.remove();
            }
        }
    }

    public static void finish(Execution execution, Throwable failure) {
        if (execution == null) {
            return;
        }
        try {
            long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - execution.started);
            StackTraceElement source = execution.source;
            StringBuilder header = new StringBuilder();
            TIMESTAMP.formatTo(LocalDateTime.now(), header);
            header.append(" | [");
            appendThreadName(header, Thread.currentThread().getName());
            header.append("] | ").append(source.getClassName()).append('.').append(source.getMethodName())
                .append(" [").append(source.getFileName()).append(':').append(source.getLineNumber()).append("] | [SQL ")
                .append(millis).append(" ms");
            if (failure != null) {
                header.append(" | failed (").append(failure.getClass().getName()).append(')');
            }

            StringBuilder message = new StringBuilder();
            int count = execution.queries.size();
            for (int index = 0; index < count; index++) {
                if (index > 0) {
                    message.append(System.lineSeparator());
                }
                message.append(header);
                if (execution.batch) {
                    message.append(" | batch ").append(index + 1).append('/').append(count);
                }
                message.append("] ").append(execution.queries.get(index));
            }
            System.out.println(message);
        } finally {
            ACTIVE.remove();
        }
    }

    private static void appendThreadName(StringBuilder output, String name) {
        for (int index = 0; index < name.length(); index++) {
            char character = name.charAt(index);
            switch (character) {
                case '\\':
                case '[':
                case ']':
                case '|':
                    output.append('\\').append(character);
                    break;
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

    public static final class Execution {
        private final List<String> queries;
        private final StackTraceElement source;
        private final boolean batch;
        private final long started;

        private Execution(List<String> queries, StackTraceElement source, boolean batch, long started) {
            this.queries = queries;
            this.source = source;
            this.batch = batch;
            this.started = started;
        }
    }
}
