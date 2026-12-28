# 共享教学内容与访问控制验收记录

日期：2026-12-28（北京时间）。状态：开发侧验证完成（52 项数据库/HTTP、37 组浏览器均通过，失败/错误/跳过均为 0），用户已明确验收通过并授权存档。本轮开始先按用户验收授权将选退课单独提交为 `babb3f7`，确认工作区干净后开发。共享内容模块按本次授权单独存档；未推送远程。

## 已实现的行为

- 教师主页“教学内容”显示本人负责或授课的课程，课程负责人可发布、修改、确认删除章节；仅授课教师可阅读，不能编辑。负责人不必在任何班授课。
- 章节归课程，所有教学班及学期共享同一份正文。序号为正整数且同课唯一，按序号排序；标题非空、最长 200 个 UTF-16 字符。正文可空，按纯文本转义显示并保留换行，不解析 HTML。
- 可选外链最长 2000 字符，只接受有效 http/https 绝对地址且不含账号信息。空链接保存 NULL；历史数据库中不安全的链接也不会输出到阅读页。链接使用新标签及 `noopener noreferrer`，不自动访问外站。
- 管理员更换负责人保留章节和授课安排。旧会话提交新增、修改、删除时均重新核对负责人；新负责人在原会话即可接管，无须退出再登录。原负责人若仍任课，可继续只读；若也不任课，不再出现在其课程列表。
- 学生选课前仅看简介与大纲标题；任一学期保留该课程选课记录即可阅读正文和资料链接。退课后没有其他同课选课记录时，旧详情 URL、刷新及伪造学号请求均不能返回正文和外链；另一学生不受影响。
- 管理员不额外获得教师或学生内容权限；保留登录角色隔离及 CSRF。权限错误页保留当前身份导航，避免误显示为未登录。

没有新增数据库表、依赖、上传、视频托管、名单、成绩或编辑历史功能。沿用现有八表，原演示库无须迁移；原章节数据启动后可直接使用。

## 路由和关键实现

- `GET /teacher/courses`：负责或授课的课程。
- `GET /teacher/courses/{course}/outline`：教师大纲与按权限显示的维护入口。
- `GET /student/courses/{course}/outline`：学生大纲，仅在有选课关系时显示详情链接。
- `GET /teacher/courses/{course}/chapters/{id}` 及学生对应路径：权限过滤后的正文和外链。
- 负责人使用教师路径的 `GET .../chapters/new`、`POST .../chapters` 发布；`GET .../{id}/edit`、`POST .../{id}` 修改；`GET .../{id}/delete` 确认、同路径 POST 删除。GET 不执行删除。

Controller → Service → Mapper 保持原架构。Service 的角色限制和 SQL 的课程范围分别校验。大纲投影仅有章节 ID、序号、标题；正文 SELECT 同时限制课程/章节配对及当前学生 `EXISTS` 选课关系，避免先缓存访问许可再无条件读取正文。课程负责人写事务持有课程 `HOLDLOCK` 共享锁至提交，管理员交接需要更新该行，与正在执行的章节写入互斥。排队旧请求在交接提交后重查失败，不能越权写入。

内容响应设置 `Cache-Control: no-store`，提示浏览器不要缓存。该设置及权限检查不能撤回用户已经阅读、截图、复制的正文，也不能控制公开外部网站的访问。

## 实际验证及证据

执行 `powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Test-Local.ps1`，连接真实 SQL Server，使用随机独立临时库及真实 HTTP 会话，未使用 H2 或模拟权限。最终运行 `verify` 构建、打包和全部 52 项通过，耗时 59.164 秒；其后代码未改动。详细结果见 [集成测试结果](evidence/module-05/integration-result.json)。

新增 11 项共享内容测试，覆盖：不授课负责人完整增改删；两班共享；授课只读与直接伪造请求；管理员交接和三个旧表单失权；原负责人仍授课时只读；课程行被交接事务锁定期间旧负责人写请求真实排队后拒绝；退课后原会话失权；另一学期选课保留权限；未选课及课程/章节交叉篡改；正文和标题 HTML 转义与危险历史外链抑制；序号、标题、URL 边界及冲突回滚；角色、CSRF 和 GET 无删除副作用。另回归原 41 项基础、身份、管理员和选退课测试。

