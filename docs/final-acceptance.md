# 最终整体验收记录

日期：2026-12-28（北京时间）。开发侧已确认范围的整体验证通过：65 项数据库/HTTP、45 组原模块浏览器、8 组连贯演示和 4 组恢复库浏览器检查均通过，用户已明确确认最终验收通过。名单与成绩已按本次授权提交为 `7b6e0fc`，存档后工作区干净，再开始最终验收。最终阶段的故障处理修复、工具和验收材料按用户本次授权随此记录单独存档；没有推送远程或改写历史。

## 验证入口与可复现证据

```powershell
# Maven 使用已准备的本机依赖缓存，重新清理构建并执行真实数据库/HTTP 测试。
.\mvnw.cmd -o -B -ntp clean verify

# 完整命令含上述构建、浏览器回归、连贯演示及真实备份恢复。
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Test-Final.ps1
```

本次先执行离线 clean verify，随后以 `scripts/Test-Final.ps1 -SkipBuild` 复用刚刚验证且源码/模板未变化的 JAR。集成测试连接真实 SQL Server，浏览器使用本机 Chrome 及打包应用，不使用 H2 或权限模拟。测试全部用独立随机库，最终连贯演示的业务数据全部通过管理员和师生页面创建，不写入原演示库。

- [最终汇总](evidence/final/final-result.json)：基线 Git、JAR SHA-256、分项计数和备份位置。
- [65 项集成测试](evidence/final/integration-result.json)：构建和每项真实数据库/HTTP 测试名称。
- [8 组连贯演示](evidence/final/journey/final-journey-result.json)：真实跨模块流程及预期拒绝请求。
- [目录](evidence/final/regression/catalog/browser-result.json)、[身份](evidence/final/regression/identity/auth-browser-result.json)、[管理](evidence/final/regression/admin/admin-browser-result.json)、[选退课](evidence/final/regression/enrollment/enrollment-browser-result.json)、[内容](evidence/final/regression/content/content-browser-result.json)、[成绩](evidence/final/regression/grades-browser-result.json)：45 组原模块浏览器回归。
- [真实备份恢复](evidence/final/backup-restore-result.json) · [恢复后应用读取](evidence/final/restored/restored-browser-result.json) · [最终环境](evidence/final/environment-result.json) · [产品源码清单](evidence/final/source-manifest.json)。

## 功能与权限逐项结果

- **登录与身份：通过。** 管理员创建教师、学生和可用账号；三角色实际登录及 POST 退出；角色主页隔离，错误密码、不可用账号、CSRF 与被删除账号旧会话均回归。证据：身份/管理员回归、AuthenticationIT、AdminMaintenanceIT。
- **师生与账号维护：通过。** 师生增删改查、全局账号冲突、创建/删除事务、引用限制和编号边界。新建两教师四学生在最终连贯流程成功登录。证据：AdminMaintenanceIT 及连贯演示第 1 组。
- **课程、学期与教学班维护：通过。** 负责人和授课教师分离，窗口先后关系、正整数容量、唯一班号、不可低于实时人数、默认禁止删除引用数据。证据：CatalogDatabaseIT、AdminMaintenanceIT 和管理员浏览器回归。
- **共享内容：通过。** 两班读取同一课程章节，授课本身不授予编辑权；负责人可维护而无需授课；交接保留原章节，旧会话新增/修改/删除均失权；纯文本转义和外链协议限制。证据：SharedContentIT、内容回归、连贯演示第 2、3 组。
- **学生选退课：通过。** 学期同课跨班重复被拒，容量与数据库时间控制；退课删除当前记录、释放名额并可改选；两会话抢最后一席只有一次成功；与管理员缩容并发、锁等待越过截止、开始前/截止后等边界回归。证据：StudentEnrollmentIT、选退课回归、连贯演示第 2、4、5、6 组。
- **学生正文授权：通过。** 选前大纲只返回标题，选后正文和外链可读；退掉唯一同课选课后直接详情请求被拒；其他学期同课记录仍存在时保留相应权限。证据：SharedContentIT、内容回归及连贯演示第 4 组。
- **教师班级、名单与录分：通过。** 仅当前授课教师查看本班名单和成绩，人数/余量实时计算；负责人不能跨班录分；截止后先核对再一次性写入，NULL/0/100 分明，原始小数/超范围/重复/并发被拒，交接授课教师或重新开放时间后旧确认重查。证据：TeacherGradesIT、成绩回归及连贯演示第 6、7 组。
- **学生本人查分：通过。** 录分后本人及时可读；查询参数不能指定他人；教师、管理员不能进入学生区域代查。证据：TeacherGradesIT、成绩回归及连贯演示第 7 组。

## 工程、数据库与故障结果

