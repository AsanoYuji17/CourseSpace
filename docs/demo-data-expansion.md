# CourseSpace 答辩演示数据扩充记录

**2026-12-29：演示库事务已提交，开发侧验证通过，用户已明确验收通过；本次脚本、工具和验收材料随本次提交本地存档，未推送远程。** 本次沿用本地存档 `ea32421` 的应用业务代码。原有未提交的启动入口、报告与素材保留，未修改 Word 文档。

## 连接与变更范围

项目目录为 `C:\Users\Administrator\Desktop\CourseSpace`；源库为本机 `PC-20260821FVTQ\SQLEXPRESS` 的 `course_website_demo`，TCP `127.0.0.1:1433`、Windows 集成认证、连接加密 TRUE，SQL Server 17.0.1000.7。

源库最初只有三个教学班，缺少原空班 `DEMO_OPEN/JAVA101/01`。用户已明确确认补回该班（T002、容量30）再扩充，所以实际新增九班。其他七表在实施前与历史最终验收完整摘要一致；实施后逐条保护原账号（包括哈希）、档案、两课简介和负责人、两学期日期、原三章及五条选课。存量业务修改只有 DB101 开放学期 01/02 班容量 2/3 → 30。

表结构、权限、页面、业务代码、登录机制、原始建表和样例脚本及原测试预期不变。新增师生为虚构中文姓名，使用打包应用对应版本的 BCrypt 编码器生成新哈希；新工具、记录和截图不保存密码或账号哈希。默认预览，显式 Apply 与目标库才会写入。不得用本工具自动合并未知数据或清理手工修改。

## 八表前后数量

- `accounts`：6 → 69，新增 63。
- `teachers`：2 → 8，新增 6。
- `students`：3 → 60，新增 57。
- `courses`：2 → 6，新增 4。
- `terms`：2 → 2，新增 0。
- `teaching_classes`：3 → 12，新增 9。
- `chapters`：3 → 30，新增 27。
- `enrollments`：5 → 235，新增 230。

总新增 396 行，另更新两个班的容量。管理员计入账号；成绩位于选课表，无新增业务表。

## 逐班结果

- 开放 `DB101-01`：`T001`，容量 30，已选 29，剩余 1。
- 开放 `DB101-02`：`T002`，容量 30，已选 18，剩余 12。
- 开放 `JAVA101-01`：`T002`，容量 30，已选 30，剩余 0。
- 开放 `JAVA101-02`：`T002`，容量 30，已选 12，剩余 18。
- 开放 `NET101-01`：`T003`，容量 40，已选 26，剩余 14。
- 开放 `NET101-02`：`T007`，容量 30，已选 0，剩余 30。
- 开放 `OS101-01`：`T004`，容量 30，已选 16，剩余 14。
- 开放 `DS101-01`：`T008`，容量 30，已选 21，剩余 9。
- 开放 `SE101-01`：`T006`，容量 30，已选 8，剩余 22。
- 截止 `DB101-01`：`T001`，容量 40，已选 30，剩余 10。
- 截止 `JAVA101-01`：`T002`，容量 40，已选 25，剩余 15。
- 截止 `NET101-01`：`T003`，容量 40，已选 20，剩余 20。

开放学期 160 条全部未录分；截止学期 75 条中 73 条已录入、2 条未录入。总计 162 条未录分，零分不计入未录分。截止学期固定位置为 S001 未录、S002 为0、S003 为100、S008 未录、S009 为86。其余70条按固定种子20261229生成：45–59共4条、60–69共11条、70–79共22条、80–89共24条、90–98共9条。

S011～S060 采用报告行序连续分配222个席位，22人各5条、28人各4条。每课五章，共30章，新正文均包含知识点和实例，新增外链留空。DS101由T005负责、T008授课。

原三条历史选课时间在所属窗口之外，与原样例和历史验收一致，按确认方案保留。230条新增记录按学期、学生、课程稳定排序，从窗口开始时刻逐秒错开，均在窗口内且不晚于执行时数据库时间。

## 执行和复现

在项目根目录运行：

```powershell
# 默认只预览，不写业务表。
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Expand-DemoData.ps1
# 初始状态时先在备份副本演练，不扩充源库。
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Expand-DemoData.ps1 -Mode Rehearse
# 本次实际执行：先重新完整演练，全部通过才提交源库事务。
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Expand-DemoData.ps1 -Mode Apply -Database course_website_demo
# 当前源库的只读核验。
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Expand-DemoData.ps1 -Mode Verify
# 对本次实际数据快照做独立席位、成绩和时间核对。
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Test-ExpandedAssignment.ps1 -AuditPath docs/evidence/demo-expansion/39f2d76dbe7449778be3d33d783b71f6/source-audit.json
# 现有应用回归，使用独立测试库。
.\mvnw.cmd -o -B -ntp verify
```

当前源库已经完整扩充，重跑上述扩充入口只核验并报告零新增、零更新，不重新导入或重置演示记录。重新演示写业务应恢复扩充后备份到新库。原始浏览器验收脚本有四班样例预期，本轮保持不变，不直接用于扩充后源库；本次使用独立新增浏览器检查。

工具需已有JDK21、打包JAR、本机Maven依赖和Chrome/Playwright；不会自动安装新依赖、重建数据库、改学期时间或切换默认数据源。运行证据使用唯一目录，临时日志/JAR放在忽略目录；证据目录存在时拒绝覆盖。

## 实际测试与证据

