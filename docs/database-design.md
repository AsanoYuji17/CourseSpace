# 数据库设计

目标平台为 SQL Server 2016+，本机实际连接版本为 17.0.1000.7。演示库 `course_website_demo` 与自动化临时测试库分离，应用启动不自动执行建表、样例或清库脚本。

## 数据字典

所有业务表位于 `dbo`，主键均非空。下列字段除标注可空外均为 `NOT NULL`。代码和学号工号使用字符串，保留前导零。

- **accounts**：`username nvarchar(40)` 主键；`password_hash varchar(100)` 密码哈希；`role varchar(10)` 为 ADMIN、TEACHER、STUDENT；`is_enabled bit` 默认 1。`(username, role)` 有唯一约束，供身份档案复合外键使用。账号全局唯一，管理员使用独立账号，教师和学生账号等于工号、学号。
- **teachers**：`teacher_no nvarchar(40)` 主键；`display_name nvarchar(50)`；`account_role varchar(10)` 固定 TEACHER，与工号一起引用账号，防止学生账号被当成教师。
- **students**：`student_no nvarchar(40)` 主键；`display_name nvarchar(50)`；`account_role varchar(10)` 固定 STUDENT，与学号一起引用账号。
- **courses**：`course_code nvarchar(20)` 主键；`title nvarchar(100)`；`introduction nvarchar(2000)`；`responsible_teacher_no nvarchar(40)` 引用教师。负责人归属课程，跨学期沿用，与当期是否授课无关。
- **terms**：`term_code nvarchar(20)` 主键；`title nvarchar(100)`；`enrollment_starts_at`、`enrollment_ends_at` 均为 `datetime2(0)`，前者严格早于后者。全站本机演示按北京时间理解，应用和数据库主机时区需保持一致。
- **teaching_classes**：`(term_code nvarchar(20), course_code nvarchar(20), class_no nvarchar(10))` 联合主键；`teacher_no nvarchar(40)` 引用授课教师；`capacity int` 严格大于 0。学期、课程分别有外键。班号仅在同学期同课程内唯一。
- **chapters**：`chapter_id bigint IDENTITY` 主键；`course_code nvarchar(20)` 外键；`position int` 为正数；`title nvarchar(200)`；`body nvarchar(max)`；`external_url nvarchar(2000)` 可空。`(course_code, position)` 唯一。章节归属课程，各教学班共享。
- **enrollments**：`(student_no nvarchar(40), term_code nvarchar(20), course_code nvarchar(20))` 联合主键；`class_no nvarchar(10)`；`enrolled_at datetime2(0)` 默认数据库当前时间；`final_grade int` 可空。学号引用学生，`(term_code, course_code, class_no)` 整体引用教学班，成绩为空或 0–100。

## 联系与关键约束

```mermaid
erDiagram
    ACCOUNTS ||--o| TEACHERS : identifies
    ACCOUNTS ||--o| STUDENTS : identifies
    TEACHERS ||--o{ COURSES : responsible_for
    TEACHERS ||--o{ TEACHING_CLASSES : teaches
    COURSES ||--o{ TEACHING_CLASSES : offered_as
    TERMS ||--o{ TEACHING_CLASSES : contains
    COURSES ||--o{ CHAPTERS : shares
    STUDENTS ||--o{ ENROLLMENTS : chooses
    TEACHING_CLASSES ||--o{ ENROLLMENTS : receives
```

账号角色外键保证教师、学生档案只能引用正确身份；管理员没有师生档案。管理员模块已将账号与档案创建、删除放在同一事务，数据库本身允许账号尚未关联档案的中间状态。

选课主键不含班号，因此同学期同课程不能同时选两个班；同一学生跨学期选择相同课程可以共存。退课按已确认方案删除当次选课记录，不保留退课历史。外键使用默认 `NO ACTION`，拒绝删除仍被引用的教师、课程、教学班等数据，不使用级联删除。

成绩采用 `NULL` 表示未录入，`0` 为真实零分。`INT` 与范围 CHECK 约束保证存储值合法，但 SQL Server 将小数隐式转换为 INT 时可能截断；当前录分业务先在 Java 对原始字符串校验为十进制数字及 0–100 范围，拒绝小数和科学计数法，再使用整数 SQL 参数，已经通过真实 HTTP 边界测试。

