package io.github.sqlcallsite.console;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.RunConfigurationExtension;
import com.intellij.execution.RunManager;
import com.intellij.execution.RunManagerListener;
import com.intellij.execution.RunnerAndConfigurationSettings;
import com.intellij.execution.application.ApplicationConfiguration;
import com.intellij.execution.configurations.JavaParameters;
import com.intellij.execution.configurations.RunConfigurationBase;
import com.intellij.execution.configurations.RunnerSettings;
import com.intellij.openapi.extensions.PluginAware;
import com.intellij.openapi.extensions.PluginDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;

public final class SqlRunConfigurationExtension extends RunConfigurationExtension implements PluginAware {
    private static final String TITLE = "SQL Callsite Console";
    private static final Key<SqlRunSettings> SETTINGS = Key.create("sql.callsite.console.settings");
    private Path agentDirectory;

    @Override
    public void setPluginDescriptor(@NotNull PluginDescriptor descriptor) {
        agentDirectory = descriptor.getPluginPath().resolve("agent");
    }

    static SqlRunSettings getSettings(RunConfigurationBase<?> configuration) {
        SqlRunSettings settings = configuration.getCopyableUserData(SETTINGS);
        return settings == null ? SqlRunSettings.DEFAULT : settings;
    }

    static void setSettings(RunConfigurationBase<?> configuration, SqlRunSettings settings) {
        configuration.putCopyableUserData(SETTINGS, settings.equals(SqlRunSettings.DEFAULT) ? null : settings);
    }

    static void saveSettings(ApplicationConfiguration configuration, SqlRunSettings settings) {
        if (!settings.equals(getSettings(configuration))) {
            setSettings(configuration, settings);
            Project project = configuration.getProject();
            RunnerAndConfigurationSettings saved = RunManager.getInstance(project).findSettings(configuration);
            if (saved != null) {
                project.getMessageBus().syncPublisher(RunManagerListener.TOPIC).runConfigurationChanged(saved, null);
            }
        }
    }

    static boolean isLocal(ApplicationConfiguration configuration) {
        String target = configuration.getDefaultTargetName();
        return target == null || target.isBlank();
    }

    @Override
    public boolean isApplicableFor(@NotNull RunConfigurationBase<?> configuration) {
        return configuration instanceof ApplicationConfiguration;
    }

    @Override
    protected @NotNull String getSerializationId() {
        return "sqlCallsiteConsole";
    }

    @Override
    protected void readExternal(@NotNull RunConfigurationBase<?> configuration, @NotNull Element element) {
        setSettings(configuration, new SqlRunSettings(
            Boolean.parseBoolean(element.getAttributeValue("showValues", "true")),
            element.getAttributeValue("packages", "")
        ));
    }

    @Override
    protected void writeExternal(@NotNull RunConfigurationBase<?> configuration, @NotNull Element element) {
        SqlRunSettings settings = getSettings(configuration);
        if (!settings.showValues()) {
            element.setAttribute("showValues", "false");
        }
        if (!settings.packages().isEmpty()) {
            element.setAttribute("packages", settings.packages());
        }
    }

    @Override
    public <T extends RunConfigurationBase<?>> void updateJavaParameters(
        @NotNull T configuration, @NotNull JavaParameters parameters, @Nullable RunnerSettings runnerSettings
    ) throws ExecutionException {
        if (!(configuration instanceof ApplicationConfiguration application) || !isLocal(application)) {
            return;
        }
        SqlRunSettings settings = getSettings(configuration);

        Path agent = agentDirectory == null ? null : agentDirectory.resolve("sql-callsite-agent.jar");
        if (agent == null || !Files.isRegularFile(agent) || !Files.isRegularFile(agentDirectory.resolve("sql-callsite-runtime.jar"))) {
            throw new ExecutionException(TITLE + " agent files are missing. Reinstall or disable the plugin in Settings | Plugins.");
        }

        String agentOption = "-javaagent:" + agent.toAbsolutePath();
        if (parameters.getVMParametersList().getList().stream()
            .noneMatch(option -> option.equals(agentOption) || option.startsWith(agentOption + "="))) {
            parameters.getVMParametersList().add(agentOption + "=" + settings.agentOptions(application.getMainClassName()));
        }
    }
}