- [正式写入收据](evidence/demo-expansion/39f2d76dbe7449778be3d33d783b71f6/result.json)：`sourceCommitted=true`、`sourceInserted=396`、`sourceUpdated=2`、`passed=true`。包含八表前后完整有序摘要、逐班人数、成绩数量、备份信息及五个临时库的清理记录。
- [初次只演练收据](evidence/demo-expansion/b008780746984a0e9452541b6b0c9b00/result.json)：源库零写入，独立恢复、重跑不变、编号冲突拒绝、写入后真实断开连接回滚、浏览器及并发检查通过。
- [既有回归](evidence/demo-expansion/39f2d76dbe7449778be3d33d783b71f6/regression-tests.json)：65项真实数据库/HTTP，失败0、错误0、跳过0。
- 正式运行的浏览器共19组：[副本完整流程10组](evidence/demo-expansion/39f2d76dbe7449778be3d33d783b71f6/journey/result.json)、[独立新副本并发1组](evidence/demo-expansion/39f2d76dbe7449778be3d33d783b71f6/race/result.json)、[扩充后恢复库只读4组](evidence/demo-expansion/39f2d76dbe7449778be3d33d783b71f6/restored-expanded/result.json)、[源库只读4组](evidence/demo-expansion/39f2d76dbe7449778be3d33d783b71f6/source-readonly/result.json)。69个账号逐一实际登录、核对身份并POST退出；截图在相邻目录。所有浏览器未出现非预期控制台、页面或HTTP错误，外部请求为0。
- [只读源库数据核对](evidence/demo-expansion/39f2d76dbe7449778be3d33d783b71f6/source-audit.json)：23项SQL断言全通过，包含课程负责人、章节序号及235条虚构选课数据，不含凭据。
- [独立数据验证4组](evidence/demo-expansion/39f2d76dbe7449778be3d33d783b71f6/independent-assignment.json)：不读取SQL临时计划，直接对持久化快照验证全部235席位的报告归属、70条固定种子成绩、230条新增时间及固定成绩位置。
- [入口与兼容测试5组](evidence/demo-expansion/39f2d76dbe7449778be3d33d783b71f6/guard-and-compatibility.json)：省略显式目标、未知目标库、远程地址均拒绝；另在副本补齐原四班基线后实测395行新增、两次容量更新和重跑不变，源库不变。
- [源库再次Apply](evidence/demo-expansion/c8888e20cfd64ad3a4c6b051b609bb83/result.json)及[最终Verify](evidence/demo-expansion/04fdd5b74872452ab1c1aa1d14eefdaa/result.json)：完整目标，只读核验，零新增、零更新。
- [日常8080网站](evidence/demo-expansion/39f2d76dbe7449778be3d33d783b71f6/live-website.json)：真实返回12班、页面和本地Bootstrap均200。

所有选退课、争抢名额、内容修改和88分录入都只发生在副本。源库保留S004/S006/S007未选、DB101-01为29/30、S008未录分的起点，副本录分截图中的88不代表源库被录分。正式流程五库、初演练四库及兼容测试一库均已清理，前后备份保留。

## 保留的两份正式备份

扩充前：

```text
C:\Program Files\Microsoft SQL Server\MSSQL17.SQLEXPRESS\MSSQL\Backup\course_website_demo_expansion_before_5b6ce5b033cd4aaeac3f319c9bce96b4.bak
```

大小 4,640,768 字节，SHA-256：`7cb5260dd20c02dd44eefed433d57c9bd99b790bd7cc4a9f63c90089a510f030`。COPY_ONLY、CHECKSUM、VERIFYONLY、实际恢复及源/恢复摘要核对均通过。

扩充后：

```text
C:\Program Files\Microsoft SQL Server\MSSQL17.SQLEXPRESS\MSSQL\Backup\course_website_demo_expansion_after_a307423ff7ac496f924603cf194a8878.bak
```

大小 5,099,520 字节，SHA-256：`50ffd7d9416c39922d85b092c8e984212ff363d1b0124bc9254c12634f6275f9`。COPY_ONLY、CHECKSUM、VERIFYONLY、实际恢复及源/恢复摘要核对均通过。

恢复始终使用全新随机库名与文件，不使用REPLACE，不覆盖或切换源库。收据记录真实路径与文件摘要；备份不加入Git。若提交后需要排查，优先恢复到新库核对，覆盖原库须另行确认。

## 文件与已知范围

新增两份SQL（03扩充、04只读核验）、PowerShell入口与内部工具、私有管道BCrypt辅助程序、独立持久化数据核验脚本和浏览器检查；更新本决策与运行提示，增加本记录及[简短答辩顺序](expanded-demo-runbook.md)。原始SQL与应用源码保持不变。

本轮仅验证本机Windows、Chrome和SQL Server17；没有做物理断网、跨机/旧版本恢复、大规模性能或长期压力测试，没有设置自动或异地备份。开发中预览脚本的SQL临时表作用域、随机数递归类型问题均在源库写入前发现并修正；首次独立快照检查的Windows PowerShell UTF-8读取问题已修正并通过复测，未影响数据库。最终使用独立证据目录，历史验收文件未覆盖。

本轮实施基线为`ea32421`。用户已明确确认数据扩充验收通过，并授权将本次脚本、工具和验收材料单独本地存档；最终提交号用 `git log -1 --format=%H` 查看。数据库备份、构建产物、凭据、临时文件和其他未提交工作不纳入本次提交，未推送远程。原测试收据及文件哈希保留验收时的状态，不改写为归档后的版本。
