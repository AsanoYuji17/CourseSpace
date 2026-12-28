# 课程教学网站

数据库课程设计，使用 Java 21、Spring Boot 4.1.2、MyBatis Starter 4.1.0、Thymeleaf、Bootstrap 5.3.8 和 SQL Server 2016+。前四模块已验收，选退课最近存档为 `babb3f7`。共享教学内容与访问控制已验收，准备存档；教师名单及成绩按后续模块实现。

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

点击目录右上角“登录”，或打开 [登录页面](http://127.0.0.1:8080/login)。演示账号为管理员 `admin`、教师 `T001` / `T002`、学生 `S001` / `S002` / `S003`，演示密码统一为 `Demo@2026`。管理员主页提供五类维护入口；学生主页提供选课教学班和我的课程；教师主页提供“教学内容”入口。不开放注册。

现有首模块演示库可直接使用，无须迁移或重新初始化。应用只读取其中已存在的 BCrypt 哈希。退出后再输入另一个账号，即可切换身份。不要重新运行初始化来切换账号。

初始化和集成测试需要当前 Windows 账号具有创建数据库权限；日常应用通过管理员表单维护选定库的业务数据，启动时不会自动写入或清理数据。不会修改 SQL Server 认证模式、服务配置或其他已有库。初始化失败时业务表和样例事务回滚，但新建空库会保留供排查；初始化脚本不会自动删库或重置已有数据。

## 管理员维护

使用 `admin` 登录后进入 [管理员主页](http://127.0.0.1:8080/admin)：

- 教师、学生：新增时一并创建登录账号并填写初始密码，可查询列表、修改姓名、确认删除无引用的师生及账号。账号创建失败会整体回滚，删除提交后旧会话失效。表单和列表不显示密码哈希，密码输入错误后需重新填写。
- 课程：维护名称、简介及负责人；负责人必须是已存在教师。更换负责人保留已有章节和教学班授课安排。
- 学期：维护统一选退课起止时间，按北京时间输入、精确到秒，开始必须早于截止。时间修改不重写选课或成绩；选退课按下节规则执行，录分留待后续模块。
- 教学班：选择学期、课程和授课教师，填写班号与容量；可修改教师、容量。相同学期/课程内班号唯一，容量为正整数且不低于实时已选人数。

编号创建后不可修改，新编号只用英文字母、数字、下划线和短横线，并保留前导零。学号工号最长 40，课程/学期代码最长 20，班号最长 10。初始密码受 BCrypt 的 UTF-8 72 字节限制。不提供管理员账号创建、角色变更、密码重置或启停开关。

删除先显示确认页，只有带有效 CSRF 的 POST 才执行。有引用的记录返回冲突提示，不级联清除选课或成绩。自行创建的测试记录可按教学班 → 课程/学期 → 师生顺序删除，建议保留原样例用于后续演示。修改姓名后重新登录可见新姓名。

## 学生选退课

使用学生账号登录后进入 [选课教学班](http://127.0.0.1:8080/student/classes) 或[我的课程](http://127.0.0.1:8080/student/enrollments)。可查看简介、大纲标题、授课教师、选退课时间、已选人数及剩余容量。学号由登录身份确定，浏览器提交的其他学号不会改变操作对象。

- 点击“选课”后，成功进入我的课程；同一学期同一门课最多一个教学班，重复提交或同课跨班会被拒绝。
- 退课先显示确认页，确认后删除本人的选课记录并释放名额；在选退课期间可再选其他班。已录入成绩的记录不能退课，即使管理员重新开放时间。
- 以本机 SQL Server 时间为准，从开始时刻起开放，到截止时刻关闭。界面按钮仅作提示，POST 仍检查身份、时间、选课关系及容量，排队越过截止后不能写入。
- 大纲显示章节标题；保留该课程任一学期选课记录时，可点击章节阅读正文和资料链接。退课后如没有其他学期的同课选课记录，直接访问旧章节地址也会被拒绝。成绩查询将在下一模块实现。

原样例中 S001 已选数据库 01 班，S002 已选 02 班，S003 尚未选择开放学期课程，可用 S003 体验选退课。手动演示抢课时，新建容量为 1 的虚构教学班，在两个独立浏览器会话（如普通窗口和无痕窗口）中分别登录学生账号，同时提交。两个普通标签页通常共享登录 Cookie，不适合作为两个身份。

## 共享教学内容

使用教师账号进入 [教学内容](http://127.0.0.1:8080/teacher/courses)，可看到本人负责或授课的课程。课程负责人可发布、修改、确认删除章节；只授课的教师只能阅读。负责人无须当期授课，更换负责人保留原章节，原负责人旧会话的新增、保存和删除请求均重新核对数据库权限。

章节按正整数序号排序，同一课程序号唯一。标题最长 200 个字符；正文为纯文本、保留换行，不执行 HTML；可选资料链接只允许有效 http/https 地址，最长 2000 个字符。链接在新标签打开，不自动访问外站，也不提供上传或视频托管。

学生在“我的课程”或选课教学班点击“查看大纲”，选课前只有简介和章节标题，选课后标题成为正文入口。各班、各学期共享同一课程的章节。阅读权限来自当前数据库中的选课记录，不以页面按钮或登录时的缓存决定；管理员身份不额外授予正文阅读或章节维护权。正文响应标记 `Cache-Control: no-store`。已经阅读、复制的正文或公开外链无法从用户设备或外部网站撤回。

原样例可用 `T001` 维护 DB101、`T002` 只读 DB101；S001、S002 分别在开放学期两班，均能读同一份正文。**原三个学生还都有已结束学期的 DB101 记录，退掉开放学期后仍能阅读 DB101**，这是跨学期共享关系的预期结果。验收撤权时，建议通过管理员新建虚构学生，只给其选择一个开放学期教学班，然后退课再直接访问刚才的章节地址。

## 配置与数据库设计

- `COURSE_DB_SERVER`：默认 `127.0.0.1:1433`，影响探测、初始化、应用和集成测试。
- `COURSE_DB_NAME`：应用使用的数据库，默认 `course_website_demo`。初始化固定只创建演示库；测试固定使用随机名称的新库，不读取该变量。
- `Start-Local.ps1 -Port 8081`：更换应用端口。直接运行 JAR 时可用 `COURSE_PORT`。
- 可复制 `config/application-example.yml` 为 `config/application-local.yml`，并设置 `$env:SPRING_PROFILES_ACTIVE='local'`；本地配置不入 Git。命令行参数及 Spring 外部配置的优先级采用框架默认行为。

当前连接采用 Windows 集成认证、`encrypt=true`，本机演示显式信任服务器证书（`trustServerCertificate=true`）。这项配置只用于已确认的本机演示。JDBC 12.8.1.jre11 与同版本 x64 原生认证库由准备脚本下载到忽略的 `.tools/sqljdbc/`，并校验固定 SHA-256。

[数据字典与关系说明](docs/database-design.md) 解释八张表、复合键和约束。[建表脚本](sql/01-schema.sql) 与[样例脚本](sql/02-demo-data.sql) 均无 `GO`，可在明确选中的新数据库中通过 JDBC 或 SSMS 顺序执行；SQL 使用 `nvarchar` 与 `N'…'` 保留中文。

样例身份完全虚构，数据库只预置演示密码的 BCrypt 哈希。开放学期在初始化时设为前 7 天至后 30 天，结束学期为前 180 天至前 90 天；日期不会随每次启动自动刷新。

## 验证与证据

`scripts/Test-Local.ps1` 实际运行 `mvnw.cmd -B -ntp verify`，Failsafe 执行 `*IT` 测试，连接真实 SQL Server 并发起真实 HTTP 请求，不使用 H2、模拟登录或数据库替身。当前共 52 项，含 11 项共享内容与访问控制、12 项选退课及 29 项原模块回归。失败时返回非零退出状态，结果在 `target/failsafe-reports/`。证据见 [共享内容验收记录](docs/module-05-verification.md)、[选退课验收记录](docs/module-04-verification.md)、[管理员维护验收记录](docs/module-03-verification.md)、[登录验收记录](docs/module-02-verification.md) 及[首模块记录](docs/module-01-verification.md)。排队截止测试需要读取 `sys.dm_exec_requests` 来确认真实锁等待，本机当前 Windows 身份已具备所需权限。

浏览器检查使用本机 Chrome 和 Playwright。完整命令会在需要时安装 Playwright 到忽略的工具目录，启动三个独立 JAR 进程（正常演示、临时测试库、故障连接）。先检查空库，再仅向该临时库写入样例并停用其中一个测试账号，检查登录；完成后停止测试进程并清理自己创建的库，不修改演示库或停止日常演示进程：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\Test-Browser.ps1
```

浏览器检查共 37 组，含 8 组共享内容和负责人交接、6 组选退课、23 组此前模块回归，含两个真实浏览器会话同时抢一席、退课再选及管理员人数同步。预期 HTTP 400 / 403 / 409 / 503 单独记录，其余控制台或脚本错误均导致失败。写入只在临时库，截图和结果写入 `docs/evidence/module-05/`，前模块证据保留。浏览器外网阻断用于检查本地资源，不代表物理断网。只检查运行中的正常目录可执行 `node scripts/browser-check.mjs`。

## 常见问题

- **数据库连接失败**：确认服务、TCP 端口、Windows 账号权限，再运行 `Database.ps1 probe`。应用返回不含堆栈的中文 HTTP 503 页面；诊断异常保留在启动控制台。
- **找不到认证 DLL**：运行准备脚本并使用 `Start-Local.ps1`，它会设置 `java.library.path`。不要混用不同版本或 x86 DLL。
- **Unable to establish loopback connection**：本机 Java NIO 在默认临时路径中创建套接字曾失败。启动和测试命令均把 `jdk.net.unixdomain.tmpdir` 指向项目内 `.tools/tmp`；没有修改全局 Java 设置。
- **直接运行 JAR**：先准备工具及临时目录，使用 `java "-Djava.library.path=$PWD/.tools/sqljdbc" "-Djdk.net.unixdomain.tmpdir=$PWD/.tools/tmp" -jar target/course-website-0.0.1-SNAPSHOT.jar`。
- **Windows JAR 文件占用**：推荐使用启动脚本，它复制构建产物至 `.tools/run/course-website.jar` 后运行，避免锁定 Maven 输出。再次启动或更新运行副本前，用 Ctrl+C 停止当前应用；新构建不会自动热更新旧进程。
- **错误密码或账号不可用**：登录统一提示“账号或密码错误，或账号不可用”；检查分配的账号及启用状态。数据库故障使用单独的通用服务提示，不把 SQL 细节显示到登录页。
- **表单失效或无权限（403）**：重新打开登录页或当前主页获取新表单。不要手工使用无 CSRF 令牌的 POST 请求模拟退出。
- **端口占用**：用 `Start-Local.ps1 -Port 8081`；不要停止未知进程。
- **数据库已存在**：这是初始化保护。已有库直接启动应用；不要删除或覆盖真实数据库。

## 目录与依赖来源

Java 采用 Controller → Service → Mapper；公开目录 SQL 只返回列表字段。认证查询单独读取账号哈希、角色、启用状态及对应身份姓名，不向视图提供认证查询结果。没有默认内存账号或登录角色选择器。

`GET /` 跳转 `/courses`，`GET /courses` 公开；`GET /login` 显示表单，`POST /login` 由 Spring Security 校验账号、密码与 CSRF 令牌。成功后经 `/home` 进入 `/admin`、`/teacher` 或 `/student`；已登录再访问登录页也返回本人主页。各角色只能进入本角色区域，管理员身份不自动授予教师或学生主页权限。

`POST /logout` 校验 CSRF 后清理会话并删除会话 Cookie；GET 请求不会执行退出。默认未声明的路径受保护，匿名访问引导登录，已登录但无权限返回 403。会话采用 HttpOnly / SameSite=Lax Cookie，30 分钟无操作超时，登录时更新会话 ID，关闭基于 URL 的会话跟踪；不提供记住密码、注册或密码更改功能。课程负责人、授课课程和学生选课关系已逐请求核对；教学班名单和成绩的数据范围将在下一模块实现。

管理员维护位于 `/admin/teachers`、`/admin/students`、`/admin/courses`、`/admin/terms` 和 `/admin/classes`。URL 检查之外，业务层另有管理员方法权限。事务保证师生档案与账号一致，删除事件在提交后撤销本机登记的会话；教学班容量写入依次锁班、计数、更新。没有增加表、数据库迁移或生产触发器。

选退课写入使用 Spring 事务，先读锁定学期，再由公共 `TeachingClassLockMapper` 取得该班更新锁，随后锁定本人学生记录并检查重复、人数与时间；实际 INSERT / DELETE 再取数据库当前时间检查 `[开始, 截止)`。管理员容量调整和删除教学班共用这个锁入口，避免两套规则分离。选课主键仍为“学生、学期、课程”，退课不保留历史。本轮没有数据库迁移或新增依赖。

Maven Wrapper 3.3.4（only-script）来自 Maven Central，固定下载 Maven 3.9.11。Bootstrap CSS 与 MIT 许可证随应用打包，来源为 jsDelivr 的 `bootstrap@5.3.8` 官方 npm 包；没有 CDN 运行时依赖。依赖由 Maven 下载到用户缓存，构建产物、原生 DLL、日志和 Word 锁文件均不入 Git。

开发与存档遵循 [AGENTS.md](AGENTS.md) 和[决策记录](docs/decisions-course-website.md)。初始基线为 `b6ca456`，每个模块均在测试并获得用户验收后单独提交。
