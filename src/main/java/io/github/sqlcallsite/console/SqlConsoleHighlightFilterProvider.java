package io.github.sqlcallsite.console;

import com.intellij.execution.filters.ConsoleFilterProviderEx;
import com.intellij.execution.filters.Filter;
import com.intellij.openapi.project.Project;
import com.intellij.psi.search.GlobalSearchScope;
import org.jetbrains.annotations.NotNull;

public final class SqlConsoleHighlightFilterProvider implements ConsoleFilterProviderEx {
    @Override
    public Filter @NotNull [] getDefaultFilters(@NotNull Project project) {
        return new Filter[] { new SqlConsoleHighlightFilter(project) };
    }

    @Override
    public Filter @NotNull [] getDefaultFilters(@NotNull Project project, @NotNull GlobalSearchScope searchScope) {
        return new Filter[] { new SqlConsoleHighlightFilter(project, searchScope) };
    }
}