执行 `powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Test-Browser.ps1`，启动独立打包 JAR 测试进程，在本机 Chrome 中实际点击表单，写入只在专属临时库。共享内容 8 组，原模块回归 29 组，最终全部通过，无非预期控制台/脚本错误，对外请求为 0。脚本阻断浏览器对外请求，正文中的外链未点击；控制台、脚本及非预期 HTTP 错误均使脚本失败。

- [共享内容浏览器结果](evidence/module-05/content-browser-result.json)
- [选退课回归](evidence/module-05/enrollment/enrollment-browser-result.json) · [管理员回归](evidence/module-05/admin/admin-browser-result.json) · [身份回归](evidence/module-05/identity/auth-browser-result.json) · [目录回归](evidence/module-05/catalog/browser-result.json)
- [负责人入口](evidence/module-05/owner-outline.png) · [授课教师只读](evidence/module-05/instructor-read-only.png) · [学生阅读](evidence/module-05/student-shared-body.png)
- [桌面发布表单](evidence/module-05/chapter-form-desktop.png) · [手机发布表单](evidence/module-05/chapter-form-mobile.png) · [手机纯文本阅读](evidence/module-05/chapter-body-mobile.png)
- [未选课大纲](evidence/module-05/pre-enrollment-outline.png) · [旧负责人表单被拒](evidence/module-05/old-owner-stale-session-denied.png) · [新负责人接管](evidence/module-05/new-owner-takes-content.png)
- [退课后直达被拒](evidence/module-05/dropped-student-direct-denied.png) · [退课后大纲](evidence/module-05/dropped-student-outline.png) · [重复序号](evidence/module-05/duplicate-position.png) · [删除确认](evidence/module-05/delete-shared-confirmation.png)

首次数据库测试有一处断言将无匹配章节的删除预期为 403，实际安全返回 404，修正断言后重跑通过。首次浏览器流程全部通过，截图检查发现权限错误页未携带当前身份，已修复并再次执行全部 52 项及 37 组，最终通过。

开发侧已查看最终桌面和手机截图，检查中文、导航、长文本换行、表单和正文宽度、纯文本转义。沿用已有 Bootstrap 样式，不新增装饰、图标库或动画，字号不超过四种。

## 本机复现

1. 运行 `scripts/Start-Local.ps1`。打开 [教师教学内容](http://127.0.0.1:8080/teacher/courses)，登录 `T001` / `Demo@2026`，进入 DB101。发布一个未使用序号的虚构章节，再修改正文、链接及确认删除。
2. 退出后以 `T002` 登录，可读 DB101，但无维护入口，直接访问 T001 刚才的修改地址应返回 403。T002 是 JAVA101 负责人，可维护 JAVA101。
3. 分别以 S001、S002 登录，从“我的课程”进入 DB101 大纲、同一章节，两人阅读内容相同。未选课学生对 JAVA101 只能看标题。
4. 用管理员创建一个虚构学生，只让其选择开放学期 DB101 的一个班，打开章节并保存 URL。退课后访问该 URL，应返回 403，页面不含正文或外链，大纲仍有标题。
5. 原三个演示学生都有已结束学期的 DB101 记录，因此退掉开放学期 DB101 后仍保留阅读权。这与第 4 步专门创建的单次选课学生不同，不能将其判作撤权失败。
6. 保留 T001 已打开的编辑表单，在独立浏览器会话以管理员把 DB101 负责人改为 T002。旧表单提交被拒；T002 可编辑原有章节。手工演示后可将负责人恢复为 T001，授课安排不变。

以上手工步骤会改变所选库中的虚构业务记录；自动脚本不改变演示库。[环境核查](evidence/module-05/environment-result.json) 记录演示库计数、临时库清理及本机监听状态。以演示库当前实际数据为准，不运行初始化来恢复数据。

## 未测范围及下一步

- 未执行物理拔网、外部资料网站可用性、长期压力、全量浏览器兼容性和跨主机部署；本轮只在本机 Chrome 验证，外网阻断不等于物理断网。
- 未为数据库外的直接 SQL 写入提供应用权限保证；手工 SQL 和其他写程序须遵守同样事务与业务约束。
- 教师教学班名单、最终成绩录入及学生本人查分仍未实现；备份恢复、指导书完整核对及最终整体验收留待后续。
- 等待用户明确验收当前模块；按 [AGENTS.md](../AGENTS.md) 之后才存档，并进入教师名单及成绩模块。
