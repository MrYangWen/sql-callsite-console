package io.github.sqlcallsite.console;

import com.intellij.execution.ExecutionListener;
import com.intellij.execution.ExecutionManager;
import com.intellij.execution.Executor;
import com.intellij.execution.JavaRunConfigurationExtensionManager;
import com.intellij.execution.RunManager;
import com.intellij.execution.RunnerAndConfigurationSettings;
import com.intellij.execution.application.ApplicationConfiguration;
import com.intellij.execution.application.ApplicationConfigurationType;
import com.intellij.execution.configurations.ConfigurationFactory;
import com.intellij.execution.configurations.JavaParameters;
import com.intellij.execution.executors.DefaultDebugExecutor;
import com.intellij.execution.executors.DefaultRunExecutor;
import com.intellij.execution.filters.FileHyperlinkInfo;
import com.intellij.execution.impl.ConsoleViewImpl;
import com.intellij.execution.impl.ExecutionManagerImpl;
import com.intellij.execution.process.NopProcessHandler;
import com.intellij.execution.process.ProcessHandler;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.execution.runners.ExecutionEnvironmentBuilder;
import com.intellij.execution.ui.ConsoleViewContentType;
import com.intellij.execution.ui.ExecutionConsole;
import com.intellij.execution.ui.RunContentDescriptor;
import com.intellij.execution.ui.RunnerLayoutUi;
import com.intellij.execution.ui.SettingsEditorFragment;
import com.intellij.execution.ui.layout.PlaceInGrid;
import com.intellij.execution.ui.layout.impl.RunnerLayoutUiImpl;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.ExecutionDataKeys;
import com.intellij.openapi.actionSystem.impl.ActionButton;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.application.impl.NonBlockingReadActionImpl;
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.markup.RangeHighlighter;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.content.Content;
import com.intellij.ui.tabs.JBTabs;
import com.intellij.ui.tabs.TabInfo;
import com.intellij.util.ui.UIUtil;
import com.intellij.util.messages.MessageBusConnection;
import org.jdom.Element;
import org.jetbrains.concurrency.Promises;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public final class SqlConsolePlatformTest extends LightJavaCodeInsightFixtureTestCase {
    public void testRunAndDebugInjectAgentWithFullSqlByDefault() throws Exception {
        JavaRunConfigurationExtensionManager manager = JavaRunConfigurationExtensionManager.getInstance();
        ApplicationConfiguration application = application();
        application.setMainClassName("com.example.Application");

        assertFalse(manager.createFragments(application).stream().anyMatch(editor ->
            editor instanceof SettingsEditorFragment<?, ?> fragment && "sqlCallsiteConsole".equals(fragment.getId())));
        for (Executor executor : List.of(DefaultRunExecutor.getRunExecutorInstance(), DefaultDebugExecutor.getDebugExecutorInstance())) {
            JavaParameters parameters = new JavaParameters();
            manager.updateJavaParameters(application, parameters, null, executor);
            manager.updateJavaParameters(application, parameters, null, executor);
            Path agent = assertAgentOption(parameters, "true:com.example");
            assertTrue(Files.isRegularFile(agent));
            assertTrue(Files.isRegularFile(agent.resolveSibling("sql-callsite-runtime.jar")));
        }
    }

    public void testLegacyOffSwitchIsIgnoredAndBusinessPackagesAreRetained() throws Exception {
        ApplicationConfiguration application = application();
        application.readExternal(new Element("configuration").addContent(new Element("extension")
            .setAttribute("name", "sqlCallsiteConsole").setAttribute("enabled", "false").setAttribute("packages", "com.example.dao")));
        JavaParameters parameters = new JavaParameters();
        JavaRunConfigurationExtensionManager.getInstance()
            .updateJavaParameters(application, parameters, null, DefaultRunExecutor.getRunExecutorInstance());
        assertAgentOption(parameters, "true:com.example.dao");

        Element saved = new Element("configuration");
        application.writeExternal(saved);
        Element options = saved.getChildren("extension").stream()
            .filter(extension -> "sqlCallsiteConsole".equals(extension.getAttributeValue("name"))).findFirst().orElseThrow();
        assertNull(options.getAttribute("enabled"));
        assertEquals("com.example.dao", options.getAttributeValue("packages"));
    }

    public void testServicesToolbarOnlyShowsOptionsOnTheNativeTabRow() throws Exception {
        RunManager manager = RunManager.getInstance(getProject());
        RunnerAndConfigurationSettings settings = manager.createConfiguration("Services toolbar fixture", factory());
        manager.addConfiguration(settings);
        try {
            List<String> tabNames = List.of("Console", "Beans", "Health", "Mappings", "Environment");
            RunnerLayoutUiImpl ui = startSession(settings, DefaultRunExecutor.getRunExecutorInstance(), tabNames);
            JBTabs tabs = ui.getContentUI().getTabs();
            assertEquals(tabNames, tabs.getTabs().stream().map(TabInfo::getText).toList());
            assertEquals("Console", tabs.getSelectedInfo().getText());
            ActionButton options = sqlOptions(tabs);

            JComponent root = ui.getComponent();
            root.setSize(1200, 600);
            layoutRecursively(root);
            Component lastTab = tabs.getTabLabel(tabs.getTabs().getLast());
            Rectangle tabBounds = SwingUtilities.convertRectangle(lastTab.getParent(), lastTab.getBounds(), root);
            Rectangle optionsBounds = SwingUtilities.convertRectangle(options.getParent(), options.getBounds(), root);
            assertFalse(tabBounds.isEmpty());
            assertFalse(optionsBounds.isEmpty());
            assertTrue(optionsBounds.x >= tabBounds.x + tabBounds.width);
            assertTrue(optionsBounds.y < tabBounds.y + tabBounds.height && tabBounds.y < optionsBounds.y + optionsBounds.height);
        } finally {
            manager.removeConfiguration(settings);
        }
    }

    public void testDebugToolbarOnlyShowsOptions() throws Exception {
        RunnerAndConfigurationSettings settings = RunManager.getInstance(getProject()).createConfiguration("Debug toolbar fixture", factory());
        RunnerLayoutUiImpl ui = startSession(settings, DefaultDebugExecutor.getDebugExecutorInstance(), List.of("Console", "Debugger"));
        sqlOptions(ui.getContentUI().getTabs());
    }

    public void testStartupAddsOptionsToAnExistingRegisteredSession() throws Exception {
        RunManager manager = RunManager.getInstance(getProject());
        RunnerAndConfigurationSettings settings = manager.createConfiguration("Existing Services session", factory());
        manager.addConfiguration(settings);
        try {
            RunContentDescriptor descriptor = registerSession(settings);
            RunnerLayoutUiImpl ui = (RunnerLayoutUiImpl) descriptor.getRunnerLayoutUi();
            assertNotNull(ui);
            ui.getOptions().setTopRightToolbar(new DefaultActionGroup(), "RunnerContentUI.topRightToolbar");
            assertEmpty(toolbars(ui.getContentUI().getTabs(), SqlConsoleToolbarService.TOOLBAR_PLACE));

            new SqlConsoleStartupActivity().runActivity(getProject());
            new SqlConsoleStartupActivity().runActivity(getProject());
            UIUtil.dispatchAllInvocationEvents();

            sqlOptions(ui.getContentUI().getTabs());
            assertSame(settings.getConfiguration(), SqlConsoleToolbarService.configurationFor(getProject(), descriptor));
        } finally {
            manager.removeConfiguration(settings);
        }
    }

    public void testToolbarPreservesNativeActionsAndRestoresThemOnUnload() {
        RunnerAndConfigurationSettings settings = RunManager.getInstance(getProject()).createConfiguration("Native toolbar fixture", factory());
        RunContentDescriptor descriptor = createSession(settings, DefaultRunExecutor.getRunExecutorInstance(), List.of("Console"));
        RunnerLayoutUiImpl ui = (RunnerLayoutUiImpl) descriptor.getRunnerLayoutUi();
        assertNotNull(ui);
        AnAction nativeAction = DumbAwareAction.create("Native action", event -> {});
        ui.getOptions().setTopRightToolbar(new DefaultActionGroup(nativeAction), "RunnerContentUI.topRightToolbar");
        SqlConsoleToolbarService service = new SqlConsoleToolbarService(getProject());
        Disposer.register(getTestRootDisposable(), service);
        try {
            service.install(descriptor, (ApplicationConfiguration) settings.getConfiguration());
            service.install(descriptor, (ApplicationConfiguration) settings.getConfiguration());
            List<AnAction> installed = toolbarActions(ui.getContentUI().getTabs(), SqlConsoleToolbarService.TOOLBAR_PLACE);
            assertSize(2, installed);
            assertSame(nativeAction, installed.getFirst());
            assertInstanceOf(installed.getLast(), SqlConsoleOptionsAction.class);
        } finally {
            Disposer.dispose(service);
        }
        assertEmpty(toolbars(ui.getContentUI().getTabs(), SqlConsoleToolbarService.TOOLBAR_PLACE));
        assertEquals(List.of(nativeAction), toolbarActions(ui.getContentUI().getTabs(), "RunnerContentUI.topRightToolbar"));
    }

    public void testOptionsActionUsesConsoleConfigurationAndIsAvailableFromTools() throws Exception {
        RunManager manager = RunManager.getInstance(getProject());
        RunnerAndConfigurationSettings console = manager.createConfiguration("Console application", factory());
        RunnerAndConfigurationSettings unrelated = manager.createConfiguration("Unrelated selected application", factory());
        RunnerAndConfigurationSettings previouslySelected = manager.getSelectedConfiguration();
        manager.addConfiguration(console);
        manager.addConfiguration(unrelated);
        try {
            RunContentDescriptor descriptor = registerSession(console);
            manager.setSelectedConfiguration(unrelated);
            AnAction registered = ActionManager.getInstance().getAction("SqlCallsiteConsole.Options");
            assertInstanceOf(registered, SqlConsoleOptionsAction.class);
            SqlConsoleOptionsAction options = (SqlConsoleOptionsAction) registered;
            AnActionEvent consoleEvent = AnActionEvent.createEvent(options, SimpleDataContext.builder()
                .add(CommonDataKeys.PROJECT, getProject()).add(ExecutionDataKeys.RUN_CONTENT_DESCRIPTOR, descriptor).build(),
                options.getTemplatePresentation().clone(), "SqlConsoleTest", ActionUiKind.TOOLBAR, null);
            assertSame(console.getConfiguration(), options.configurationFor(consoleEvent));

            ActionGroup tools = (ActionGroup) ActionManager.getInstance().getAction("ToolsMenu");
            assertContainsElements(List.of(tools.getChildren(null)), options);
            AnActionEvent toolsEvent = AnActionEvent.createEvent(options, SimpleDataContext.builder()
                .add(CommonDataKeys.PROJECT, getProject()).build(), options.getTemplatePresentation().clone(), "MainMenu",
                ActionUiKind.MAIN_MENU, null);
            options.update(toolsEvent);
            assertTrue(toolsEvent.getPresentation().isEnabledAndVisible());
            assertNull(options.configurationFor(toolsEvent));
        } finally {
            manager.setSelectedConfiguration(previouslySelected);
            manager.removeConfiguration(console);
            manager.removeConfiguration(unrelated);
        }
    }

    public void testToolbarOptionsValidatePackagesAndCanHideBoundValues() throws Exception {
        ApplicationConfiguration application = application();
        SqlConsoleSettingsDialog dialog = new SqlConsoleSettingsDialog(application);
        try {
            JComponent panel = dialog.createCenterPanel();
            JBCheckBox showValues = UIUtil.findComponentOfType(panel, JBCheckBox.class);
            JBTextField packages = UIUtil.findComponentOfType(panel, JBTextField.class);
            assertNotNull(packages);
            assertNotNull(showValues);
            assertTrue(showValues.isSelected());
            assertEquals("", packages.getText());

            packages.setText("not a package");
            assertNotNull(dialog.doValidate());
            dialog.doOKAction();
            assertEquals(SqlRunSettings.DEFAULT, SqlRunConfigurationExtension.getSettings(application));

            packages.setText(" com.example.dao, com.example.service ");
            showValues.setSelected(false);
            assertNull(dialog.doValidate());
            dialog.doOKAction();
            SqlRunSettings options = new SqlRunSettings(false, "com.example.dao,com.example.service");
            assertEquals(options, SqlRunConfigurationExtension.getSettings(application));

            Element saved = new Element("configuration");
            application.writeExternal(saved);
            ApplicationConfiguration reopened = application();
            reopened.readExternal(saved);
            assertEquals(options, SqlRunConfigurationExtension.getSettings(reopened));

            JavaParameters parameters = new JavaParameters();
            JavaRunConfigurationExtensionManager.getInstance()
                .updateJavaParameters(reopened, parameters, null, DefaultRunExecutor.getRunExecutorInstance());
            assertAgentOption(parameters, "false:com.example.dao,com.example.service");
        } finally {
            if (!dialog.isDisposed()) {
                dialog.close(DialogWrapper.CANCEL_EXIT_CODE);
            }
        }
    }

    public void testConsoleHighlightsSqlAndLinksTheEntireBracketedSourceLocation() {
        PsiFile source = myFixture.addFileToProject("com/example/Service.java", """
            package com.example;
            public class Service {
                void findUsers() {
                    System.out.println("query");
                }
            }
            """);
        myFixture.addFileToProject("com/other/Service.java", "package com.other; public class Service {}");
        ConsoleViewImpl console = new ConsoleViewImpl(getProject(), true);
        try {
            console.getComponent();
            console.initPredefinedFiltersForTests();
            NonBlockingReadActionImpl.waitForAsyncTaskCompletion();

            String sourceLocation = "Service.java:4";
            String sourcePath = "com.example.Service.findUsers [" + sourceLocation + "]";
            String text = "Started application\n2026-11-27 14:30:21.087 [worker-1] " + sourcePath
                + " [SQL 8 ms] SELECT id FROM users WHERE id = 42\n"
                + "    at com.example.Service.findUsers(" + sourceLocation + ")\n";
            console.print(text, ConsoleViewContentType.NORMAL_OUTPUT);
            console.flushDeferredText();
            console.getHyperlinks().waitForPendingFilters(5000);

            Editor editor = console.getEditor();
            assertEquals(text, editor.getDocument().getText());
            int selectOffset = text.indexOf("SELECT");
            assertTrue(Arrays.stream(editor.getMarkupModel().getAllHighlighters()).anyMatch(highlight ->
                highlight.getStartOffset() == selectOffset && highlight.getEndOffset() == selectOffset + "SELECT".length()
                    && editor.getColorsScheme().getAttributes(DefaultLanguageHighlighterColors.KEYWORD)
                        .equals(highlight.getTextAttributes(editor.getColorsScheme()))));
            int locationStart = text.indexOf("[" + sourceLocation + "]") + 1;
            int locationEnd = locationStart + sourceLocation.length();
            List<RangeHighlighter> links = console.getHyperlinks().findAllHyperlinksOnLine(1);
            assertSize(1, links);
            assertEquals(locationStart, links.getFirst().getStartOffset());
            assertEquals(locationEnd, links.getFirst().getEndOffset());
            FileHyperlinkInfo info = assertInstanceOf(console.getHyperlinks().getHyperlinkAt(locationStart), FileHyperlinkInfo.class);
            assertSame(info, console.getHyperlinks().getHyperlinkAt(locationStart + sourceLocation.indexOf("java")));
            assertSame(info, console.getHyperlinks().getHyperlinkAt(locationEnd - 1));
            OpenFileDescriptor link = info.getDescriptor();
            assertEquals(source.getVirtualFile(), link.getFile());
            assertEquals(3, link.getLine());
            assertInstanceOf(console.getHyperlinks().getHyperlinkAt(text.lastIndexOf(sourceLocation)), FileHyperlinkInfo.class);
        } finally {
            Disposer.dispose(console);
        }
    }

    private RunnerLayoutUiImpl startSession(RunnerAndConfigurationSettings settings, Executor executor, List<String> tabNames)
        throws Exception {
        RunContentDescriptor descriptor = createSession(settings, executor, tabNames);
        ExecutionEnvironment environment = ExecutionEnvironmentBuilder.create(executor, settings)
            .runProfile(settings.getConfiguration().clone()).contentToReuse(descriptor).build();

        ExecutionListener listener = getProject().getMessageBus().syncPublisher(ExecutionManager.EXECUTION_TOPIC);
        listener.processStarted(executor.getId(), environment, descriptor.getProcessHandler());
        listener.processStarted(executor.getId(), environment, descriptor.getProcessHandler());
        RunnerLayoutUiImpl ui = (RunnerLayoutUiImpl) descriptor.getRunnerLayoutUi();
        assertNotNull(ui);
        assertEquals(tabNames.size(), ui.getContents().length);
        return ui;
    }

    private RunContentDescriptor createSession(RunnerAndConfigurationSettings settings, Executor executor, List<String> tabNames) {
        RunnerLayoutUiImpl ui = (RunnerLayoutUiImpl) RunnerLayoutUi.Factory.getInstance(getProject())
            .create("SqlConsoleTest-" + getName() + "-" + settings.getName() + "-" + executor.getId(),
                "Java", settings.getName(), getTestRootDisposable());
        for (int index = 0; index < tabNames.size(); index++) {
            String name = tabNames.get(index);
            String id = index == 0 ? ExecutionConsole.CONSOLE_CONTENT_ID : name;
            Content content = ui.createContent(id, new JPanel(), name, null, null);
            ui.addContent(content, index, PlaceInGrid.bottom, false);
        }
        NopProcessHandler handler = new NopProcessHandler();
        RunContentDescriptor descriptor = new RunContentDescriptor(null, handler, settings.getName(), null, ui, AnAction.EMPTY_ARRAY);
        Disposer.register(getTestRootDisposable(), descriptor);
        descriptor.setContentToolWindowId("Services");
        return descriptor;
    }

    private RunContentDescriptor registerSession(RunnerAndConfigurationSettings settings) throws Exception {
        Executor executor = DefaultRunExecutor.getRunExecutorInstance();
        RunContentDescriptor descriptor = createSession(settings, executor, List.of("Console", "Environment"));
        ExecutionEnvironment environment = ExecutionEnvironmentBuilder.create(executor, settings)
            .runProfile(settings.getConfiguration().clone()).build();
        environment.setHeadless();
        CompletableFuture<Void> started = new CompletableFuture<>();
        MessageBusConnection connection = getProject().getMessageBus().connect(getTestRootDisposable());
        connection.subscribe(ExecutionManager.EXECUTION_TOPIC, new ExecutionListener() {
            @Override
            public void processStarted(String executorId, ExecutionEnvironment launched, ProcessHandler handler) {
                if (handler == descriptor.getProcessHandler()) {
                    started.complete(null);
                }
            }
        });
        try {
            ExecutionManagerImpl manager = ExecutionManagerImpl.getInstance(getProject());
            manager.startRunProfile(environment, () -> Promises.resolvedPromise(descriptor));
            PlatformTestUtil.waitForFuture(started);
            assertContainsElements(manager.getDescriptors(saved -> true), descriptor);
            return descriptor;
        } finally {
            connection.disconnect();
        }
    }

    private static Path assertAgentOption(JavaParameters parameters, String options) {
        List<String> vmOptions = parameters.getVMParametersList().getList();
        assertSize(1, vmOptions);
        String option = vmOptions.getFirst();
        assertTrue(option, option.startsWith("-javaagent:"));
        assertTrue(option, option.endsWith("=" + options));
        return Path.of(option.substring("-javaagent:".length(), option.lastIndexOf('=')));
    }

    private static ActionButton sqlOptions(JBTabs tabs) {
        List<ActionToolbar> matching = toolbars(tabs, SqlConsoleToolbarService.TOOLBAR_PLACE);
        assertSize(1, matching);
        ActionToolbar toolbar = matching.getFirst();
        PlatformTestUtil.waitForFuture(toolbar.updateActionsAsync());
        assertEmpty(UIUtil.findComponentsOfType(toolbar.getComponent(), JBCheckBox.class));
        List<ActionButton> buttons = UIUtil.findComponentsOfType(toolbar.getComponent(), ActionButton.class);
        assertSize(1, buttons);
        ActionButton options = buttons.getFirst();
        assertEquals("SQL Log Options", options.getAction().getTemplatePresentation().getText());
        return options;
    }

    private static List<ActionToolbar> toolbars(JBTabs tabs, String place) {
        return UIUtil.uiTraverser(tabs.getSelectedInfo().getSideComponent()).filter(ActionToolbar.class)
            .filter(toolbar -> place.equals(toolbar.getPlace())).toList();
    }

    private static List<AnAction> toolbarActions(JBTabs tabs, String place) {
        List<ActionToolbar> matching = toolbars(tabs, place);
        assertSize(1, matching);
        ActionToolbar toolbar = matching.getFirst();
        PlatformTestUtil.waitForFuture(toolbar.updateActionsAsync());
        return UIUtil.findComponentsOfType(toolbar.getComponent(), ActionButton.class).stream().map(ActionButton::getAction).toList();
    }

    private static void layoutRecursively(Container parent) {
        parent.doLayout();
        for (Component child : parent.getComponents()) {
            if (child instanceof Container nested) {
                layoutRecursively(nested);
            }
        }
    }

    private ApplicationConfiguration application() {
        return (ApplicationConfiguration) factory().createTemplateConfiguration(getProject());
    }

    private ConfigurationFactory factory() {
        return ApplicationConfigurationType.getInstance().getConfigurationFactories()[0];
    }
}
