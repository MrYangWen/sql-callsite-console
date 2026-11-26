package io.github.sqlcallsite.runtime;

import java.util.List;

public interface JdbcDriverAdapter {
    boolean supports(String className);

    List<String> capture(Object statement, boolean batch, String directSql, boolean showValues) throws ReflectiveOperationException;
}
