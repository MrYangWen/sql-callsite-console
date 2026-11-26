package io.github.sqlcallsite.runtime;

import java.util.List;
import java.util.concurrent.TimeUnit;

public final class JdbcEvents {
    private static final ThreadLocal<Boolean> ACTIVE = new ThreadLocal<>();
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
            StringBuilder message = new StringBuilder();
            for (int index = 0; index < execution.queries.size(); index++) {
                message.append("[SQL] ").append(millis).append(" ms | ");
                if (failure != null) {
                    message.append("failed (").append(failure.getClass().getName()).append(") | ");
                }
                if (execution.batch) {
                    message.append("batch ").append(index + 1).append('/').append(execution.queries.size()).append(" | ");
                }
                message.append(execution.queries.get(index)).append('\n');
            }
            StackTraceElement source = execution.source;
            message.append("    at ").append(source.getClassName()).append('.').append(source.getMethodName())
                .append('(').append(source.getFileName()).append(':').append(source.getLineNumber()).append(')');
            System.out.println(message);
        } finally {
            ACTIVE.remove();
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
