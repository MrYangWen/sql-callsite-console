package io.github.sqlcallsite.runtime;

import io.github.sqlcallsite.runtime.mysql.MySqlConnectorAdapter;

public final class DriverAdapters {
    private static final JdbcDriverAdapter[] ADAPTERS = {new MySqlConnectorAdapter()};

    private DriverAdapters() {
    }

    public static boolean supports(String className) {
        return find(className) != null;
    }

    static JdbcDriverAdapter find(String className) {
        for (JdbcDriverAdapter adapter : ADAPTERS) {
            if (adapter.supports(className)) {
                return adapter;
            }
        }
        return null;
    }
}
