# SQL Callsite Console

**简体中文** · [English](README.en.md)

在 IntelliJ IDEA 原有的 **Run / Debug** 控制台显示 JDBC SQL、执行耗时和可点击的业务源码行。不用修改业务代码、JDBC URL 或日志配置。

[源码与项目主页](https://github.com/MrYangWen/sql-callsite-console) · [问题反馈](https://github.com/MrYangWen/sql-callsite-console/issues) · [Apache License 2.0](LICENSE)

## 控制台截图

![IntelliJ IDEA 控制台中的 SQL 高亮日志和可点击的源码位置](docs/screenshots/sql-callsite-console-idea.png)

截图使用模拟数据。点击 `UserService.java:9` 可跳转到执行 SQL 的源码行。

## 安装与使用

1. 在 IntelliJ IDEA **2026.3** 打开 **Settings → Plugins → ⚙ → Install Plugin from Disk**，选择 `build/distributions/sql-callsite-console-0.1.12.zip`。
2. 插件启用后，下次 Run 或 Debug 本地 **Application** 或 **Spring Boot** 应用时会自动在 **Console** 打印 SQL，默认展开绑定参数。在 `[UserService.java:42]` 中，`UserService.java:42` 整段可点击，跳转到对应源码行；方括号和前面的完整方法路径不带链接。无需在 **Services** 或运行配置里开启日志。
3. 如需关闭日志，在 **Settings → Plugins** 禁用 **SQL Callsite Console**，然后停止并重新启动应用。已在运行的 JVM 不会卸载 Agent。
4. 如需隐藏绑定参数或指定业务包，可点 **Services** 中 **Console** 页签右侧带文字的 **SQL Log Options** 齿轮。插件启用时也会为已有控制台补上按钮。也可打开 **Tools → SQL Log Options**，或按 **Ctrl+Shift+A** 搜索 `SQL Log Options`；有多个应用时可以选择要配置的应用。**Business packages** 留空时使用主类所在包；可以输入多个逗号分隔的包名，例如 `com.example.dao, com.example.service`。设置下次 Run 或 Debug 时生效。

```text
2026-11-27 14:30:21.087 [worker-1] com.example.user.UserService.findActive [UserService.java:42] [SQL 8 ms] SELECT id, name FROM users WHERE id = 42 AND status = 'ACTIVE'
```

每条日志依次显示执行完成的日期时间（应用 JVM 本地时区，精确到毫秒）、执行线程、源码位置和 SQL，各字段用单个空格分隔。耗时、失败状态和批次标记放在 SQL 标签内，例如 `[SQL 8 ms failed (java.sql.SQLException) batch 1/2]`。在 **Run / Debug / Services** 的 **Console** 中，时间、线程、SQL 标签和常见 SQL 关键词、字符串、数字及注释按 IDEA 当前配色高亮；复制和重定向的日志不含颜色控制字符。

每条 SQL 占一个逻辑行：模板的换行和缩进会压平，字符串和引用标识符里的空格会保留，其中的换行以 `\n` 或 `\r` 显示。长行由 IDEA 按控制台宽度软换行；如未折行，在 **Settings → Editor → General** 勾选 **Use soft wraps in console**。这只影响日志显示，不改变执行的 SQL。

完整 SQL 可能包含敏感数据，分享日志前请检查。隐藏绑定参数后，预编译语句会保留 `?`，但直接写进 SQL 文本的字面量不会被隐藏。

## 首版范围

- IDEA 直接启动的本地 Java Application 和 Spring Boot 应用；不支持 Gradle/Maven 委托启动、WSL、远程运行或附加到已有 JVM。
- 首个驱动适配器为 MySQL Connector/J（已验证 8.0.33、8.4.0、9.7.0）。框架通过该驱动执行的 JDBC SQL 同样可以记录。
- 支持普通、预编译、批量和执行失败的语句。批量耗时与源码位置对应整个 `executeBatch` 调用；发生异常时，列出的是本次提交的条目，不代表每条都成功执行。
- SQL 根据驱动模板和参数快照还原，不是抓取数据库协议，也不保证可直接重放。为避免影响执行，流式参数和 LOB 不读内容；控制台会标出无法展开的参数。
- 定位的是实际执行时栈中最近的业务包源码帧，不追溯异步提交方、ORM 调度起点或 Mapper XML。没有匹配的源码行时不打印。

## 构建与验证

Gradle 使用 JDK 25，IDEA 2026.3 自带的 `jbr` 也可用。Agent 单独编译为 Java 8 字节码。

```powershell
$ideaHome = 'C:\path\to\IntelliJ IDEA'
$env:JAVA_HOME = "$ideaHome\jbr"
.\gradlew.bat "-PideaHome=$ideaHome" test buildPlugin
```

不传 `-PideaHome` 时，Gradle 下载目标 SDK。产物在 `build/distributions/`。

可选的端到端测试需要一个专用测试库和创建临时表的权限：

```powershell
$env:SQL_CALLSITE_TEST_JDBC_URL = 'jdbc:mysql://127.0.0.1:3306/test'
$env:SQL_CALLSITE_TEST_USER = 'test_user'
$env:SQL_CALLSITE_TEST_PASSWORD = 'test_password'
.\gradlew.bat "-PideaHome=$ideaHome" :agent:smokeTest
.\gradlew.bat "-PideaHome=$ideaHome" :agent:smokeTest -PshowValues=false
```

可用 `-PconnectorVersion=8.0.33` 切换测试驱动，用 `-PsmokeJavaHome=<JDK>` 验证较低版本的应用 JVM。

## 扩展驱动

IDE 插件负责配置和启动 Agent，以及根据通用日志前缀着色。Agent 的 `JdbcDriverAdapter` 负责识别驱动类型，将普通 SQL 或还原后的预编译及批量 SQL 格式化为单行日志；`DriverAdapters` 集中注册适配器。新增驱动时可独立处理该驱动的占位符、编码和 SQL 方言，源码定位、耗时和控制台输出无需更改。适配器运行在引导类加载器中，不直接链接驱动类；保持对应用的 JDBC 状态和流只读。

## 许可证

SQL Callsite Console 的原创代码采用 [Apache License 2.0](LICENSE)（SPDX：`Apache-2.0`）。允许在遵守许可证条款的前提下使用、修改、商业使用和再分发。

第三方组件遵循各自的许可证。Agent 中打包的 Byte Buddy 保留了原有的 `META-INF/LICENSE`、`META-INF/NOTICE` 和 `META-INF/licenses/ASM`。发行 ZIP 同时包含本项目的 `LICENSE`。
