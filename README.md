# 课程教学网站

数据库课程设计，使用 Java 21、Spring Boot 4.1.2、MyBatis Starter 4.1.0、Thymeleaf、Bootstrap 5.3.8 和 SQL Server 2016+。首个模块（工程、数据库基础和课程教学班只读页面）已获用户验收通过。登录、选退课和成绩业务按后续模块实现。

## 在本机运行

前提：Windows x64、JDK 21（`java` 在 PATH 中，`JAVA_HOME` 指向 JDK）、SQL Server 正在本机运行。当前电脑已用 Windows 身份验证连接 `127.0.0.1:1433`。首次准备需要联网下载 Maven、依赖和微软认证 DLL，之后启动已打包应用无需下载依赖。

在项目根目录打开 PowerShell：

```powershell
# 只读检查 JDBC，打印 SQL Server 版本及连接加密状态。
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\Database.ps1 probe

# 仅首次执行：新建 course_website_demo 和虚构样例。已有同名库时拒绝执行。
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\Database.ps1 init

# 构建并执行真实 SQL Server / HTTP 集成测试；每次创建、清理独立测试库。
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\Test-Local.ps1

# 前台运行；Ctrl+C 停止。没有 JAR 时自动打包，代码修改后加 -Build。
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\Start-Local.ps1
```

访问 [本机课程页面](http://127.0.0.1:8080/courses)。应看到两个课程、四个教学班。开放学期数据库 01 班：张老师，容量 2、已选 1、剩余 1；02 班：李老师，容量 3、已选 1、剩余 2。Java 班已选 0、剩余 30；结束学期数据库班已选 3、剩余 37。

初始化和集成测试需要当前 Windows 账号具有创建数据库权限；应用本身只查询业务数据。不会修改 SQL Server 认证模式、服务配置或其他已有库。初始化失败时业务表和样例事务回滚，但新建空库会保留供排查；脚本不会自动删库或重置已有数据。

## 配置与数据库设计

- `COURSE_DB_SERVER`：默认 `127.0.0.1:1433`，影响探测、初始化、应用和集成测试。
- `COURSE_DB_NAME`：应用使用的数据库，默认 `course_website_demo`。初始化固定只创建演示库；测试固定使用随机名称的新库，不读取该变量。
- `Start-Local.ps1 -Port 8081`：更换应用端口。直接运行 JAR 时可用 `COURSE_PORT`。
- 可复制 `config/application-example.yml` 为 `config/application-local.yml`，并设置 `$env:SPRING_PROFILES_ACTIVE='local'`；本地配置不入 Git。命令行参数及 Spring 外部配置的优先级采用框架默认行为。

当前连接采用 Windows 集成认证、`encrypt=true`，本机演示显式信任服务器证书（`trustServerCertificate=true`）。这项配置只用于已确认的本机演示。JDBC 12.8.1.jre11 与同版本 x64 原生认证库由准备脚本下载到忽略的 `.tools/sqljdbc/`，并校验固定 SHA-256。

[数据字典与关系说明](docs/database-design.md) 解释八张表、复合键和约束。[建表脚本](sql/01-schema.sql) 与[样例脚本](sql/02-demo-data.sql) 均无 `GO`，可在明确选中的新数据库中通过 JDBC 或 SSMS 顺序执行；SQL 使用 `nvarchar` 与 `N'…'` 保留中文。

样例身份完全虚构：`admin`、`T001`、`T002`、`S001`–`S003`。仅预置演示密码 `Demo@2026` 的 BCrypt 哈希，当前没有登录入口。开放学期在初始化时设为前 7 天至后 30 天，结束学期为前 180 天至前 90 天；日期不会随每次启动自动刷新。

## 验证与证据

`scripts/Test-Local.ps1` 实际运行 `mvnw.cmd -B -ntp verify`，Failsafe 执行 `*IT` 测试，连接真实 SQL Server 并发起真实 HTTP 请求，不使用 H2 或数据库替身。失败时脚本返回非零退出状态。结果在 `target/failsafe-reports/`，本模块留存证据见 [验收记录](docs/module-01-verification.md)。

浏览器检查使用本机 Chrome 和 Playwright。完整命令会在需要时安装 Playwright 到忽略的工具目录，启动三个独立 JAR 进程（正常演示、空库、故障连接），完成后停止这些测试进程并清理自己创建的空测试库，不停止日常演示进程：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\Test-Browser.ps1
```

浏览器检查覆盖跳转、中文数据、人数、导航、移动宽度横向滚动、敏感信息不返回、空列表、真实故障提示及重试、控制台异常及阻断浏览器外网请求后的全新缓存加载。故障场景预期的 HTTP 503 单独记录。截图与结果写入 `docs/evidence/module-01/`。它不代表物理断网，也不代表后续身份权限已通过验收。只检查已经运行的正常页面时，可运行 `node scripts/browser-check.mjs`。

## 常见问题

- **数据库连接失败**：确认服务、TCP 端口、Windows 账号权限，再运行 `Database.ps1 probe`。应用返回不含堆栈的中文 HTTP 503 页面；诊断异常保留在启动控制台。
- **找不到认证 DLL**：运行准备脚本并使用 `Start-Local.ps1`，它会设置 `java.library.path`。不要混用不同版本或 x86 DLL。
- **Unable to establish loopback connection**：本机 Java NIO 在默认临时路径中创建套接字曾失败。启动和测试命令均把 `jdk.net.unixdomain.tmpdir` 指向项目内 `.tools/tmp`；没有修改全局 Java 设置。
- **直接运行 JAR**：先准备工具及临时目录，使用 `java "-Djava.library.path=$PWD/.tools/sqljdbc" "-Djdk.net.unixdomain.tmpdir=$PWD/.tools/tmp" -jar target/course-website-0.0.1-SNAPSHOT.jar`。
- **端口占用**：用 `Start-Local.ps1 -Port 8081`；不要停止未知进程。
- **数据库已存在**：这是初始化保护。已有库直接启动应用；不要删除或覆盖真实数据库。

## 目录与依赖来源

Java 采用 Controller → Service → Mapper；SQL 返回专门的公开列表投影，不读取账号、学生或章节正文。`GET /` 跳转 `/courses`，`GET /courses` 渲染只读目录；不提供 JSON 接口或写入入口。

Maven Wrapper 3.3.4（only-script）来自 Maven Central，固定下载 Maven 3.9.11。Bootstrap CSS 与 MIT 许可证随应用打包，来源为 jsDelivr 的 `bootstrap@5.3.8` 官方 npm 包；没有 CDN 运行时依赖。依赖由 Maven 下载到用户缓存，构建产物、原生 DLL、日志和 Word 锁文件均不入 Git。

开发与存档遵循 [AGENTS.md](AGENTS.md) 和[决策记录](docs/decisions-course-website.md)。初始基线为 `b6ca456`，每个模块均在测试并获得用户验收后单独提交。
