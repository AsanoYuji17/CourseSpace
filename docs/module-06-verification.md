# 教师名单与最终成绩验收记录

日期：2026-12-28（北京时间）。状态：实现与开发侧验证完成，64 项数据库/HTTP 测试及 45 组浏览器检查全部通过，用户已明确验收通过并授权存档。共享内容模块已按用户验收授权单独存档为 `46774ab`，存档后工作区干净，再开始本模块。教师名单与成绩按本次授权单独存档；未推送远程。

## 已实现的行为

- 教师主页增加“我的教学班”，仅显示当前本人授课的班级及实时容量、已选、剩余人数；点击进入该班学号、姓名、最终成绩名单。无授课、无选课学生分别有明确空列表提示。
- 当前授课教师可以查询本班成绩；课程负责人身份不额外授予名单或录分权限。管理员、学生均不能进入教师区域，教师不能跨班访问或录分。
- 选退课截止前不能录分；截止时刻起，以 SQL Server 当前时间判断，可以为该班仍有选课记录且成绩为 NULL 的学生录入一次最终成绩。
- 输入 0 至 100 的整数，点击“核对成绩”后单独显示课程、学期、班号、学生学号、姓名和分数；该步骤不写入。点击“确认录入”才写入，学生随即可以查到。
- Java 在 SQL 执行前检查原始输入，不接受小数、科学计数法、空值、负数及超范围值。NULL 显示“未录入”，0 和 100 正确显示，不将零分当空值。
- 已录入成绩不再提供录入、修改或重置入口，重复和并发请求都不能覆盖。管理员重开选退课时间时，已有成绩保留、已录分记录不能退课，且截止前不能新增录分。
- 管理员更换授课教师后，旧会话名单请求及已打开的确认页提交都会重新检查当前授课安排；新教师可在已有会话操作。
- 学生增加“我的成绩”，只查询本人全部学期的选课成绩。URL 参数不能改为其他学号，不返回其他学生的姓名或成绩。名单、成绩页面标记 `Cache-Control: no-store`。

没有新增表或数据库迁移，仍使用选课记录的 `final_grade`。没有增加成绩修改、更正、批量导入、分项计分、统计、排名、名单导出等功能。

## 路由与事务

- `GET /teacher/classes`：当前教师授课班级。
- `GET /teacher/classes/{term}/{course}/{number}`：本班名单和成绩。
- `GET /teacher/classes/{term}/{course}/{number}/students/{student}/grade`：未录分学生的录入表单。
- 同上路径加 `/confirm` 的 POST：校验输入并显示核对页，不写入成绩。
- 表单路径的 POST：校验 CSRF、角色和具体授课权限，最终单次写入，成功后跳转本班名单。
- `GET /student/grades`：认证学号的本人查分，不接收切换学号的业务参数。

Controller → Service → Mapper 保持既定架构。教师名单 SELECT 自身包含当前工号条件；学生查分 SELECT 自身包含认证学号条件。录分沿用“学期 `HOLDLOCK` 共享锁 → 公共教学班 `UPDLOCK,HOLDLOCK` 更新锁”，与选退课、管理员班级修改协调。等待后重读当前教师、截止时间及指定班级的选课记录；实际 UPDATE 再限定工号、联合班级键、学号、`final_grade IS NULL` 和 `@now >= enrollment_ends_at`，至多一次成功。

数据库 CHECK 保护存储范围，Java 原始字符串校验保护小数输入，事务和条件 UPDATE 保护业务时机与一次性。绕过应用直接运行的 SQL 不受应用授权或一次性规则保护。

## 实际测试与证据

执行 `powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Test-Local.ps1`，真实 SQL Server 临时独立库及真实 HTTP 请求：64 项通过，失败 0、错误 0、跳过 0，其中本模块新增 12 项，原模块回归 52 项。构建、打包通过；[集成结果](evidence/module-06/integration-result.json) 记录每项测试名称及 JAR SHA-256。

新增测试覆盖本人班级与名单范围、课程负责人无授课权、两班名单隔离、空列表、NULL/0/100、核对不写入、学生即时查询、原始分数边界、重复录入、两真实会话同时提交仅一次成功、伪造学号/教师参数、未来和开放学期拒绝录分、授课教师变更后旧会话失权、SQL 锁等待期间教师或时间修改后重查、管理员重开后真实退课使旧确认失效、学生跨号查分、角色、CSRF 和标识格式。

截止前 100 纳秒、恰好截止、截止后 100 纳秒使用生产 SQL 判断表达式在 SQL Server `datetime2(7)` 上验证为拒绝、允许、允许。这是边界表达式测试，不声称 HTTP 能按纳秒调度。锁等待测试观察 `sys.dm_exec_requests` 的真实 `LCK_M_*` 阻塞后再提交修改，未使用睡眠代替“确实排队”的证据。

