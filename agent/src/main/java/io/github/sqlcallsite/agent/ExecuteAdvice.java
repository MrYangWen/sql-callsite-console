package io.github.sqlcallsite.agent;

import io.github.sqlcallsite.runtime.JdbcEvents;
import net.bytebuddy.asm.Advice;

public final class ExecuteAdvice {
    private ExecuteAdvice() {
    }

    @Advice.OnMethodEnter(suppress = Throwable.class)
    public static JdbcEvents.Execution enter(
        @Advice.This Object statement,
        @Advice.Origin("#t") String driverType,
        @Advice.Origin("#m") String method,
        @Advice.Argument(value = 0, optional = true) String sql
    ) throws ReflectiveOperationException {
        return JdbcEvents.begin(statement, driverType, method.endsWith("Batch"), sql);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class)
    public static void exit(@Advice.Enter JdbcEvents.Execution execution, @Advice.Thrown Throwable failure) {
        JdbcEvents.finish(execution, failure);
    }
}
