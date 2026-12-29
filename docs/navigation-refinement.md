# 目录入口、返回导航与未保存提示验收记录

2026-12-29。用户已认可[完整方案](decisions-navigation-refinement.md)，并明确确认本轮界面调整验收通过，授权将两轮导航、个人主页及返回操作的代码、工具和验收材料一并本地Git存档，不推送远程。实施基线为 `a523ede742f1c9291788b809d9fa077c5fff83fb`；首轮改动和证据均纳入本次存档。提交号使用 `git log -1 --format=%H` 查看。

## 最终行为

- 全站第一层左侧显示不可点击的“课程教学网站”；右侧仍是姓名、身份及退出，匿名页面提供登录。
- 第二层保留角色功能菜单，“全部课程与教学班”统一在最右侧，使用相同字号、间距和当前项阴影。手机宽度不足时，目录入口单独一行右对齐。管理员菜单项目保留；匿名及错误页同样使用公共顶栏。
- 下级页标题下方左侧提供小号描边返回按钮，写明目的地；原有重复的大纲、取消和返回链接合并。主页和顶级列表不增加返回按钮。
- 教师大纲返回教学内容，章节阅读／发布／修改／删除确认返回该课程大纲；名单返回我的教学班，录分返回名单，成绩核对返回录分表单。学生退课确认返回我的课程。管理员五类新增／修改／删除确认返回对应列表。
- 学生列表进入大纲时带两种预定义来源 `classes` 或 `enrollments`；章节与大纲往返保留来源，当前功能项也与该来源一致。直接访问时依据已有阅读权限选择默认列表，不增加数据库查询。非法来源按默认值处理，不能指定外站或改变权限。
- 业务编辑表单修改后，返回、顶部导航、退出会提示“内容尚未保存，是否放弃修改并离开？”。取消则停留并保留输入，确认才离开；恢复原值后不再提示。正常保存、核对和确认提交不误提示，校验失败后仍保留离开保护。刷新使用浏览器原生提示。
- 不自动保存草稿，不使用本地存储缓存密码或成绩。成绩核对页返回录入表单不写库，沿用原来重新填写分数的行为。

公共返回片段位于 `templates/fragments/navigation.html`，离开提示使用随应用打包的 `static/js/navigation.js`，仅在明确标记的业务编辑表单启用。安全配置只增加本地脚本的公开 GET 访问；登录、CSRF、角色及数据权限、SQL、事务和一次录分规则不变。

## 实际测试

环境：Windows、JDK 21、SQL Server 本机实例、Chrome 151.0.7922.174。数据库／HTTP和所有业务写入测试均使用独立临时库，浏览器目录断言使用原四班样例，与日常十二班演示库隔离。

```powershell
# 65 项真实数据库／HTTP，失败 0、错误 0、跳过 0，BUILD SUCCESS。
.\mvnw.cmd -o -B -ntp verify

# 123 组浏览器检查，失败 0；证据写入本次新目录。
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Test-Browser.ps1 -Navigation -Final -EvidenceDirectory docs/evidence/navigation-refinement/run-03
```

浏览器分组：原模块 45（目录6、身份8、管理9、选退课6、内容8、成绩8），原导航37，本轮新增33，跨模块连贯演示8，合计123。所有回执的非预期页面／控制台／HTTP错误、非预期对话框及外部请求均为零；预期403、409、503及输入校验错误继续逐项断言。

本轮33组实际检查涵盖：

- 三种身份及匿名的纯文字项目名、唯一目录入口、桌面同排右对齐和390px独行右对齐；目录实际点击及选中状态。
- 教师各类下级页返回、成绩确认前返回且NULL不变，学生两条完整往返路径、直接访问及恶意来源回退、越权阅读仍拒绝，退课确认返回不执行退课。
- 管理员五类记录的新增、修改、删除确认页面均通过真实点击返回所属列表，不执行这些业务写入。
- 章节正文取消离开保留输入、确认离开不保存，顶部目录／角色菜单／退出的保护；刷新原生对话框取消后保留正文。正常保存实际写入并可重新阅读。
- 管理员姓名修改后提示、恢复原值后直接返回；成绩输入放弃后仍未录入；服务器拒绝输入后离开仍提示；确认放弃后POST退出正常。
- 师生章节及管理员表单的手机截图、键盘焦点和溢出。专项记录了12个预期对话框，均符合预期。

