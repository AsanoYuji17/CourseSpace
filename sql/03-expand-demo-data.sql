-- SQL Server 2016+. Execute through Expand-DemoData.ps1: it declares @ExecuteWrite,
-- validates historical full-row digests, supplies private #new_account_hashes,
-- owns the transaction/locks, and runs 04-verify-demo-data.sql before COMMIT.
-- @ExecuteWrite=0 creates SESSION-LOCAL plans only; it never changes dbo tables.
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF @ExecuteWrite = 1 AND @@TRANCOUNT = 0
    THROW 51000, 'Expansion writes require the guarded tool transaction.', 1;
DROP TABLE IF EXISTS #plan_accounts;
DROP TABLE IF EXISTS #plan_teachers;
DROP TABLE IF EXISTS #plan_students;
DROP TABLE IF EXISTS #plan_courses;
DROP TABLE IF EXISTS #plan_classes;
DROP TABLE IF EXISTS #plan_chapters;
DROP TABLE IF EXISTS #plan_enrollments;

CREATE TABLE #plan_teachers (teacher_no nvarchar(40) PRIMARY KEY, display_name nvarchar(50), account_role varchar(10) DEFAULT 'TEACHER');
INSERT #plan_teachers (teacher_no,display_name) VALUES
(N'T001',N'张老师'),(N'T002',N'李老师'),(N'T003',N'王志远'),(N'T004',N'陈思远'),
(N'T005',N'刘明辉'),(N'T006',N'周雨晴'),(N'T007',N'赵文博'),(N'T008',N'林晓彤');
CREATE TABLE #plan_students (student_no nvarchar(40) PRIMARY KEY, display_name nvarchar(50), account_role varchar(10) DEFAULT 'STUDENT');
INSERT #plan_students (student_no,display_name) VALUES
(N'S001',N'演示学生甲'),(N'S002',N'演示学生乙'),(N'S003',N'演示学生丙'),
(N'S004',N'林知夏'),(N'S005',N'陈子航'),(N'S006',N'许安然'),(N'S007',N'罗明哲'),(N'S008',N'顾思远'),(N'S009',N'沈若宁'),(N'S010',N'陆晨阳'),
(N'S011',N'苏予安'),(N'S012',N'唐嘉宁'),(N'S013',N'何景行'),(N'S014',N'宋沐辰'),(N'S015',N'梁书瑶'),
(N'S016',N'郑亦凡'),(N'S017',N'吴语桐'),(N'S018',N'徐清越'),(N'S019',N'韩星河'),(N'S020',N'蒋一诺'),
(N'S021',N'谢云舒'),(N'S022',N'胡锦程'),(N'S023',N'曹知远'),(N'S024',N'袁诗涵'),(N'S025',N'邓子墨'),
(N'S026',N'许嘉言'),(N'S027',N'彭若溪'),(N'S028',N'曾奕辰'),(N'S029',N'肖雨禾'),(N'S030',N'田明轩'),
(N'S031',N'董文萱'),(N'S032',N'潘逸舟'),(N'S033',N'冯可欣'),(N'S034',N'于浩然'),(N'S035',N'叶星语'),
(N'S036',N'程泽宇'),(N'S037',N'蔡思齐'),(N'S038',N'杜安宁'),(N'S039',N'夏梓晨'),(N'S040',N'汪悦然'),
(N'S041',N'陆景初'),(N'S042',N'白念慈'),(N'S043',N'石言蹊'),(N'S044',N'邵嘉树'),(N'S045',N'卢映雪'),
(N'S046',N'钱书恒'),(N'S047',N'方芷晴'),(N'S048',N'魏思源'),(N'S049',N'侯佳音'),(N'S050',N'江承泽'),
(N'S051',N'孟初晴'),(N'S052',N'秦远航'),(N'S053',N'尹若曦'),(N'S054',N'钟子谦'),(N'S055',N'高语宁'),
(N'S056',N'赖清和'),(N'S057',N'贺星辰'),(N'S058',N'汤予墨'),(N'S059',N'龚亦宁'),(N'S060',N'易知秋');
SELECT teacher_no AS username,account_role AS role,CAST(1 AS bit) AS is_enabled INTO #plan_accounts FROM #plan_teachers
UNION ALL SELECT student_no,account_role,CAST(1 AS bit) FROM #plan_students
UNION ALL SELECT N'admin','ADMIN',CAST(1 AS bit);

