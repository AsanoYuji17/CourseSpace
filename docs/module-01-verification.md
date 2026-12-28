# 首个模块验收记录

日期：2026-12-28（北京时间）。状态：用户已明确验收通过，并授权将本模块单独进行 Git 存档后继续登录与身份模块。初始需求基线为 `b6ca456`；本模块版本可通过 `git log --oneline --grep='feat(基础)'` 查询。

## 本次交付

已实现 Java 21 / Spring Boot 4.1.2 / MyBatis 4.1.0 工程、Windows 集成认证 JDBC、SQL Server 八张表及虚构样例、Thymeleaf 只读教学班目录、本地 Bootstrap、中文故障页、初始化与启动测试脚本，以及数据字典和关系说明。

公开入口仅为 `GET /` 跳转与 `GET /courses`，列表含课程简介、学期、班号、教师、容量、已选人数及剩余人数。查询不读取学生档案、成绩、密码哈希、章节正文或外链；没有登录、选课、成绩写入接口。

## 已执行检查及结果

- **JDBC：通过。** `powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Database.ps1 probe` 经真实 JDBC 查询 SQL Server 17.0.1000.7，`encrypt_option=TRUE`。使用当前 Windows 身份，无数据库密码文件。
- **初始化：通过。** `Database.ps1 init` 新建独立的 `course_website_demo`，建表与样例在同一事务中完成。再次执行时以非零状态拒绝已有库，没有清库或覆盖步骤。
- **构建与集成测试：11 项通过，失败 0、错误 0、跳过 0。** 实际命令为 `powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Test-Local.ps1`，内部执行 Maven `verify`，生成可运行 JAR。[机器结果](evidence/module-01/integration-result.json) 从真实 Failsafe XML 报告提取；原报告位于 `target/failsafe-reports/`，不入 Git。
- **SQL 完整性：通过。** 在每轮新建的随机测试库中，验证重复账号、错误身份档案、无效授课教师、无效教学班外键、关联课程删除、同学期同课跨班重复、零和负容量、相同和倒置时间、成绩 -1 / 101 均被拒绝。验证跨学期选同课可共存，NULL、0、100 正确区分；重复建表主动拒绝。
- **真实 HTTP：通过。** 检查中文与 UTF-8、关联查询及 4 班人数、无选课班的 0 人与剩余数、空列表、存储文本 HTML 转义、隐藏正文及学生信息、静态样式、未知敏感路径 404、目录 POST 405。
- **真实数据库故障：通过。** 另一个应用上下文连接不可用本机端口，目录返回中文 503，不向页面暴露 JDBC URL、异常堆栈；根路径跳转和本地样式仍可用。
- **Chrome 浏览器：6 组通过，失败 0。** `powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Test-Browser.ps1` 使用真实 Chrome 151.0.7922.174 和 Playwright 1.58.2，启动三个独立已打包 JAR，验证正常页面、导航、390px 手机宽度横向滚动、新浏览器缓存加外网拦截、真实空库、真实连接故障和重试。正常页面控制台无错误，无外网请求；故障场景预期的 HTTP 503 单独记录。[浏览器结果](evidence/module-01/browser-result.json)。
- **本机页面复核：通过。** 正常应用监听 `127.0.0.1:8080`。桌面、手机、空状态、故障状态截图已实际打开检查。页面按 Bootstrap 简单表格呈现，没有渐变、装饰图标、动画或重复卡片。
- **临时资源：通过。** 测试只清理本次随机创建的库与进程；日常演示库保留，其他已有数据库未操作。[环境快照](evidence/module-01/environment-result.json) 确认八张表、四个教学班、五条选课、临时测试库剩余 0 个，以及本机回环监听地址。

开发中先遇到 Java NIO 默认临时目录导致 Tomcat 启动失败；最小 `Selector.open()` 探针验证项目内 `.tools/tmp` 可用后，将该 JVM 参数限定于启动脚本和测试进程，重新运行测试通过。另修正了测试中对 Bootstrap 版权头空白的过严断言。这些初轮失败不计入最终通过结果，最终结果有独立记录。

## 人工复现与确认

1. 打开 [本机目录](http://127.0.0.1:8080/courses)。如进程已关闭，在项目根目录运行 `powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Start-Local.ps1`。
2. 核对开放学期数据库 01 班为张老师，人数为容量 2 / 已选 1 / 剩余 1；02 班为李老师，3 / 1 / 2。
3. 核对 Java 班为 30 / 0 / 30，结束学期数据库班为 40 / 3 / 37，页面共四个教学班。页面没有学生名单、成绩、章节正文或登录入口。
4. 查看 [数据字典](database-design.md)、[建表脚本](../sql/01-schema.sql)、[运行说明](../README.md)；如需复测，运行上述两个测试脚本，无须重建演示库。
5. 用户明确确认本模块后，才会暂存相关文件、提交本模块并进入登录与身份模块。

## 截图

桌面目录：

![桌面教学班列表](evidence/module-01/catalog-desktop.png)

其他截图：[手机初始视图](evidence/module-01/catalog-mobile.png)、[手机横向滚动](evidence/module-01/catalog-mobile-scrolled.png)、[外网请求拦截后的全新缓存加载](evidence/module-01/catalog-local-assets.png)、[空列表](evidence/module-01/empty-state.png)、[故障提示](evidence/module-01/error-state.png)。本轮视觉检查未发现需要调整的装饰或布局，因此未另造前后对比图。

## 未测范围和已知限制

- **物理断网未执行**，避免中断用户现有网络。已验证已打包 JAR 新进程启动及浏览器阻断外网后的全新缓存加载；不能把该结果表述为物理断网验收通过。
- 登录身份、负责人更换、选退课时间、并发抢最后一席、容量调整事务、成绩录入与越权查询均留待对应模块。当前没有这些接口，不能将目录隐藏信息视为完整身份授权验证。
- 数据库 INT 列可能对 SQL 小数输入隐式转换；后续成绩接口必须先拒绝非整数原始输入。数据库 CHECK 只验证存储范围，本轮未实现成绩小数请求校验。
- 本机服务器为 SQL Server 17，未在实际 SQL Server 2016 实例复测；脚本仅采用 2016 已支持的语法。备份恢复、视图/过程/触发器要求核对、报告和三种身份完整演示属于最终验收，尚未执行。
- 当前以具有建库权限的 Windows 账号进行本机演示。初次联网准备、匹配的 x64 认证 DLL 和 JDK 21 是运行前提；已有演示库不会自动重置，开放学期窗口也不会随启动刷新。

本模块实现、测试、脚本、截图及文档随用户验收后单独存档。构建产物、DLL、日志、工具依赖和原有 Word 临时锁文件由 `.gitignore` 排除，没有删除原文件，也未推送远程。