执行 `powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Test-Browser.ps1`，本机 Chrome 使用打包 JAR，对外请求全部阻断，所有维护和录分只写入新建独立测试库。浏览器脚本检查本轮 8 组及原模块 37 组，全部通过，非预期控制台/脚本错误为 0，对外请求为 0；并发最终确认实际返回 302、409，只有一个成绩写入。结束后已停止自己的测试进程并清理临时库。

- [本轮浏览器结果](evidence/module-06/grades-browser-result.json) · [共享内容回归](evidence/module-06/content/content-browser-result.json) · [选退课回归](evidence/module-06/enrollment/enrollment-browser-result.json)
- [身份回归](evidence/module-06/identity/auth-browser-result.json) · [管理员回归](evidence/module-06/admin/admin-browser-result.json) · [目录回归](evidence/module-06/catalog/browser-result.json)
- [教师教学班](evidence/module-06/teacher-classes.png) · [手机班级列表](evidence/module-06/teacher-classes-mobile.png) · [本班 NULL/0/100](evidence/module-06/roster-grade-boundaries.png) · [空名单](evidence/module-06/empty-roster.png)
- [录入表单](evidence/module-06/grade-form.png) · [手机录入](evidence/module-06/grade-form-mobile.png) · [成绩核对](evidence/module-06/grade-confirmation.png) · [核对后仍未写入](evidence/module-06/student-before-confirmation.png)
- [并发成功方](evidence/module-06/grade-saved.png) · [重复方被拒](evidence/module-06/duplicate-grade-denied.png) · [学生本人查分](evidence/module-06/student-own-grade.png) · [手机查分](evidence/module-06/student-grade-mobile.png)
- [非法分数](evidence/module-06/invalid-score.png) · [负责人不能录分](evidence/module-06/owner-cannot-grade.png) · [旧授课教师确认被拒](evidence/module-06/old-instructor-confirmation-denied.png)

[环境核查](evidence/module-06/environment-result.json) 记录演示库表、人数及 NULL/0/100 计数、测试库清理、本机监听和运行 JAR 哈希。未在演示库自动录入成绩。最终运行副本与构建 JAR 哈希一致，演示库仍有 3 条未录入、1 条零分、1 条满分记录，无剩余临时测试库。源码、模板和证据随本模块等待用户验收。

开发侧查看了桌面名单、成绩核对、越权错误页及手机列表/录入/查分截图，检查中文、NULL/0/100、导航、表格区域滚动及手机页面无横向溢出。沿用现有 Bootstrap 样式，无新增装饰、图标或动画，页面保持最多四种字号。

## 本机复现

1. 运行 `scripts/Start-Local.ps1`。用 `T001` / `Demo@2026` 登录 [我的教学班](http://127.0.0.1:8080/teacher/classes)，进入已结束学期的 DB101 01 班。原样例为 S001 未录入、S002 为 0、S003 为 100，可查看容量 40、已选 3、剩余 37。
2. 开放学期没有录分按钮，直接提交也返回 409。T002 访问上述结束学期的 T001 班级返回 403；仅当管理员把授课教师改为 T002 后才有该班权限，修改课程负责人不能代替授课安排。
3. S002、S003 分别登录 [我的成绩](http://127.0.0.1:8080/student/grades)，分别看到本人 0 和 100，S001 对应显示未录入。查询参数换其他学号不切换身份。
4. 若在原样例上录入，T001 对 S001 点击“录入最终成绩”，填写分数后先核对，学生页仍未录入；确认后学生页立即显示。第二次提交不覆盖，页面不再有录入入口。此操作会按规则保留该分数，没有重置入口。
5. 要反复演示录入，建议管理员新建虚构课程、开放学期及班级，学生先选课，再将该学期截止设为已过去且晚于开始的时刻，随后用该班教师录分。需要并发时使用两个独立浏览器会话，不使用共享 Cookie 的普通标签页。
6. 自动复现全部场景可运行上述测试命令，写入只在临时库，不需要手工改变演示库。

## 未测范围与下一步

未执行物理断网、长期或大规模压力、其他浏览器兼容性、跨主机部署；浏览器阻断外网不等于拔网。未单独模拟“登录成功之后只在成绩请求时数据库中断”，通用数据库错误处理沿用既有模块。

备份恢复、指导书完整核对、最终演示清单和整体报告一致性仍待下一阶段。按 [AGENTS.md](../AGENTS.md) 的“等待用户明确确认当前模块后，再进行 Git 存档和下一模块的开发”，本轮不提前提交名单与成绩模块，也不将最终验收清单勾为通过。