CREATE TABLE #plan_courses (course_code nvarchar(20) PRIMARY KEY,title nvarchar(100),introduction nvarchar(2000),responsible_teacher_no nvarchar(40));
INSERT #plan_courses VALUES
(N'DB101',N'数据库原理',N'学习关系模型、SQL 查询与数据库完整性设计。',N'T001'),
(N'JAVA101',N'Java 程序设计',N'学习面向对象编程、集合与 Java 应用开发。',N'T002'),
(N'NET101',N'计算机网络',N'从分层体系到应用协议，理解数据在主机、交换机和路由器之间的传输，结合实例学习可靠通信与网络诊断。',N'T003'),
(N'OS101',N'操作系统',N'学习进程调度、同步互斥、虚拟内存与文件系统，分析操作系统如何管理并共享有限的计算资源。',N'T004'),
(N'DS101',N'数据结构',N'围绕线性表、树和图选择合适的数据组织方式，通过查找与排序实例比较算法的时间和空间开销。',N'T005'),
(N'SE101',N'软件工程',N'以课程网站的开发为案例，学习需求分析、系统建模、架构设计、测试与维护，理解软件从需求到交付的过程。',N'T006');

CREATE TABLE #plan_classes (plan_order int PRIMARY KEY,term_code nvarchar(20),course_code nvarchar(20),class_no nvarchar(10),teacher_no nvarchar(40),capacity int,target_count int,filler_count int);
INSERT #plan_classes VALUES
(1,N'DEMO_OPEN',N'DB101',N'01',N'T001',30,29,27),
(2,N'DEMO_OPEN',N'DB101',N'02',N'T002',30,18,16),
(3,N'DEMO_OPEN',N'JAVA101',N'01',N'T002',30,30,30),
(4,N'DEMO_OPEN',N'JAVA101',N'02',N'T002',30,12,11),
(5,N'DEMO_OPEN',N'NET101',N'01',N'T003',40,26,25),
(6,N'DEMO_OPEN',N'NET101',N'02',N'T007',30,0,0),
(7,N'DEMO_OPEN',N'OS101',N'01',N'T004',30,16,15),
(8,N'DEMO_OPEN',N'DS101',N'01',N'T008',30,21,20),
(9,N'DEMO_OPEN',N'SE101',N'01',N'T006',30,8,8),
(10,N'DEMO_CLOSED',N'DB101',N'01',N'T001',40,30,27),
(11,N'DEMO_CLOSED',N'JAVA101',N'01',N'T002',40,25,24),
(12,N'DEMO_CLOSED',N'NET101',N'01',N'T003',40,20,19);