旧业务测试只适配了主动离开已拒绝表单时新增的原生离开提示，原业务、持久化、越权及并发断言均保留。专项单独验证取消与确认两种结果，任何其他对话框仍导致失败。

首轮因新测试误用了扩充库中的名称而未找到原始样例行；改为原始稳定编号及正确课程名。第二轮取消刷新后测试仍等待并不会发生的导航而超时；改为断言原生对话框取消、当前页面及输入均保留。均为测试脚本修正，没有放宽页面行为断言；完整第三轮通过。两轮原始失败回执保存在 `run-01`、`run-02`，最终结果使用 `run-03`。

机器证据：[汇总](evidence/navigation-refinement/verification-summary.json)、[数据库／HTTP分组](evidence/navigation-refinement/database-http-results.json)、[33组专项与对话框](evidence/navigation-refinement/run-03/refinement/result.json)、[原37组导航](evidence/navigation-refinement/run-03/navigation/result.json)、[连贯演示](evidence/navigation-refinement/run-03/journey/final-journey-result.json)。复现时使用另一个新的 `-EvidenceDirectory`，避免覆盖材料。

## 前后截图与本机运行

修改前与部署后的截图均由日常源库真实账号登录、只读浏览、退出取得；没有保存章节、姓名或成绩。桌面1440×1000，手机390×844。

- 教师主页：[修改前](evidence/navigation-refinement/before/teacher-desktop.png) → [修改后](evidence/navigation-refinement/live/teacher-desktop.png)
- 教师章节：[修改前](evidence/navigation-refinement/before/teacher-chapter-desktop.png) → [修改后](evidence/navigation-refinement/live/teacher-detail-desktop.png)
- 学生手机主页：[修改前](evidence/navigation-refinement/before/student-mobile.png) → [修改后](evidence/navigation-refinement/live/student-mobile.png)
- 学生手机章节：[修改前](evidence/navigation-refinement/before/student-chapter-mobile.png) → [修改后](evidence/navigation-refinement/live/student-detail-mobile.png)
- 管理员：[手机主页](evidence/navigation-refinement/live/admin-mobile.png)、[修改表单](evidence/navigation-refinement/live/admin-detail-desktop.png)
- 键盘焦点：[教师手机章节](evidence/navigation-refinement/run-03/refinement/teacher-chapter-mobile.png)、[学生手机章节](evidence/navigation-refinement/run-03/refinement/student-chapter-mobile.png)、[管理员手机表单](evidence/navigation-refinement/run-03/refinement/admin-edit-mobile.png)

按 de-slop 核对了重复入口、文案、单层面板、字号和装饰。新增返回仅作为小型操作入口；没有添加装饰图标、渐变、统计或外部依赖。鼠标悬停时描边按钮变为灰底，这是Bootstrap原有反馈。

本机8080已重启为测试通过的打包版本，三种身份的主页和详情均再次完成桌面、手机及退出检查。运行包与target包SHA-256一致，见[部署后复核](evidence/navigation-refinement/live-smoke.json)。重新登录即可验收。

## 数据保护和未测范围

源库八表完整有序摘要与修改前一致：[修改前](evidence/navigation-refinement/source-before.json)、[修改后](evidence/navigation-refinement/source-after-tests.json)。所有本轮测试应用和临时数据库已清理，仅日常8080应用保留。前一轮界面证据逐文件校验与原manifest一致，原SQL、报告、素材和历史验收材料保留。

归档时对这两个新证据目录的JSON关闭Git换行转换，保持回执原字节；工作区及暂存区实际对象均按两份manifest校验，共508条匹配。其余源码和历史文件的换行规则保持原样。

本轮未测其他浏览器、真实手机硬件、辅助阅读器、物理断网及实际关闭浏览器进程。Chrome原生刷新提示已测；页签关闭提示受浏览器限制。离开保护需要启用JavaScript，未自动保存的内容仍需由用户主动保存。浏览器阻断外部请求验证了本地脚本与样式，未重新执行备份恢复，沿用已有验收记录。

人工复核可分别登录教师、学生和管理员，查看目录位置及下级返回；学生从两个列表各走一次“大纲→章节→大纲→列表”。教师或管理员填写少量临时输入后点击返回，先选择留下，再选择放弃，核对未保存；避免在源库点击最终保存、删除、退课或确认录分。用户现已明确验收通过，并授权本次本地Git存档。测试时的JSON回执和摘要保留原时间及状态，验收结论以本记录及项目决策记录为准。
