package io.github.sqlcallsite.console;

import com.intellij.execution.application.ApplicationConfiguration;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;

final class SqlConsoleSettingsDialog extends DialogWrapper {
    private final ApplicationConfiguration configuration;
    private final JBCheckBox showValues = new JBCheckBox("Show bound parameter values (may contain secrets)");
    private final JBTextField packages = new JBTextField(32);

    SqlConsoleSettingsDialog(ApplicationConfiguration configuration) {
        super(configuration.getProject());
        this.configuration = configuration;
        SqlRunSettings settings = SqlRunConfigurationExtension.getSettings(configuration);
        showValues.setSelected(settings.showValues());
        packages.setText(settings.packages());
        setTitle("SQL Log Options: " + configuration.getName());
        init();
    }

    @Override
    protected JComponent createCenterPanel() {
        return FormBuilder.createFormBuilder()
            .addComponent(showValues)
            .addLabeledComponent("Business packages:", packages)
            .addComponent(new JBLabel("Separate packages with commas. Leave blank to use the main class package."))
            .addComponent(new JBLabel("Changes take effect on the next Run or Debug."))
            .getPanel();
    }

    @Override
    protected @Nullable ValidationInfo doValidate() {
        try {
            SqlRunSettings.normalizePackages(packages.getText());
            return null;
        } catch (IllegalArgumentException exception) {
            return new ValidationInfo(exception.getMessage(), packages);
        }
    }

    @Override
    protected void doOKAction() {
        if (doValidate() != null) {
            return;
        }
        SqlRunConfigurationExtension.saveSettings(configuration, new SqlRunSettings(showValues.isSelected(),
            SqlRunSettings.normalizePackages(packages.getText())));
        super.doOKAction();
    }
}