CREATE TABLE #plan_chapters (course_code nvarchar(20),position int,title nvarchar(200),body nvarchar(max),external_url nvarchar(2000),PRIMARY KEY(course_code,position));
INSERT #plan_chapters VALUES
(N'DB101',1,N'关系模型与完整性',N'仅选课后可见：关系模型的基本概念及主外键约束。',N'https://learn.microsoft.com/sql/'),
(N'DB101',2,N'SQL 查询基础',N'仅选课后可见：连接查询和聚合查询。',NULL),
(N'DB101',3,N'函数依赖与关系规范化',N'函数依赖描述属性之间的决定关系。分析候选键后，可通过分解消除部分依赖和传递依赖，减少更新异常。例如把选课表中的教师姓名拆入教师表，再用工号关联，避免一位教师改名时修改多条选课记录。',NULL),
(N'DB101',4,N'事务隔离与并发控制',N'事务应满足原子性、一致性、隔离性和持久性。锁使并发修改按可控顺序执行。例如两名学生同时争抢最后一个名额时，先锁教学班，再统计人数并插入选课记录，使第二个事务看到最新人数。',NULL),
(N'DB101',5,N'备份、恢复与完整性检查',N'备份保存数据库状态，恢复演练检验备份能否使用。COPY_ONLY 备份适合临时演示，不改变常规差异备份基准。例如将课程库备份恢复到全新库，核对表行数并执行完整性检查，而不是直接覆盖演示库。',NULL),
(N'JAVA101',1,N'类与对象',N'仅选课后可见：封装、继承与多态。',NULL),
(N'JAVA101',2,N'继承、接口与多态',N'继承复用已有行为，接口定义对象应提供的能力。面向接口编程可以减少调用方与实现的耦合。例如定义通知接口，由邮件通知和站内通知分别实现，业务代码调用接口即可选择不同发送方式。',NULL),
(N'JAVA101',3,N'集合与泛型',N'List 保留元素顺序，Set 表达不重复元素，Map 根据键查找值。泛型在编译时约束元素类型。例如用 Map 保存学号到学生对象的映射，用 Set 检查重复学号，比在列表中逐项比较更直接。',NULL),
(N'JAVA101',4,N'异常处理与资源管理',N'异常将失败情况传递给能够处理的调用方。应区分无效输入与资源故障，并使用 try-with-resources 关闭资源。例如读取成绩文件遇到非法整数时记录行号并提示修正，遇到文件不存在则报告路径问题。',NULL),
(N'JAVA101',5,N'文件读写与字符编码',N'字节流处理原始数据，字符读写需要明确编码。使用路径对象和 UTF-8 可以稳定处理中文。例如将课程名称逐行保存到文本文件，再按同一编码读回，比较名称是否完整，避免依赖操作系统默认编码。',NULL),
(N'NET101',1,N'网络分层与协议体系',N'分层让每层专注自己的通信职责。应用层交换业务消息，传输层提供端到端通信，网络层负责跨网转发。例如浏览课程网页时，HTTP 消息经 TCP 分段，再封装进 IP 数据报和链路帧发送。',NULL),
(N'NET101',2,N'数据链路与交换',N'数据链路层在相邻节点之间传送帧，并使用硬件地址识别接口。交换机学习源地址与端口的对应关系。例如同一局域网的两台电脑通信，交换机会根据目标地址将帧转发到对应端口。',NULL),
(N'NET101',3,N'IP 地址与路由选择',N'IP 地址由网络前缀和主机部分组成，路由器按最长前缀匹配选择下一跳。例如目的地址同时匹配一个 /16 和一个 /24 路由时，选择更具体的 /24；无匹配时才考虑默认路由。',NULL),
(N'NET101',4,N'TCP 可靠传输',N'TCP 使用序号、确认、重传和窗口控制传输。流量控制保护接收方，拥塞控制适应网络负载。例如某报文段丢失后，发送方通过超时或重复确认发现问题并重传，接收方按序交付数据。',NULL),
(N'NET101',5,N'应用层协议与域名解析',N'DNS 将域名解析为地址，HTTP 定义请求与响应的语义。排查访问失败时应区分解析、连接和应用错误。例如能连接服务器地址但域名访问失败，可先检查 DNS；收到 404 则应核对资源路径。',NULL),
(N'OS101',1,N'进程与线程',N'进程提供资源隔离，线程是执行活动的基本单位。同一进程内的线程共享部分资源，因此需要协调访问。例如网页服务用多个线程处理请求，共享数据库连接池，同时保持每个请求的身份信息独立。',NULL),
(N'OS101',2,N'处理机调度',N'调度策略在响应时间、吞吐量与公平性之间取舍。时间片轮转让就绪任务交替运行。例如三个交互任务各获得一个时间片，长任务不会一直占有处理机，但过小的时间片会增加上下文切换开销。',NULL),
(N'OS101',3,N'同步互斥与死锁',N'互斥保护临界区，同步规定事件发生的顺序。死锁可能来自多个任务以不同顺序持有并等待资源。例如两个线程分别先锁课程再锁学生、先锁学生再锁课程，统一加锁顺序可避免这种循环等待。',NULL),
(N'OS101',4,N'内存管理与虚拟地址',N'虚拟内存为进程提供独立地址空间，页表把虚拟页映射到物理页。访问未驻留页面可能触发缺页。例如打开大型文件时只有被访问的部分进入物理内存，而不是一次装入全部内容。',NULL),
(N'OS101',5,N'文件系统与目录',N'文件系统管理文件内容、目录关系和访问属性。路径解析找到目标文件，缓冲和日志机制影响性能与可靠性。例如保存课程笔记时，先写临时文件并成功关闭，再替换目标文件，可降低中断造成的半写入风险。',NULL),
(N'DS101',1,N'线性表与链表',N'顺序表支持按下标访问，链表通过节点连接组织数据，两者的插入和查找成本不同。例如学生名单需要频繁按序号读取时可用数组；维护已知节点附近的插入操作时可考虑链表。',NULL),
(N'DS101',2,N'栈与队列',N'栈遵循后进先出，队列遵循先进先出。它们将操作限制在端点，使处理顺序清晰。例如括号匹配用栈保存尚未配对的左括号，打印任务用队列按提交顺序执行。',NULL),
(N'DS101',3,N'树与二叉搜索',N'树表达层次关系，遍历把节点按规则访问。二叉搜索树使左子树键值较小、右子树较大。例如查找课程编号时按比较结果选择子树；若插入有序数据导致树退化，查找效率可能下降。',NULL),
(N'DS101',4,N'图的表示与遍历',N'图描述对象及其联系，可用邻接矩阵或邻接表保存。深度优先遍历探索分支，广度优先遍历逐层扩展。例如把课程作为顶点、先修关系作为有向边，可以检查依赖路径及是否存在环。',NULL),
(N'DS101',5,N'排序算法与复杂度',N'排序算法在比较次数、额外空间和稳定性方面不同。归并排序通常需要辅助空间，插入排序适合规模较小或接近有序的数据。例如按成绩排序时，如要求同分学生保持原先顺序，应选择稳定排序。',NULL),
(N'SE101',1,N'需求分析与用例',N'需求说明用户目标、约束和验收条件，用例描述角色完成目标的过程。例如学生选课应列明开放时间、剩余名额和重复选课限制，并分别记录成功与失败时页面应显示的结果。',NULL),
(N'SE101',2,N'领域建模与数据关系',N'领域模型识别实体和联系，逻辑数据模型进一步确定键和约束。例如课程可在同一学期开多个班，选课联系需要关联具体班，同时限制同一学生在该学期对同一课程只能选一个班。',NULL),
(N'SE101',3,N'分层架构与职责',N'分层使请求处理、业务规则与持久化各有职责。控制器接收输入，服务组织事务，数据访问层执行查询。例如容量检查应在选课事务中完成，不能只依靠浏览器把满班按钮设为禁用。',NULL),
(N'SE101',4,N'测试设计与边界条件',N'测试应覆盖正常流程、边界和权限限制，并使用实际结果判断业务是否满足要求。例如成绩测试区分未录入、0 和 100，额外检查负数、小数、101、重复提交以及非本班教师访问。',NULL),
(N'SE101',5,N'维护、版本与可恢复性',N'维护不仅包括修复代码，也包括记录变更、验证数据和准备恢复路径。例如扩充演示数据前先保存可验证备份，在副本演练后再提交事务，并记录版本、执行结果和未测范围，便于后续复现。',NULL);

