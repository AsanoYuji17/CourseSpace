# 备份恢复说明

本机验证使用 SQL Server 17.0.1000.7、Windows 身份验证及加密连接。工具仅面向当前 Windows 本机实例及原虚构演示账号；不应拿它自动处理未知来源的备份或真实师生数据库。

## 已执行的流程

运行 `powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Test-BackupRestore.ps1`：

1. 对 `course_website_demo` 执行只读数据摘要、列/约束摘要及 `DBCC CHECKDB`。
2. 在 SQL Server 默认备份目录生成唯一文件名的 `BACKUP DATABASE ... WITH COPY_ONLY,CHECKSUM,STOP_ON_ERROR`。拒绝已存在的目标，不使用 INIT 或覆盖已有备份。
3. 执行 `RESTORE VERIFYONLY ... WITH CHECKSUM,STOP_ON_ERROR` 并检查备份头的 CopyOnly、校验和及未损坏标记。
4. 读取 FILELISTONLY，使用 MOVE 把每个普通数据/日志文件恢复到唯一新路径，新数据库名为 `course_website_restore_test_<随机标识>`；不使用 REPLACE，不覆盖或改名原库。
5. 对恢复库执行 CHECKDB、CHECKCONSTRAINTS，比较八张表完整有序 JSON 的 SHA-256、行数、列定义与约束摘要；再核对源库前后未变化。
6. 启动一个新的打包 JAR，连接恢复库，以管理员、教师、学生分别真实登录、只读查询、加载本地样式和退出，检查 NULL/0/100 保留。浏览器阻断全部外部请求。
7. 停止自己创建的应用，清理严格匹配随机前缀的恢复测试库；保留备份，写出 [机器可读结果](evidence/final/backup-restore-result.json)。

校验备份文件不能代替真正恢复，因此同时执行实际恢复和应用读取。该流程参照微软的 [备份与恢复建议](https://learn.microsoft.com/en-us/sql/relational-databases/backup-restore/back-up-and-restore-of-sql-server-databases)、[COPY_ONLY](https://learn.microsoft.com/en-us/sql/relational-databases/backup-restore/copy-only-backups-sql-server) 和 [VERIFYONLY](https://learn.microsoft.com/en-us/sql/t-sql/statements/restore-statements-verifyonly-transact-sql)；后者本身不执行恢复。

## 找到本次保留的备份

真实路径、大小、SHA-256、服务器版本以及清理结果均在上述 JSON 的 `backupPath` 等字段。默认目录为 `C:\Program Files\Microsoft SQL Server\MSSQL17.SQLEXPRESS\MSSQL\Backup`。备份不入 Git，也不被验收脚本自动删除。可用 PowerShell 比对文件：

```powershell
$receipt = Get-Content docs/evidence/final/backup-restore-result.json -Raw | ConvertFrom-Json
Get-FileHash -LiteralPath $receipt.backupPath -Algorithm SHA256
```

SHA-256 是文件完整性核对，不代表备份加密或异机恢复已验证。文件含账号哈希和业务数据，即使本轮是虚构样例，也应按数据文件保管。当前只验证本机磁盘备份，没有配置定期、异机、云端或异地备份，不能用它承诺整机磁盘损坏后的恢复能力。

## 后续人工恢复到全新库

在 SSMS 中以有恢复权限的 Windows 账号连接当前实例，先阅读备份清单。目标名应自行选择一个从未存在的数据库，数据和日志路径也必须是从未存在的新文件，服务账号需要对应目录权限：

```sql
-- 用收据中的真实 backupPath 替换路径，仅查看元数据。
RESTORE HEADERONLY FROM DISK = N'<backupPath>';
RESTORE FILELISTONLY FROM DISK = N'<backupPath>';
RESTORE VERIFYONLY FROM DISK = N'<backupPath>' WITH CHECKSUM;

-- 确认 DB_ID 为 NULL，再用 FILELISTONLY 返回的 LogicalName 和新文件路径恢复。
SELECT DB_ID(N'course_website_recovery_new') AS must_be_null;
-- 若目标存在，停止，不增加 REPLACE。
RESTORE DATABASE [course_website_recovery_new] FROM DISK = N'<backupPath>'
WITH MOVE N'<data LogicalName>' TO N'<全新数据文件路径.mdf>',
     MOVE N'<log LogicalName>' TO N'<全新日志文件路径.ldf>',
     CHECKSUM, STOP_ON_ERROR, RECOVERY;
DBCC CHECKDB ([course_website_recovery_new]) WITH NO_INFOMSGS, ALL_ERRORMSGS;
```

恢复后可在新的 PowerShell 会话设置 `$env:COURSE_DB_NAME='course_website_recovery_new'`，用 `scripts/Start-Local.ps1 -Port 8081` 连接它，不把 8080 的日常实例改到其他库。原库保留，恢复库的后续维护由操作者按实际数据库名称核对；本说明不提供覆盖原库的指令。

SQL Server 备份的跨版本规则、服务账号和目录差异需要另行核对，本轮没有在 SQL Server 2016 或其他电脑恢复。原服务器是 17，不能将其备份直接当作已验证可恢复到更早版本的交付物。
