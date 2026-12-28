# 登录与身份模块验收记录

日期：2026-12-28（北京时间）。状态：用户已明确验收通过，并授权单独 Git 存档后继续管理员维护。首模块版本为 `b12613b`；登录模块版本可通过 `git log --oneline --grep='feat(身份)'` 查询。未推送远程。

## 本次实现与关键设计

采用 Spring Boot 管理的 Spring Security 7.1.2，在现有技术栈内增加表单登录。`DaoAuthenticationProvider` 经 MyBatis 读取真实账号、BCrypt 哈希、启用状态、角色与身份姓名；六个现有演示账号无需修改数据库即可使用。账号超过数据库 40 字符上限、缺失或空白时拒绝，密码校验使用库提供的 BCrypt 实现；没有自建密码算法、默认内存账号或前端身份选择器。

身份接口及行为如下：

- `GET /login`：渲染中文登录页与会话绑定的 CSRF 令牌；已登录则回本人角色主页。
- `POST /login`：接收 `username`、`password`、`_csrf`。角色完全从数据库决定，忽略提交的角色或跳转目标。登录成功固定转向 `/home`，再按角色进入主页。
- `GET /home`：按当前认证身份转至 `/admin`、`/teacher` 或 `/student`。
- 三种角色主页：只允许本角色进入，展示本人姓名、账号与身份，以及课程目录和退出入口。管理员不自动获得教师、学生身份。
- `POST /logout`：CSRF 验证通过后清理服务端会话和 JSESSIONID Cookie，转至 `/login?logout`。GET 不会执行退出，缺失或错误令牌不清理登录状态。
- 原公开目录和本地 CSS 继续开放；其他未声明路径默认拒绝。匿名用户进入受保护页面被引导登录，已登录跨角色访问返回中文 403。原先未知敏感路径的匿名 404 现由安全过滤器先转至登录；未带令牌的目录 POST 现为 403，回归测试已按此行为调整。

会话登录时更新 ID，Cookie 使用 HttpOnly / SameSite=Lax；本机演示为 HTTP 回环访问。会话 30 分钟无操作超时，禁用 URL 会话跟踪。不保存明文密码，Spring 认证成功后清除 principal 内用于校验的密码。身份页响应包含禁止缓存的安全头。错误密码、未知账号、停用账号及缺少身份档案统一失败提示；数据库连接故障单独显示通用服务提示，页面不返回 SQL 或异常细节。