CREATE TABLE #plan_enrollments (student_no nvarchar(40),term_code nvarchar(20),course_code nvarchar(20),class_no nvarchar(10),enrolled_at datetime2(0) NULL,final_grade int NULL,PRIMARY KEY(student_no,term_code,course_code));
-- Preserve all five original timestamps, including the three historical seed anomalies.
INSERT #plan_enrollments SELECT student_no,term_code,course_code,class_no,enrolled_at,final_grade FROM dbo.enrollments WHERE student_no IN(N'S001',N'S002',N'S003');
INSERT #plan_enrollments (student_no,term_code,course_code,class_no,final_grade) VALUES
(N'S005',N'DEMO_OPEN',N'DB101',N'01',NULL),
(N'S008',N'DEMO_CLOSED',N'JAVA101',N'01',NULL),
(N'S009',N'DEMO_CLOSED',N'NET101',N'01',86),
(N'S010',N'DEMO_OPEN',N'DB101',N'02',NULL),
(N'S010',N'DEMO_OPEN',N'JAVA101',N'02',NULL),
(N'S010',N'DEMO_OPEN',N'NET101',N'01',NULL),
(N'S010',N'DEMO_OPEN',N'OS101',N'01',NULL),
(N'S010',N'DEMO_OPEN',N'DS101',N'01',NULL);
;WITH digits(n) AS (SELECT n FROM (VALUES(0),(1),(2),(3),(4),(5),(6),(7),(8),(9)) d(n)),
numbers AS (SELECT a.n+10*b.n AS n FROM digits a CROSS JOIN digits b),
slots AS (SELECT *,SUM(filler_count) OVER(ORDER BY plan_order ROWS UNBOUNDED PRECEDING)-filler_count AS first_slot FROM #plan_classes)
INSERT #plan_enrollments(student_no,term_code,course_code,class_no)
SELECT N'S'+RIGHT(N'000'+CAST(11+((s.first_slot+n.n)%50) AS nvarchar(3)),3),s.term_code,s.course_code,s.class_no
FROM slots s JOIN numbers n ON n.n<s.filler_count;
;WITH numbered AS (SELECT *,ROW_NUMBER() OVER(PARTITION BY term_code ORDER BY student_no,course_code,class_no) AS ordinal FROM #plan_enrollments WHERE student_no>=N'S004')
UPDATE n SET enrolled_at=DATEADD(second,CAST(n.ordinal AS int),t.enrollment_starts_at) FROM numbered n JOIN dbo.terms t ON t.term_code=n.term_code;
-- Fixed-seed LCG: state[0]=20261229; state[n]=(1103515245*state[n-1]+12345) mod 2^31.
;WITH randoms(ordinal,state) AS (
 SELECT 1,CAST((CAST(1103515245 AS bigint)*20261229+12345)%2147483648 AS bigint)
 UNION ALL SELECT ordinal+1,CAST((CAST(1103515245 AS bigint)*state+12345)%CAST(2147483648 AS bigint) AS bigint) FROM randoms WHERE ordinal<70
), ranked AS (SELECT *,ROW_NUMBER() OVER(ORDER BY student_no,course_code,class_no) AS ordinal FROM #plan_enrollments WHERE term_code=N'DEMO_CLOSED' AND student_no>=N'S011')
UPDATE e SET final_grade=CASE WHEN e.ordinal<=4 THEN 45+CAST(r.state%15 AS int) WHEN e.ordinal<=15 THEN 60+CAST(r.state%10 AS int)
 WHEN e.ordinal<=37 THEN 70+CAST(r.state%10 AS int) WHEN e.ordinal<=61 THEN 80+CAST(r.state%10 AS int) ELSE 90+CAST(r.state%9 AS int) END
FROM ranked e JOIN randoms r ON r.ordinal=e.ordinal OPTION(MAXRECURSION 70);

IF @ExecuteWrite=1
BEGIN
    IF (SELECT COUNT(*) FROM #new_account_hashes)<>63
        THROW 51001, 'Expected privately generated hashes for 63 new accounts.', 1;
    INSERT dbo.accounts(username,password_hash,role,is_enabled)
    SELECT p.username,h.password_hash,p.role,p.is_enabled FROM #plan_accounts p JOIN #new_account_hashes h ON h.username=p.username;
    INSERT dbo.teachers(teacher_no,display_name,account_role) SELECT teacher_no,display_name,account_role FROM #plan_teachers WHERE teacher_no>=N'T003';
    INSERT dbo.students(student_no,display_name,account_role) SELECT student_no,display_name,account_role FROM #plan_students WHERE student_no>=N'S004';
    INSERT dbo.courses SELECT course_code,title,introduction,responsible_teacher_no FROM #plan_courses WHERE course_code NOT IN(N'DB101',N'JAVA101');
    UPDATE dbo.teaching_classes SET capacity=30 WHERE term_code=N'DEMO_OPEN' AND course_code=N'DB101' AND ((class_no=N'01' AND capacity=2) OR (class_no=N'02' AND capacity=3));
    IF @@ROWCOUNT<>2 THROW 51002, 'Existing capacity baseline differs.', 1;
    INSERT dbo.teaching_classes SELECT p.term_code,p.course_code,p.class_no,p.teacher_no,p.capacity FROM #plan_classes p
    WHERE NOT EXISTS(SELECT 1 FROM dbo.teaching_classes c WHERE c.term_code=p.term_code AND c.course_code=p.course_code AND c.class_no=p.class_no);
    INSERT dbo.chapters(course_code,position,title,body,external_url)
    SELECT p.course_code,p.position,p.title,p.body,p.external_url FROM #plan_chapters p
    WHERE NOT EXISTS(SELECT 1 FROM dbo.chapters c WHERE c.course_code=p.course_code AND c.position=p.position)
    ORDER BY p.course_code,p.position;
    INSERT dbo.enrollments(student_no,term_code,course_code,class_no,enrolled_at,final_grade)
    SELECT student_no,term_code,course_code,class_no,enrolled_at,final_grade FROM #plan_enrollments WHERE student_no>=N'S004';
END;
