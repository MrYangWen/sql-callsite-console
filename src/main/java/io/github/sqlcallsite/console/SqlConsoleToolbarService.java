package io.github.sqlcallsite.console;

import com.intellij.execution.RunnerAndConfigurationSettings;
import com.intellij.execution.application.ApplicationConfiguration;
import com.intellij.execution.impl.ExecutionManagerImpl;
import com.intellij.execution.ui.RunContentDescriptor;
import com.intellij.execution.ui.RunnerLayoutUi;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

@Service(Service.Level.PROJECT)
public final class SqlConsoleToolbarService implements Disposable {
    static final String TOOLBAR_PLACE = "SqlCallsiteConsole.Toolbar";
    private static final String NATIVE_TOOLBAR_PLACE = "RunnerContentUI.topRightToolbar";
    private final Project project;
    private final Map<RunnerLayoutUi, ToolbarInstallation> installations = new IdentityHashMap<>();
    private volatile boolean disposed;

    public SqlConsoleToolbarService(Project project) {
        this.project = project;
    }

    void refreshLater() {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (!disposed && !project.isDisposed()) {
                refresh();
            }
        }, ModalityState.nonModal(), project.getDisposed());
    }

    void refresh() {
        ExecutionManagerImpl manager = ExecutionManagerImpl.getInstanceIfCreated(project);
        if (manager == null || disposed || project.isDisposed()) {
            return;
        }
        for (RunContentDescriptor descriptor : manager.getDescriptors(settings -> true)) {
            ApplicationConfiguration configuration = configurationFor(project, descriptor);
            if (configuration != null) {
                install(descriptor, configuration);
            }
        }
    }

    static @Nullable ApplicationConfiguration configurationFor(Project project, RunContentDescriptor descriptor) {
        ExecutionManagerImpl manager = ExecutionManagerImpl.getInstanceIfCreated(project);
        if (manager != null) {
            for (RunnerAndConfigurationSettings settings : manager.getConfigurations(descriptor)) {
                if (settings.getConfiguration() instanceof ApplicationConfiguration application
                    && SqlRunConfigurationExtension.isLocal(application)) {
                    return application;
                }
            }
        }
        return null;
    }

    void install(RunContentDescriptor descriptor, ApplicationConfiguration configuration) {
        RunnerLayoutUi ui = descriptor.getRunnerLayoutUi();
        if (disposed || project.isDisposed() || ui == null || ui.isDisposed()) {
            return;
        }
        ToolbarInstallation existing = installations.get(ui);
        if (existing != null) {
            if (existing.descriptor == descriptor && existing.configuration == configuration && findToolbar(ui, TOOLBAR_PLACE) != null) {
                return;
            }
            Disposer.dispose(existing);
        }
        ActionToolbar previous = findToolbar(ui, NATIVE_TOOLBAR_PLACE);
        ActionGroup previousActions = previous == null ? new DefaultActionGroup() : previous.getActionGroup();
        ToolbarInstallation installation = new ToolbarInstallation(descriptor, ui, configuration, previousActions);
        if (!Disposer.tryRegister(descriptor, installation)) {
            return;
        }
        installations.put(ui, installation);
        ui.getOptions().setTopRightToolbar(new DefaultActionGroup(previousActions, new SqlConsoleOptionsAction(configuration)), TOOLBAR_PLACE);
        ui.updateActionsNow();
    }

    private static @Nullable ActionToolbar findToolbar(RunnerLayoutUi ui, String place) {
        return UIUtil.uiTraverser(ui.getComponent()).filter(ActionToolbar.class)
            .filter(toolbar -> place.equals(toolbar.getPlace())).first();
    }

    @Override
    public void dispose() {
        disposed = true;
        Runnable cleanup = () -> {
            for (ToolbarInstallation installation : List.copyOf(installations.values())) {
                Disposer.dispose(installation);
            }
            installations.clear();
        };
        Application application = ApplicationManager.getApplication();
        if (application.isDispatchThread()) {
            cleanup.run();
        } else {
            application.invokeAndWait(cleanup, ModalityState.any());
        }
    }

    private final class ToolbarInstallation implements Disposable {
        private final RunContentDescriptor descriptor;
        private final RunnerLayoutUi ui;
        private final ApplicationConfiguration configuration;
        private final ActionGroup previousActions;

        private ToolbarInstallation(RunContentDescriptor descriptor, RunnerLayoutUi ui, ApplicationConfiguration configuration,
                                    ActionGroup previousActions) {
            this.descriptor = descriptor;
            this.ui = ui;
            this.configuration = configuration;
            this.previousActions = previousActions;
        }

        @Override
        public void dispose() {
            installations.remove(ui);
            if (!ui.isDisposed() && findToolbar(ui, TOOLBAR_PLACE) != null) {
                ui.getOptions().setTopRightToolbar(previousActions, NATIVE_TOOLBAR_PLACE);
                ui.updateActionsNow();
            }
        }
    }
}
