package io.github.sqlcallsite.runtime;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class TraceOptionsTest {
    @Test
    public void usesNearestMatchingFrameWithASourceLine() {
        StackTraceElement business = frame("com.example.inventory.Dao", 42);
        StackTraceElement entry = frame("org.app.Main", 8);
        TraceOptions options = TraceOptions.parse("true:com.example,org.app");

        assertTrue(options.showValues);
        assertSame(business, options.callsite(new StackTraceElement[]{
            frame("com.mysql.cj.jdbc.StatementImpl", 123),
            frame("com.examplex.Other", 10),
            frame("com.example.inventory.Generated", -1),
            business,
            entry
        }));
    }

    @Test
    public void requiresOptInForValuesAndDoesNotGuessAnUnrelatedFrame() {
        TraceOptions options = TraceOptions.parse("yes:com.example");

        assertFalse(options.showValues);
        assertNull(options.callsite(new StackTraceElement[]{frame("org.other.Main", 10)}));
    }

    @Test
    public void handlesTheUnnamedMainClassPackage() {
        StackTraceElement unnamed = frame("Application", 19);

        assertSame(unnamed, TraceOptions.parse("false:").callsite(new StackTraceElement[]{frame("org.lib.Helper", 3), unnamed}));
    }

    private static StackTraceElement frame(String className, int line) {
        return new StackTraceElement(className, "invoke", "Fixture.java", line);
    }
}
