# 学生选退课与并发控制验收记录

日期：2026-12-28（北京时间）。状态：实现与开发侧验证完成，等待用户明确验收，本模块未提交。管理员维护已按授权单独提交为 `3369fa8`；此前版本和原有文件保留，未推送远程。

## 实现与边界

学生主页增加“选课教学班”“我的课程”，服务端按当前登录学生查询及写入。列表展示简介、学期时间、班号/教师及容量/已选/剩余；不返回其他学生信息或最终分数。选课前可看章节标题大纲，正文及外链仍由下一模块实现。

- `GET /student/classes`：教学班与当前学生的选择状态；`GET /student/enrollments`：本人全部学期的课程。
- `GET /student/courses/{course}/outline`：课程简介及有序章节标题，查询不读取正文和资料链接。
- `POST /student/classes/{term}/{course}/{number}/enroll`：为当前学生选课，忽略浏览器提交的其他学号；成功转至我的课程。
- `GET /student/enrollments/{term}/{course}/{number}/drop`：仅确认本人退课；同路径 POST 才删除记录并释放名额。
- 选退课使用 `[开始, 截止)`；重复同班、同课跨班、满员、开始前及截止后均拒绝。同一门课程跨学期可选择；改选先退再选，不提供原子换班或候补。
- 退课还要求最终成绩为 NULL，0 分也视为已录分，防止管理员重开时间后删掉成绩。没有成绩录入或查分入口。

所有写入保留 CSRF、URL 角色限制和业务方法的学生身份限制。HTTP 409 表示当前时间、重复、满员或录分状态冲突，404 表示没有该教学班或没有本人的指定选课，400 表示标识格式错误。GET 选课返回 405，不会写入。

## 并发与时间设计

每次选退课在同一个 Spring 事务中执行：学期共享锁 → 教学班 `UPDLOCK,HOLDLOCK` → 本人学生记录更新锁 → 检查重复和人数 → 写入。学期锁让管理员不能在事务中途改动选退课窗口；同一学生记录锁将其并发选择串行，数据库“学生、学期、课程”主键继续兜底。

管理员容量调整与教学班删除改用公共 `TeachingClassLockMapper`，与学生写入锁同一主键行。持班锁后才能计数、校验容量或更改人数。最后一席由一个事务先完成，后续事务重读人数后拒绝，不依赖页面剩余数。

