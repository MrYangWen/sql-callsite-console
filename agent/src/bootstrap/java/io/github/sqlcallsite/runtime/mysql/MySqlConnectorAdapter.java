package io.github.sqlcallsite.runtime.mysql;

import io.github.sqlcallsite.runtime.JdbcDriverAdapter;

import java.lang.reflect.Method;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public final class MySqlConnectorAdapter implements JdbcDriverAdapter {
    private static final String UNAVAILABLE = "/* bound values unavailable */";
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();
    private static final ClassValue<ConcurrentMap<String, Method>> METHODS = new ClassValue<ConcurrentMap<String, Method>>() {
        @Override
        protected ConcurrentMap<String, Method> computeValue(Class<?> type) {
            return new ConcurrentHashMap<>();
        }
    };

    @Override
    public boolean supports(String className) {
        return className.startsWith("com.mysql.cj.jdbc.");
    }

    @Override
    public List<String> capture(Object statement, boolean batch, String directSql, boolean showValues) throws ReflectiveOperationException {
        if (directSql != null && !batch) {
            return Collections.singletonList(displaySql(statement, directSql));
        }
        Object query = invoke(statement, "getQuery");
        if (!batch) {
            PreparedSql prepared = new PreparedSql(statement, query, showValues);
            return Collections.singletonList(displaySql(statement, prepared.render(null)));
        }

        List<?> entries = (List<?>) invoke(query, "getBatchedArgs");
        if (entries == null || entries.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> result = new ArrayList<>(entries.size());
        PreparedSql prepared = null;
        for (Object entry : entries) {
            String sql;
            if (entry instanceof String) {
                sql = (String) entry;
            } else {
                if (prepared == null) {
                    prepared = new PreparedSql(statement, query, showValues);
                }
                sql = prepared.render(entry);
            }
            result.add(displaySql(statement, sql));
        }
        return result;
    }

    private static String displaySql(Object statement, String sql) {
        boolean backslashEscapes = true;
        boolean ansiQuotes = false;
        if (sql.indexOf('\\') >= 0) {
            try {
                Object serverSession = invoke(invoke(statement, "getSession"), "getServerSession");
                backslashEscapes = !Boolean.TRUE.equals(invoke(serverSession, "isNoBackslashEscapesSet"));
                ansiQuotes = Boolean.TRUE.equals(invoke(serverSession, "useAnsiQuotedIdentifiers"));
            } catch (ReflectiveOperationException | RuntimeException ignored) {
            }
        }
        return MySqlConsoleSql.format(sql, backslashEscapes, ansiQuotes);
    }

    private static String literal(Object binding, Charset charset) {
        try {
            if (!Boolean.TRUE.equals(invoke(binding, "isSet"))) {
                return "? /* not bound */";
            }
            if (Boolean.TRUE.equals(invoke(binding, "isNull"))) {
                return "NULL";
            }
            if (Boolean.TRUE.equals(invoke(binding, "isStream"))) {
                return "? /* stream or LOB */";
            }
            Object value = invoke(binding, "getValue");
            if (value instanceof byte[]) {
                StringBuilder hex = new StringBuilder("X'");
                for (byte current : (byte[]) value) {
                    hex.append(HEX[(current & 0xFF) >>> 4]).append(HEX[current & 0xF]);
                }
                return hex.append('\'').toString();
            }
            byte[] encoded = (byte[]) invoke(binding, "getByteValue");
            if (encoded != null) {
                return new String(encoded, charset);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        return "? " + UNAVAILABLE;
    }

    private static Object invoke(Object receiver, String name) throws ReflectiveOperationException {
        Class<?> type = receiver.getClass();
        ConcurrentMap<String, Method> methods = METHODS.get(type);
        Method method = methods.get(name);
        if (method == null) {
            method = type.getMethod(name);
            methods.putIfAbsent(name, method);
        }
        return method.invoke(receiver);
    }

    private static Charset charset(Object statement) throws ReflectiveOperationException {
        Object session = invoke(statement, "getSession");
        Object properties = invoke(session, "getPropertySet");
        Object property = properties.getClass().getMethod("getStringProperty", String.class).invoke(properties, "characterEncoding");
        String encoding = (String) invoke(property, "getValue");
        return encoding == null ? Charset.defaultCharset() : Charset.forName(encoding);
    }

    private static final class PreparedSql {
        private final Object query;
        private final String original;
        private final boolean showValues;
        private final byte[][] parts;
        private final Charset charset;

        private PreparedSql(Object statement, Object query, boolean showValues) throws ReflectiveOperationException {
            this.query = query;
            this.original = (String) invoke(query, "getOriginalSql");
            this.showValues = showValues;
            byte[][] sqlParts = null;
            Charset sqlCharset = null;
            if (showValues) {
                try {
                    sqlCharset = charset(statement);
                    sqlParts = (byte[][]) invoke(invoke(query, "getQueryInfo"), "getStaticSqlParts");
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                }
            }
            parts = sqlParts;
            charset = sqlCharset;
        }

        private String render(Object batchBindings) {
            if (!showValues) {
                return original;
            }
            if (parts != null) {
                try {
                    Object bindings = batchBindings == null ? invoke(query, "getQueryBindings") : batchBindings;
                    Object[] values = (Object[]) invoke(bindings, "getBindValues");
                    if (parts.length == values.length + 1) {
                        StringBuilder sql = new StringBuilder(original.length());
                        for (int index = 0; index < values.length; index++) {
                            sql.append(new String(parts[index], charset)).append(literal(values[index], charset));
                        }
                        return sql.append(new String(parts[values.length], charset)).toString();
                    }
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                }
            }
            return original + " " + UNAVAILABLE;
        }
    }
}