- **通过：离线清理构建、打包、启动及真实 JDBC。** `mvnw.cmd -o -B -ntp clean verify` 使用缓存成功，65 项测试全部通过。应用只监听回环地址，JDBC Windows 集成认证及加密连接保留，Bootstrap 与本地样式随 JAR 提供。
- **通过：建表、样例及完整性约束。** 在新建独立库实际执行原 SQL；重复账号、无效外键、同课跨班、容量、时间、成绩边界和重复初始化保护均测试。八表结构无迁移，原生产建表/样例脚本未修改。
- **发现并修复：事务建立失败返回 500。** 登录后只让独立测试库离线，读取本班名单/本人查分/管理员列表均为 503，但录分建立事务抛出 `CannotCreateTransactionException` 时最初未被通用数据库错误处理覆盖。现将该类型纳入同一 503 处理，不显示连接或堆栈细节。真实故障测试已从失败变为通过，恢复库在线后读取正常，失败录分未写入，原 64 项全部回归通过。没有新增业务功能或更改技术栈。
- **通过：备份文件、实际恢复、完整性与恢复后应用读取。** COPY_ONLY/CHECKSUM、VERIFYONLY、恢复到全新数据库、源/恢复 CHECKDB、恢复 CHECKCONSTRAINTS、八表数据与列/约束摘要一致、源库前后不变，恢复应用中三角色读取及 NULL/0/100 均通过。测试库已清理，备份保留，具体路径和文件摘要见收据。本次保留文件为 `course_website_demo_copy_only_bd20ce53a60449eb9fe59c5c7438ef41.bak`（4,509,696 字节），SHA-256 为 `94fdccd9af7988f92ceea59e163740e38827953cab1154f24f42258676a42329`。
- **部分验证：离线使用。** 离线 Maven 缓存构建、新 JAR 进程启动、全新浏览器缓存及所有对外请求阻断均通过；未关闭本机网卡，因此“物理断网重启”仍列未测。外部资料目标网站本身不包含在本地可用性承诺中。

## 决策记录中的六条演示核对

1. 负责人教授 01 班、另一教师教授 02 班，两班共享且只有负责人编辑；负责人不能给 02 班录分：连贯演示第 2 组、SharedContentIT、TeacherGradesIT。
2. 更换负责人接管原章节、旧会话失去编辑权：连贯演示第 3 组及内容回归。
3. 同学期同课不能跨班重复；退课改选与人数更新：连贯演示第 2、4 组及选退课回归。
4. 最后一席并发只有一人成功；开始前和截止后不能选退课：连贯演示第 5、6 组及 StudentEnrollmentIT 的未来窗口、精度表达式和实际锁等待截止测试。
5. 退课且没有其他选课后直接章节详情不能获取正文、外链：连贯演示第 4 组、SharedContentIT。
6. 已截止学期录分，NULL/0/100、非法小数/范围、重复和越权查分：连贯演示第 6、7 组、TeacherGradesIT 和成绩回归。

逐步截图：[管理员开两班](evidence/final/journey/01-admin-created-two-classes.png)、[同课跨班拒绝](evidence/final/journey/03-cross-class-duplicate-denied.png)、[旧负责人拒绝](evidence/final/journey/05-old-owner-denied.png)、[退课撤权](evidence/final/journey/07-drop-revokes-direct-body.png)、[人数更新](evidence/final/journey/08-drop-reselection-live-counts.png)、[最后一席](evidence/final/journey/09-last-seat-loser.png)、[最终名单](evidence/final/journey/10-final-roster-zero-full.png)、[本人零分](evidence/final/journey/11-student-grade-0.png)、[本人满分](evidence/final/journey/11-student-grade-100.png)。开发侧已查看最终名单、退课撤权和恢复库名单等截图，并核对手机布局回归图，中文、名额、成绩及当前身份导航正常。

## 演示、报告与未测范围

[演示说明](demo-runbook.md)、[备份恢复说明](backup-and-restore.md) 和 [指导书/报告核对](report-alignment.md) 对应现有实现，没有把 Mapper SQL 描述成不存在的生产视图、存储过程或触发器。重新读取指导书未改变原 Word 文件。项目中没有个人设计报告全文，不能验收未提供的报告排版、图表、引文和个人心得；任务书、班内名额及教师补充要求也未取得。

未测：物理网卡断开、SQL Server 2016 实例、跨机器/更早版本恢复、其他浏览器、长期或大规模压力、异地和定时备份。当前使用本机 Windows 身份及本地证书信任，未交付公网部署、应用专用最小权限数据库账户或审计系统。已有实现不含成绩更正，手工演示写入后不能通过应用重置。

当前运行 JAR 与已验证构建的 SHA-256 均为 `85a4d760ff7683e0fb07064ce3b62c673e53cf1ecc80c92313715cd0259d1a15`，本机应用已更新并继续监听 `127.0.0.1:8080`；源演示库仍为八表、六账号、四班、五条选课、三章，成绩为三条 NULL、一条 0、一条 100，无剩余测试库。

最终通过表示已确认范围的软件开发侧检查通过；上述未测项和个人报告仍如实保留，不据此声称课程设计全部材料已由指导教师验收。用户已明确确认最终验收通过，授权将本阶段修复、工具和验收材料进行 Git 存档。最终提交包含本记录及相应修复、工具和证据，提交号以 `git log -1 --format=%H` 为准，由本次存档完成后报告。