检查时间使用 [SQL Server SYSDATETIME](https://learn.microsoft.com/en-us/sql/t-sql/functions/sysdatetime-transact-sql)，实际 INSERT / DELETE 内重新取得数据库时间，以写入语句的时间为准；不接收浏览器时钟，也不使用请求刚到达时的旧时间。开始包含、截止排除的 SQL 条件供列表和写入共享。锁的语义参考 [SQL Server 表提示](https://learn.microsoft.com/en-us/sql/t-sql/queries/hints-transact-sql-table)。

没有修改表、样例数据或数据库全局设置，没有新增依赖。退课仍按已确认方案删除当前记录，不保留历史。手工 SQL 或其他应用写入若绕过锁序，不属于本应用并发保证。

## 实际测试

`powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Test-Local.ps1` → **41 项通过，失败 0、错误 0、跳过 0**。真实 SQL Server、实际 HTTP、真实认证与 CSRF，没有替换数据库或认证；12 项为本模块，29 项为原模块回归。[集成结果](evidence/module-04/integration-result.json) 从实际 Failsafe XML 提取，原始报告在 `target/failsafe-reports/`。

本模块测试覆盖：

- 选课、重复、跨班拒绝、GET 无副作用、退课释放和改选；两个独立会话抢最后一席仅一次成功，释放后另一人可选。
- 同一学生两个登录会话同时选两个班，只产生一条选课；跨学期选同课允许。
- 三轮实际学生选课与管理员缩容同时提交：或者选课成功、缩容拒绝，或者缩容成功、选课因满员拒绝，最终人数始终不超过容量。
- 未开始及已截止学期均拒绝选退；直接在 SQL Server 对实际共享时间条件验证开始前 100ns、恰好开始、截止前 100ns、恰好截止，结果为 0/1/1/0。此项验证 SQL 条件，不声称 HTTP 能精确调度到 100ns。
- 对选课、退课分别持有真实班锁，并从 `sys.dm_exec_requests` 确认 HTTP 请求已阻塞；等待数据库时间越过截止后释放锁，两请求均返回冲突，选课未新增、退课未删除。
- 伪造其他学号无效，别人选课不能查询或删除；教师、管理员和匿名身份、缺失 CSRF、无效编号及不存在班级均拒绝。
- 已录分的 0 / 100 分记录在开放窗口内仍不能退；空课表及标题大纲正常，大纲没有正文和链接。

初轮有一项测试将已声明 POST 路径的 GET 状态预期写为 404，实际 Spring 正确返回 405；修正断言并核对记录不变后，全套 41 项通过。之后仅将大纲次级标题调整为正文级粗体以收敛字号，重新打包并对最终包运行浏览器检查，Java 逻辑未改变。

`powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Test-Browser.ps1` → **选退课 6 组、原模块回归 23 组通过**，使用真实 Chrome 和临时 SQL Server 库。浏览器同时点击抢同一席位，实际 POST 一个 302、一个 409；胜者退课后败者能选，管理员列表显示容量 1 / 已选 1 / 剩余 0。

- [选退课浏览器结果](evidence/module-04/enrollment-browser-result.json)：实际竞态状态、空课表、大纲、手机横向滚动、陈旧跨班表单拒绝、退课改选、学生隔离、前后时间限制、并发抢位和实时人数。
- [管理员 9 组回归](evidence/module-04/admin/admin-browser-result.json)、[登录 8 组回归](evidence/module-04/identity/auth-browser-result.json)、[目录 6 组回归](evidence/module-04/catalog/browser-result.json)。无非预期控制台错误、无外网请求，预期错误单独记录。
- [环境记录](evidence/module-04/environment-result.json)：演示库数量、启用账号、临时库剩余数及回环监听；测试的新增、退课和删除只发生在临时库，没有向演示库写入测试记录。

## 用户验收步骤

1. 刷新页面或打开 [学生选课页](http://127.0.0.1:8080/student/classes)。用 `S003` / `Demo@2026` 登录，其开放学期尚未选课，可选择数据库 01 班并在我的课程查看。
2. 再选择同课其他班应受限制；在我的课程点击退课并确认后，原班已选数减少，再选另一位教师的班。结束学期的选退课操作应被拒绝。
3. 用 S001 查看大纲，确认只有章节标题；不能取得正文。用另一学生查看我的课程，不能看到前一学生的新增课程。
4. 管理员可新建一个容量 1 的虚构班，在普通窗口和无痕窗口（或不同浏览器）分别登录两个学生，同时选课，只应有一人成功。普通标签页共享 Cookie，不应用作两个身份。管理员班级列表应同步人数；胜者退课后另一人可选。
5. 确认本模块后，才提交并开始共享教学内容与访问控制。最终整体验收清单仍待后续模块全部完成后重跑。

## 截图与视觉核对

[选课教学班](evidence/module-04/available-classes.png) · [空课表](evidence/module-04/my-courses-empty.png) · [标题大纲](evidence/module-04/course-outline.png) · [手机列表滚动](evidence/module-04/classes-mobile-scrolled.png) · [退课确认](evidence/module-04/drop-confirmation.png) · [改选成功](evidence/module-04/reselected-course.png) · [跨班重复拒绝](evidence/module-04/duplicate-cross-class.png) · [抢位胜者](evidence/module-04/last-seat-winner.png) · [抢位败者](evidence/module-04/last-seat-loser.png) · [管理员实时人数](evidence/module-04/admin-live-counts.png)。

页面沿用简洁表格和现有 Bootstrap，未增加装饰图标、渐变、卡片或动画。大纲次级标题收为正文级粗体；宽表在自身区域滚动，不使手机页面横向溢出。

## 未测与限制

- 未实现共享正文及外链访问控制，退课后直接请求正文的撤权验收留待共享内容模块；也未实现负责人编辑、教师名单或成绩录查。
- 只验证了本机 SQL Server 的功能与小规模并发，没有做大规模压力、多个应用实例或故障恢复测试。
- 未物理断网、未等待完整会话超时、未在实际 SQL Server 2016 实例复测，未执行备份恢复及最终完整验收。
- 时间依赖 SQL Server 主机时钟，本机演示按北京时间维护。管理员直接 SQL 写入或外部程序须遵守同样的锁和业务约束。

本模块代码与证据保持未提交，等待用户验收。旧版本、指导书和原用户材料均保留。
