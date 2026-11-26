package io.github.sqlcallsite.console;

import com.intellij.execution.DefaultExecutionTarget;
import com.intellij.execution.ExecutionListener;
import com.intellij.execution.Executor;
import com.intellij.execution.RunnerAndConfigurationSettings;
import com.intellij.execution.application.ApplicationConfiguration;
import com.intellij.execution.executors.DefaultDebugExecutor;
import com.intellij.execution.executors.DefaultRunExecutor;
import com.intellij.execution.impl.ExecutionManagerImpl;
import com.intellij.execution.process.ProcessHandler;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.execution.ui.RunContentDescriptor;
import com.intellij.execution.ui.RunContentWithExecutorListener;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

public final class SqlConsoleToolbarListener implements ExecutionListener, RunContentWithExecutorListener {
    private final Project project;

    public SqlConsoleToolbarListener(Project project) {
        this.project = project;
    }

    @Override
    public void processStarted(@NotNull String executorId, @NotNull ExecutionEnvironment environment, @NotNull ProcessHandler handler) {
        if ((!DefaultRunExecutor.EXECUTOR_ID.equals(executorId) && !DefaultDebugExecutor.EXECUTOR_ID.equals(executorId))
            || !DefaultExecutionTarget.INSTANCE.equals(environment.getExecutionTarget())
            || !(environment.getRunProfile() instanceof ApplicationConfiguration application)
            || !SqlRunConfigurationExtension.isLocal(application)) {
            return;
        }
        RunnerAndConfigurationSettings settings = environment.getRunnerAndConfigurationSettings();
        ApplicationConfiguration configuration = settings != null && settings.getConfiguration() instanceof ApplicationConfiguration saved
            ? saved : application;
        SqlConsoleToolbarService toolbar = project.getService(SqlConsoleToolbarService.class);
        Runnable install = () -> {
            if (!project.isDisposed()) {
                RunContentDescriptor descriptor = environment.getContentToReuse();
                if (descriptor == null || descriptor.getProcessHandler() != handler) {
                    descriptor = ExecutionManagerImpl.getInstance(project).getDescriptors(saved -> true).stream()
                        .filter(content -> content.getProcessHandler() == handler).findFirst().orElse(null);
                }
                if (descriptor != null) {
                    toolbar.install(descriptor, configuration);
                }
            }
        };
        Application ide = ApplicationManager.getApplication();
        if (ide.isDispatchThread()) {
            install.run();
        } else {
            ide.invokeLater(install, ModalityState.nonModal(), project.getDisposed());
        }
    }

    @Override
    public void contentSelected(@NotNull RunContentDescriptor descriptor, @NotNull Executor executor) {
        project.getService(SqlConsoleToolbarService.class).refreshLater();
    }
}
