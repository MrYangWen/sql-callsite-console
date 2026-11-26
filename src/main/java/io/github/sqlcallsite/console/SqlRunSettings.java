package io.github.sqlcallsite.console;

import java.util.Arrays;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

record SqlRunSettings(boolean showValues, String packages) {
    static final SqlRunSettings DEFAULT = new SqlRunSettings(true, "");
    private static final String IDENTIFIER = "\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*";
    private static final Pattern PACKAGE = Pattern.compile(IDENTIFIER + "(?:\\." + IDENTIFIER + ")*");

    static String normalizePackages(String text) {
        if (text.isBlank()) {
            return "";
        }
        return Arrays.stream(text.split(",", -1)).map(String::strip).map(packageName -> {
            if (!PACKAGE.matcher(packageName).matches() || packageName.codePoints().anyMatch(Character::isIdentifierIgnorable)) {
                throw new IllegalArgumentException("Enter comma-separated Java packages, for example com.example.app, com.example.service.");
            }
            return packageName;
        }).distinct().collect(Collectors.joining(","));
    }

    String agentOptions(String mainClass) {
        String roots = packages;
        if (roots.isEmpty() && mainClass != null && mainClass.contains(".")) {
            roots = mainClass.substring(0, mainClass.lastIndexOf('.'));
        }
        return showValues + ":" + roots;
    }
}