以上设计沿用 [Spring Security 表单登录](https://docs.spring.io/spring-security/reference/servlet/authentication/passwords/form.html)、[DaoAuthenticationProvider](https://docs.spring.io/spring-security/reference/servlet/authentication/passwords/dao-authentication-provider.html) 和[默认 CSRF 防护](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html)。现有 SQL 表结构与样例脚本没有变更，不需要迁移或重新初始化演示库。

## 实际运行的测试

`powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Test-Local.ps1` → **19 项通过，失败 0、错误 0、跳过 0**。内部执行 `mvnw.cmd -B -ntp verify`，没有模拟认证、绕过过滤器或使用 H2。认证与目录测试各用随机创建的独立 SQL Server 测试库，运行后清理。

- 认证 7 项：六个现有账号实际校验密码；三角色正确主页及互相拒绝；匿名路径保护；错误、未知、空白、过长和 SQL 特殊字符输入；停用账号和缺少身份档案；缺失、伪造及另一个会话的 CSRF 令牌；会话 ID 更新；GET 或无令牌 POST 不会退出；正常退出后的旧 Cookie 无法恢复登录；伪造角色和外部跳转参数无效；Cookie 属性及禁止缓存响应头。
- 基础回归 9 项：原数据库完整性约束、复合选课键、人数计算、中文目录、空列表及 HTML 转义保持通过。
- 故障 3 项：真实不可用数据库下目录返回 503，本地样式与根跳转可用，登录页面可打开且认证失败显示通用提示。

从实际 Failsafe XML 提取的[集成测试结果](evidence/module-02/integration-result.json) 包含方法名、数量和打包 JAR 的 SHA-256；原始 XML 在 `target/failsafe-reports/`，构建产物不提交。

`powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Test-Browser.ps1` → **登录 8 组、目录回归 6 组通过，失败 0**。本机 Chrome 151.0.7922.174 / Playwright 1.58.2 实际填写表单、导航、退出和重新访问私有页面。浏览器测试先核对真实空库，再只给该临时库插入样例并停用测试账号 S003；没有修改演示库。完成后停止测试 JAR 并删除临时库。主界面无非预期控制台错误、无外网请求，故障场景的预期 403 / 503 单独记录。

- [登录浏览器结果](evidence/module-02/auth-browser-result.json)：桌面与 390px 手机表单、空表单约束、错误密码、停用账号、三种身份主页、会话 Cookie、目录往返、学生直访管理员页 403、三种身份退出及退出后拒绝，以及实际认证数据库故障。
- [目录回归结果](evidence/module-02/catalog/browser-result.json)：保留四个教学班及正确人数、本地样式、手机横向滚动、真实空列表与故障提示。
- [环境结果](evidence/module-02/environment-result.json)：复核演示库仍为八张表、六个账号、四个教学班、五条选课，全部演示账号仍启用；测试库剩余 0，演示服务只监听本机。

Windows 旧演示进程曾锁定 Maven 输出 JAR，导致初次重新打包失败；核对进程确属本项目后停止，改用 `.tools/run/` 中的运行副本，随后构建及测试通过。初轮身份测试因 HTTP 客户端未声明 HTML 而得到合法的 JSON 403，修正浏览器测试请求的 Accept 头后验证中文 403 页面通过。未通过的初轮结果未被当作最终通过证据。

## 用户复现步骤

1. 打开 [本机登录页](http://127.0.0.1:8080/login)，或刷新课程目录后点击右上角“登录”。如应用未运行，执行 `scripts/Start-Local.ps1`。
2. 使用 `admin` / `Demo@2026` 登录，确认管理员主页；点击“退出登录”。
3. 使用 `T001` / `Demo@2026` 登录，确认显示张老师、工号 T001 和教师身份；直接访问 `/admin` 应显示无权限，返回主页后正常退出。
4. 使用 `S001` / `Demo@2026` 登录，确认演示学生甲、学号 S001 和学生身份；可往返课程目录，无法进入教师或管理员主页。
5. 退出后直接访问 `/student` 应回登录页。使用错误密码应显示通用错误并清空密码字段。演示库中的 S003 仍可正常登录，停用测试只发生在临时测试库。
6. 用户明确确认本模块后，才进行本模块 Git 提交及管理员维护开发。

## 截图与视觉检查

已实际打开检查 [桌面登录页](evidence/module-02/login-desktop.png)、[手机登录页](evidence/module-02/login-mobile.png)、[教师主页](evidence/module-02/教师-home.png) 和 [403 页面](evidence/module-02/forbidden.png)。其余证据包括 [管理员主页](evidence/module-02/管理员-home.png)、[学生主页](evidence/module-02/学生-home.png)、[错误密码](evidence/module-02/login-error.png)、[退出提示](evidence/module-02/学生-logout.png) 及[认证数据库故障](evidence/module-02/login-database-unavailable.png)。

页面沿用现有 Bootstrap：白底、简单表单与身份信息、明确动作，没有添加装饰卡片、图标或动画。手机表单不横向溢出。未发现需要视觉返工的项，因此没有另造前后对比图。

## 未测范围与限制

- 未等待完整 30 分钟测试真实会话超时；已验证登录更新会话、退出后旧会话失效及陌生会话无法访问。30 分钟为实际配置值。
- 停用状态在登录时读取；本模块没有账号管理、在线会话强制撤销或角色修改入口。后续维护模块须明确相应策略，不能将本轮停用登录测试等同于已登录会话强制下线。
- 课程负责人更换、授课班级、学生本人的详细内容和成绩范围尚未实现，角色主页隔离不能替代这些数据权限验收。管理员维护、选退课、并发容量、录分等模块均未进入。
- 未物理断网；浏览器外网请求拦截与全新缓存加载只验证当前页面资源无需外部 CDN。未在实际 SQL Server 2016 机器复测，未执行备份恢复或最终完整验收。

本轮没有数据库迁移、演示库重建、凭据文件或真实师生数据。本模块经用户验收后单独存档，已验收基础模块提交 `b12613b` 保持可回退。
