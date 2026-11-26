package io.github.sqlcallsite.agent;

import io.github.sqlcallsite.runtime.DriverAdapters;
import io.github.sqlcallsite.runtime.JdbcEvents;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.Advice;

import java.lang.instrument.Instrumentation;

import static net.bytebuddy.matcher.ElementMatchers.hasSuperType;
import static net.bytebuddy.matcher.ElementMatchers.isInterface;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.isStatic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.not;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

public final class SqlAgent {
    private SqlAgent() {
    }

    public static void premain(String arguments, Instrumentation instrumentation) {
        try {
            JdbcEvents.configure(arguments);
            new AgentBuilder.Default()
                .disableClassFormatChanges()
                .with(AgentBuilder.Listener.StreamWriting.toSystemError().withErrorsOnly())
                .type(type -> DriverAdapters.supports(type.getName()))
                .and(not(isInterface()).and(hasSuperType(named("java.sql.Statement"))))
                .transform((builder, type, loader, module, domain) -> builder.visit(Advice.to(ExecuteAdvice.class).on(
                    isPublic().and(not(isStatic()))
                        .and(namedOneOf("execute", "executeQuery", "executeUpdate", "executeLargeUpdate", "executeBatch", "executeLargeBatch"))
                        .and(takesArguments(0).or(takesArgument(0, String.class)))
                )))
                .installOn(instrumentation);
        } catch (RuntimeException | LinkageError exception) {
            System.err.println("[SQL Callsite Console] Could not install the agent: " + exception.getClass().getName());
        }
    }
}