容量为正数不等于防止超员。数据库不独立禁止直接 SQL 写入导致超员、超时选退课或覆盖成绩。当前应用已在学生选退课、管理员容量修改/班级删除中使用共同教学班更新锁；人数校验及数据库时间检查与写入同事务完成，退课还保护已录分记录。录分同样锁定学期及教学班，检查截止、当前授课教师和 NULL，并在 UPDATE 中再次限制，防止并发覆盖。手工 SQL 和其他写入程序须遵循同样锁序及业务约束。

## 查询与物理设计

教学班目录连接课程、学期和授课教师，按班汇总选课人数，并计算 `capacity - enrolled_count`；无选课时使用 0，不把 `NULL` 当人数。只选取公开目录字段，不返回学生、密码哈希、成绩、章节正文和链接。

选课表在 `(term_code, course_code, class_no)` 建非聚集索引，支持班级计数和外键检查；教学班的授课教师、课程的负责教师分别有索引。已选人数和剩余名额不落表，避免派生数据不同步。

关系模式按实体与联系拆分，没有列表字段或重复章节。教师名、课程名等属性保存在各自实体表，选课联系保存本次最终成绩。身份判别字段和 `(username, role)` 唯一约束用于数据库角色一致性校验；该冗余有明确用途，不复制身份名称。完整 E-R 图和范式评价仍由学生结合课程报告要求核对。

## 共享内容的查询与权限

章节只关联课程，各班和各学期引用同一份内容，不新增表或迁移。大纲投影只有章节 ID、序号、标题；正文查询使用同一条 SQL 检查当前负责人/授课关系或学生的 `EXISTS` 选课关系，不以角色本身或登录缓存替代课程范围。学生任一学期选课记录仍存在即可阅读。

负责人写入事务先按课程代码与当前工号读取课程并持有 `HOLDLOCK` 共享锁，再修改该课程下指定章节；管理员更换负责人需要更新锁，与该共享锁互斥。已排队的旧负责人写请求在交接提交后无法通过检查。章节序号重复由唯一约束拒绝并回滚，不改动其他章节。应用校验标题长度、正整数序号及链接协议，正文按纯文本显示；已有数据库中的不安全链接也不输出到页面。

## 名单与最终成绩

教师列表只选择 `teaching_classes.teacher_no` 等于当前工号的记录；名单查询再次连接该教学班并限制工号，不以课程负责人代替授课范围。学生查分只按当前认证学号查询，不接收可切换学号的业务参数。教师和学生页面均使用 `Cache-Control: no-store`。

核对页只读。最终录分使用 Spring 事务，按学期 `HOLDLOCK` 共享锁、公共教学班 `UPDLOCK,HOLDLOCK` 的顺序取锁，阻止学期时间、授课安排与本次写入交叉变化。等待锁后检查当前教师、数据库时间已到截止、指定学生确在该班且成绩为空；UPDATE 再按相同条件及 `final_grade IS NULL` 写入。0 和 100 都属于已录入，不允许覆盖。仅课程负责人不获名单或录分权。

数据库 CHECK 只保证存储范围，不独立防止手工 SQL 覆盖成绩或越过业务时间；校验和锁序约束适用于本应用所有相关入口。没有增加成绩表或历史表，仍使用选课记录的 `final_grade`。

## 样例与脚本使用

`01-schema.sql` 创建八张表及约束，已存在账号表时主动失败。`02-demo-data.sql` 只插入虚构数据，不清理旧数据；主键冲突会拒绝重复插入。初始化工具在新库中用同一事务执行两份脚本，失败则回滚表和样例。

样例包括两位教师、三位学生、一位管理员、两门课程、两个学期、四个教学班和三章内容。数据库课的开放学期 01 班由张老师授课、02 班由李老师授课，课程负责人为张老师。结束学期的三条选课分别为 NULL、0、100。开放日期以初始化时刻为基准，后续不自动改动。

本轮不添加视图、存储过程或触发器。指导书已重新核对，未逐项规定这三类对象数量，当前采用 Mapper SQL；若教师有补充硬性要求需另行确认。真实备份、独立库恢复、CHECKDB/CHECKCONSTRAINTS、八表数据和列/约束摘要及恢复后应用读取已验证，见 [备份恢复说明](backup-and-restore.md)。不能由此声称个人报告或其他 SQL Server 版本已验收。
