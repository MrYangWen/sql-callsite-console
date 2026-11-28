# SQL Callsite Console

[简体中文](README.md) · **English**

See executed JDBC SQL, execution time, and clickable source locations in IntelliJ IDEA's existing **Run / Debug** console. No changes to application code, JDBC URLs, or logging configuration are needed.

[Source code and project home](https://github.com/MrYangWen/sql-callsite-console) · [Report an issue](https://github.com/MrYangWen/sql-callsite-console/issues) · [Apache License 2.0](LICENSE)

## Console Screenshot

![Highlighted SQL and a clickable source location in the IntelliJ IDEA console](docs/screenshots/sql-callsite-console-idea.png)

The screenshot uses mock data. In the console, clicking `UserService.java:9` takes you to the source line that executed the SQL.

## Installation and Use

1. In IntelliJ IDEA **2026.3**, open **Settings → Plugins → ⚙ → Install Plugin from Disk** and select `build/distributions/sql-callsite-console-0.1.12.zip`.
2. With the plugin enabled, the next time you run or debug a local **Application** or **Spring Boot** configuration, the **Console** automatically prints SQL with bound parameter values expanded by default. In `[UserService.java:42]`, the entire `UserService.java:42` is a link to that source line; the brackets and the preceding qualified method name remain plain text. You do not need to enable logging in **Services** or the run configuration.
3. To turn off SQL logging, disable **SQL Callsite Console** in **Settings → Plugins**, then stop and relaunch the application. The agent remains loaded in JVMs that are already running.
4. To hide bound values or specify which application packages to match, click the labeled **SQL Log Options** gear to the right of the **Console** tab in **Services**. Enabling the plugin also adds the button to existing consoles. You can also use **Tools → SQL Log Options**, or press **Ctrl+Shift+A** and search for `SQL Log Options`. If more than one application is available, choose the one you want to configure. Leave **Business packages** blank to use the main class's package, or enter a comma-separated list such as `com.example.dao, com.example.service`. Changes take effect the next time you run or debug the application.

```text
2026-11-27 14:30:21.087 [worker-1] com.example.user.UserService.findActive [UserService.java:42] [SQL 8 ms] SELECT id, name FROM users WHERE id = 42 AND status = 'ACTIVE'
```

Each entry shows the completion timestamp (to millisecond precision, in the application JVM's local time zone), the executing thread, the source location, and the SQL. Fields are separated by a single space. Execution time, failure status, and batch markers appear inside the SQL tag, for example `[SQL 8 ms failed (java.sql.SQLException) batch 1/2]`. In the **Run / Debug / Services** console, the timestamp, thread, SQL tag, and common SQL keywords, strings, numbers, and comments are highlighted using IDEA's current color scheme. Copied or redirected logs contain no color escape sequences.

Each statement occupies one logical line: template line breaks and indentation are collapsed, while spaces inside strings and quoted identifiers are preserved and their line breaks are displayed as `\n` or `\r`. IDEA soft-wraps long lines to fit the console width; if it doesn't, enable **Use soft wraps in console** under **Settings → Editor → General**. This affects only the display, not the SQL that runs.

Full SQL can contain sensitive data. Review logs before sharing them. Hiding bound values leaves `?` placeholders in prepared statements, but does not hide literals written directly in the SQL text.

## Supported Scope

- Local Java Application and Spring Boot configurations launched directly by IDEA. Delegated Gradle or Maven runs, WSL, remote runs, and attaching to an existing JVM are not supported.
- MySQL Connector/J is the first supported driver (verified with 8.0.33, 8.4.0, and 9.7.0). The plugin can also log JDBC SQL executed through that driver by frameworks.
- Supports regular, prepared, batch, and failed statements. Batch timing and the source location apply to the entire `executeBatch` call. On failure, the logs list the submitted entries, not a list of statements that ran successfully.
- SQL is reconstructed from the driver template and parameter snapshots. The plugin does not capture the database protocol or guarantee that the logged SQL can be replayed. To avoid interfering with execution, it does not read the contents of streamed parameters or LOBs. The console marks parameters that it cannot expand.
- The source link points to the closest matching application frame on the actual execution stack. It does not trace back to an asynchronous submitter, an ORM entry point, or mapper XML. If no matching source line is found, no entry is printed.

## Build and Test

Gradle uses JDK 25. The `jbr` bundled with IDEA 2026.3 also works. The agent is compiled separately to Java 8 bytecode.

```powershell
$ideaHome = 'C:\path\to\IntelliJ IDEA'
$env:JAVA_HOME = "$ideaHome\jbr"
.\gradlew.bat "-PideaHome=$ideaHome" test buildPlugin
```

If you omit `-PideaHome`, Gradle downloads the target SDK. Build artifacts are in `build/distributions/`.

The optional end-to-end tests require a dedicated test database and permission to create temporary tables:

```powershell
$env:SQL_CALLSITE_TEST_JDBC_URL = 'jdbc:mysql://127.0.0.1:3306/test'
$env:SQL_CALLSITE_TEST_USER = 'test_user'
$env:SQL_CALLSITE_TEST_PASSWORD = 'test_password'
.\gradlew.bat "-PideaHome=$ideaHome" :agent:smokeTest
.\gradlew.bat "-PideaHome=$ideaHome" :agent:smokeTest -PshowValues=false
```

Use `-PconnectorVersion=8.0.33` to test a different driver version and `-PsmokeJavaHome=<JDK>` to test against an older application JVM.

## Adding Driver Support

The IDE plugin configures and starts the agent, and highlights SQL based on a shared log prefix. The agent's `JdbcDriverAdapter` identifies each driver type and formats regular or reconstructed prepared and batch SQL as single-line logs. `DriverAdapters` registers the adapters. To add a driver, handle its placeholders, encoding, and SQL dialect in its adapter without changing source navigation, timing, or console output. Adapters run in the bootstrap class loader without directly linking to driver classes and do not modify the application's JDBC state or streams.

## License

SQL Callsite Console's original code is licensed under the [Apache License 2.0](LICENSE) (SPDX: `Apache-2.0`). Use, modification, commercial use, and redistribution are permitted under the terms of the license.

Third-party components are subject to their respective licenses. Byte Buddy, which is bundled in the agent, retains its original `META-INF/LICENSE`, `META-INF/NOTICE`, and `META-INF/licenses/ASM`. The distribution ZIP also includes this project's `LICENSE`.
