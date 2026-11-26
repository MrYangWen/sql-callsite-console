package io.github.sqlcallsite.console;

import com.intellij.execution.RunManager;
import com.intellij.execution.RunnerAndConfigurationSettings;
import com.intellij.execution.application.ApplicationConfiguration;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.execution.ui.RunContentDescriptor;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ExecutionDataKeys;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.SimpleListCellRenderer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JList;
import java.util.List;

public final class SqlConsoleOptionsAction extends DumbAwareAction {
    private final ApplicationConfiguration configuration;

    public SqlConsoleOptionsAction() {
        this(null);
    }

    SqlConsoleOptionsAction(@Nullable ApplicationConfiguration configuration) {
        super("SQL Log Options", "Configure bound parameter values and business packages", AllIcons.General.Settings);
        this.configuration = configuration;
        getTemplatePresentation().putClientProperty(ActionUtil.SHOW_TEXT_IN_TOOLBAR, true);
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        Project project = event.getProject();
        event.getPresentation().setEnabled(project != null && !project.isDisposed());
    }

    @Nullable ApplicationConfiguration configurationFor(AnActionEvent event) {
        if (configuration != null) {
            return configuration;
        }
        Project project = event.getProject();
        if (project == null) {
            return null;
        }
        RunContentDescriptor descriptor = event.getData(ExecutionDataKeys.RUN_CONTENT_DESCRIPTOR);
        if (descriptor != null) {
            return SqlConsoleToolbarService.configurationFor(project, descriptor);
        }
        ExecutionEnvironment environment = event.getData(ExecutionDataKeys.EXECUTION_ENVIRONMENT);
        RunnerAndConfigurationSettings settings = environment == null ? null : environment.getRunnerAndConfigurationSettings();
        if (settings != null && settings.getConfiguration() instanceof ApplicationConfiguration application
            && SqlRunConfigurationExtension.isLocal(application)) {
            return application;
        }
        return null;
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        Project project = event.getProject();
        if (project == null || project.isDisposed()) {
            return;
        }
        ApplicationConfiguration application = configurationFor(event);
        if (application != null) {
            new SqlConsoleSettingsDialog(application).show();
            return;
        }
        List<ApplicationConfiguration> configurations = RunManager.getInstance(project).getAllConfigurationsList().stream()
            .filter(ApplicationConfiguration.class::isInstance).map(ApplicationConfiguration.class::cast)
            .filter(SqlRunConfigurationExtension::isLocal).toList();
        if (configurations.isEmpty()) {
            Messages.showInfoMessage(project, "Create a local Java Application or Spring Boot run configuration first.", "SQL Log Options");
        } else if (configurations.size() == 1) {
            new SqlConsoleSettingsDialog(configurations.getFirst()).show();
        } else {
            JBPopupFactory.getInstance().createPopupChooserBuilder(configurations)
                .setTitle("SQL Log Options: Select Application")
                .setRenderer(new SimpleListCellRenderer<ApplicationConfiguration>() {
                    @Override
                    public void customize(JList<? extends ApplicationConfiguration> list, ApplicationConfiguration application,
                                          int index, boolean selected, boolean hasFocus) {
                        if (application != null) {
                            setText(application.getName());
                            setIcon(application.getIcon());
                        }
                    }
                })
                .setNamerForFiltering(ApplicationConfiguration::getName)
                .setItemChosenCallback(selected -> new SqlConsoleSettingsDialog(selected).show())
                .createPopup().showInBestPositionFor(event.getDataContext());
        }
    }
}
