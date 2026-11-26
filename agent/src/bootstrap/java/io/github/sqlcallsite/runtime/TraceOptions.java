package io.github.sqlcallsite.runtime;

final class TraceOptions {
    final boolean showValues;
    private final String[] packages;

    private TraceOptions(boolean showValues, String[] packages) {
        this.showValues = showValues;
        this.packages = packages;
    }

    static TraceOptions parse(String arguments) {
        String[] options = arguments == null ? new String[0] : arguments.split(":", 2);
        boolean showValues = options.length > 0 && "true".equals(options[0]);
        String[] packages = options.length > 1 ? options[1].split(",", -1) : new String[]{""};
        return new TraceOptions(showValues, packages);
    }

    StackTraceElement callsite(StackTraceElement[] stack) {
        for (StackTraceElement frame : stack) {
            String type = frame.getClassName();
            if (frame.getLineNumber() <= 0 || frame.getFileName() == null || DriverAdapters.supports(type)
                || type.startsWith("io.github.sqlcallsite.runtime.") || type.startsWith("io.github.sqlcallsite.agent.")) {
                continue;
            }
            for (String packageName : packages) {
                if (packageName.isEmpty() ? type.indexOf('.') < 0 : type.startsWith(packageName + ".")) {
                    return frame;
                }
            }
        }
        return null;
    }
}
