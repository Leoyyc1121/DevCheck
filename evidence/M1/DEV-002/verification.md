# DEV-002 独立验证记录 · Jakarta EE 数据平台、版本存储与作业框架

日期为 `2026-12-11`（独立质量门禁复测完成于 `2026-12-11T17:01:28+08:00`）。工作范围为 Milestone M1 的后端工作包 [DEV-002](../../../docs/tasks.md#dev-002)（实施角色 `part2`，待复核角色 `part3`）。

## 1. 验证环境与版本信息

| 项目 | 实际记录 |
| --- | --- |
| Git 分支与实现提交 | `feature/dev-002-data-job-platform`（基准 `main` `84ecf72`；实现提交 `9f7bb33aa71a72804a2ba94c43fceea49941b221`，导出补丁 [9f7bb33.patch](9f7bb33.patch)） |
| 操作系统 | macOS `26.5.1` (`aarch64`) |
| JDK | Oracle JDK `25.0.4.1`（`JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home`，编译目标 `--release 21`） |
| 构建工具 | Apache Maven `3.9.11`（`3e54c93a704957b63ee3494413a2b544fd3d825b`，通过 `./mvnw`） |
| Jakarta EE 应用服务器 | WildFly `35.0.1.Final`（Weld `5.1.4`、RESTEasy `6.2.11.Final`；`devcheck-server` 以 `ROOT.war` 部署至 `http://127.0.0.1:8080`，JTA 数据源 `java:jboss/datasources/DevCheckDS`） |
| 数据库与驱动 | PostgreSQL `16.16`（经 `deploy/compose.dev.yaml` 运行于 `jdbc:postgresql://127.0.0.1:55432/devcheck`，用户 `devcheck`，JDBC 驱动 `org.postgresql:postgresql:42.7.5`） |
| 凭据与脱敏说明 | 数据库密码仅由进程环境变量 `DEV_CHECK_DB_PASSWORD` 传入；WildFly `standalone.xml` 使用 `${env.DEV_CHECK_DB_PASSWORD}` 占位符并移除内置 H2 `ExampleDS`，源码、配置与日志零明文凭据 |

## 2. 实际执行命令、退出码与测试统计

脱敏后的完整测试套件与用例耗时清单见 [test-and-it-summary.txt](test-and-it-summary.txt)。

| 序号 | 实际执行命令 | 退出码 | 测试统计与关键输出 |
| --- | --- | --- | --- |
| 1 | `JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B -ntp clean test` | `0` | `BUILD SUCCESS`（`4.717 s`）。Surefire 共运行 **17** 个测试（`devcheck-contracts` 3、`devcheck-server` 10、`devcheck-it` 4），失败 `0`、错误 `0`、跳过 `0`。 |
| 2 | `DEV_CHECK_DB_PASSWORD=<REDACTED> JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B -ntp -pl devcheck-it -am verify -Pintegration` | `0` | `BUILD SUCCESS`（`21.704 s`）。Reactor 内 Surefire 运行 **17** 个测试全部通过；Failsafe（`edu.devcheck.it.DevCheckPlatformIT`）针对真实 WildFly `35.0.1.Final` + PostgreSQL `16.16` 运行 **7** 个全栈集成测试（`14.33 s`），失败 `0`、错误 `0`、跳过 `0`，所有 HTTP 响应实时对照 `/openapi.json` 校验通过。 |
| 3 | `DEV_CHECK_DB_PASSWORD=<REDACTED> JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./devcheck-it/scripts/dev-env.sh <start\|status\|stop>` | `0` | 独立环境生命周期入口实测通过：`start` 自动确认 PostgreSQL 16 就绪并部署 `ROOT.war`，`/api/health/live` 与 `/api/health/ready` 返回 `HTTP 200 {"status":"UP","mode":"REAL"}`，`stop` 干净终止 WildFly 进程。 |

## 3. AC 与 DEV-002 完成条件逐项核验

| 检查项 / AC | 验证方法与测试入口 | 实测观察结果 | 结论 |
| --- | --- | --- | --- |
| PostgreSQL 启动、幂等迁移与连通性 | `DevCheckPlatformIT#schemaMigrationAndHealthEndpointsWorkInRealMode`、`VersionedStorageAndRestContractTest` | WAR 启动时 `StartupInitializer` 自动幂等执行 `deploy/db/V1__init_schema.sql`，PostgreSQL 中存在 `schema_migrations` 及全部 11 张领域表（`projects`、`acceptance_criteria`、`source_snapshots`、`test_drafts`、`acceptance_mappings`、`test_runs`、`test_evidences`、`acceptance_reports`、`analysis_jobs`、`change_reports`、`audit_events`）。`/api/health/live` 与 `/api/health/ready` 返回 `200 {"status":"UP","mode":"REAL"}`（严禁 `FIXTURE`）；隔离指向不可达数据库端口时 `/api/health/ready` 真实返回 `503 {"status":"DOWN","mode":"REAL"}`。 | 通过 |
| OpenAPI 17 个操作与严格输入校验 | `OpenApiAndDtoValidationTest`、`DevCheckPlatformIT#projectCrudNotFoundAndStrictJsonValidation`、`OpenApiContractValidatorTest` | 17 个 REST 操作路径、状态码（`200`/`201`/`202`/`400`/`404`/`409`/`503`）及 `{code, message, requestId}` 错误协议与 `openapi.json` 一致；未知项目返回 `404 NOT_FOUND`，坏 JSON、空字符串、类型强转及未知额外字段（`additionalProperties: false`）均返回 `400 INVALID_INPUT`。包含 RESTEasy `ResourceBuilder` 公共无参构造器回归测试。 | 通过 |
| **AC-03**：AC 创建、去重、非空与版本递增 | `DevCheckPlatformIT#ac03AndAc04CriteriaRevisioningSnapshotsAndMappings`、`VersionedStorageAndRestContractTest` | `expectedRevision=0` 创建 `rev 1`；重复创建相同 `acId` 返回 `409 SNAPSHOT_CONFLICT`，空文本返回 `400 INVALID_INPUT`；`expectedRevision=1` 正常编辑递增为 `rev 2`，原 `rev 1` 映射保留在 `revision=1` 下，不自动冒充 `rev 2` 当前映射。 | 通过 |
| **AC-04**：历史版本绑定与不可变源码快照 | `DevCheckPlatformIT#ac03AndAc04CriteriaRevisioningSnapshotsAndMappings` | 读取最新 AC 返回 `rev 2`，带 `?revision=1` 精确返回历史 `rev 1` 原文；源码快照 `S1`、`S2` 独立持久化不可变；过期 `expectedRevision`、重复 manifest 路径或冲突快照写入均返回 `409 SNAPSHOT_CONFLICT` 且不覆盖已有记录；人工确认映射支持按 `acId` 与 `revision` 精确查询。 | 通过 |
| M1 默认生产保护（`503 NOT_IMPLEMENTED`）与公开 SPI | `DevCheckPlatformIT#m1DefaultProductionModeRejectsUnimplementedHandlersAndQueriesRealDb` | 默认生产启动（未开启测试处理器开关）下，`POST /draft-jobs`、`POST /change-jobs`、`POST /runs` 在完成请求体与项目/快照/版本校验后明确返回 `503 {"code":"NOT_IMPLEMENTED",...}`，绝不返回 `FIXTURE` 假成功报告；`GET /acceptance-reports` 与 `GET /change-reports` 真实查询 PostgreSQL。已公开 `AnalysisHandlerRegistry`、`DraftJobHandler`、`ChangeJobHandler`、`RunEvaluationHandler` 及全部仓储供 M2/M3 注册接入。 | 通过 |
| **AC-18**：有界异步作业状态机、并发与超时隔离 | `DevCheckPlatformIT#ac18AsyncJobLifecycleBoundedConcurrencyAndTimeoutIsolation`、`BoundedJobAndAtomicRollbackTest` | 显式以 `-Ddevcheck.test.handlers=enabled` 启动受控测试处理器后，异步提交返回 `202` 并经 `/api/jobs/{jobId}` 跟踪 `QUEUED -> RUNNING -> SUCCEEDED \| FAILED \| TIMEOUT`。在 `maxConcurrency=2` 与短超时边界下，慢任务触发 `TIMEOUT`（`error.code="MODEL_TIMEOUT"`，无半成品草稿）不阻塞并发正常任务独立完成 `SUCCEEDED`；处理器异常任务正确收口为 `FAILED`（`error.code="INVALID_DRAFT"`）。 | 通过 |
| **AC-19**：事务外等待、短事务原子回滚与幂等键 | `DevCheckPlatformIT#ac19IdempotencyAndShortTransactionAtomicRollback`、`BoundedJobAndAtomicRollbackTest` | 外部 `AnalysisHandler.analyze(...)` 在数据库事务外执行；结果实体（`TestDraft`/`ChangeReport`）、作业完成态与 `AuditEvent` 在单一 `REQUIRES_NEW` 短 JTA 事务内提交。注入 `ROLLBACK_BEFORE_AUDIT` 与 `ROLLBACK_AFTER_AUDIT` 异常后，直接核查 PostgreSQL 证实结果表与 `audit_events` 表均回滚为 `0` 行残留（作业标为 `FAILED`/`TRANSACTION_ROLLED_BACK`）。相同 `idempotencyKey` + 相同请求幂等返回同一作业且仅存单份结果与审计；相同 `idempotencyKey` + 不同请求负载返回 `409 SNAPSHOT_CONFLICT`。 | 通过 |
| **AC-17**：WildFly 服务重启与 PostgreSQL 历史恢复 | `DevCheckPlatformIT#ac17ServerRestartPreservesAllVersionedHistorySnapshotsMappingsAndJobs` | 在写入项目、AC `rev 1`/`rev 2`、快照 `S1`/`S2`、映射 `rev 1`/`rev 2`、已完成作业及草稿/变更/验收报告后，完整停止 WildFly 35 进程并以默认生产模式重新启动新 JVM 连接同一 PostgreSQL 16：验证 `503 NOT_IMPLEMENTED` 生产保护恢复生效，且通过 REST 完整读回上述全部历史版本、快照、映射、作业与报告，无内存态丢失（启动时亦支持将中断的运行中任务收口为 `FAILED`/`SERVER_RESTARTED`）。 | 通过 |

## 4. 独立检查边界与未执行项说明

- **本包独立检查与测试替身范围**：本次验证均运行于真实 WildFly `35.0.1.Final` 与真实 PostgreSQL `16.16` 之上。由于真实 LLM 草稿/解释处理器（`DEV-004`）、Surefire 确定性验收引擎（`DEV-005`）和变更建议处理器（`DEV-007`）属于 M2/M3 工作包，本次针对 `AC-18`、`AC-19` 及报告持久化链路的集成测试仅在测试阶段通过显式 JVM 参数 `-Ddevcheck.test.handlers=enabled` 启用受控脚本处理器（`ScriptedTestHandlers`）以验证通用作业调度、并发超时、幂等与短事务回滚机制；默认生产模式严格关闭该开关并返回 `503 NOT_IMPLEMENTED`。
- **尚未执行的跨包与后续阶段验证**：
  1. **M1 跨包桌面联调与复核**：同阶段 [DEV-003](../../../docs/tasks.md#dev-003)（JavaFX 桌面端与本地受控 Maven 执行）由 `part1` 独立实施；JavaFX 桌面端接入本包真实后端的基础 CRUD 联调及 `part3` 人工复核留待 M1 Milestone 阶段集成验收（`evidence/M1/acceptance.md`）。
  2. **M2/M3 真实业务处理器闭环**：真实模型 HTTP 调用、Surefire XML 安全解析与三态确定性判定、Git 工作区差异与变更建议闭环将在 M2/M3 接入本包公开 SPI 后实测。
  3. **Git 提交、变更补丁与 PR**：实现代码已提交为 `9f7bb33aa71a72804a2ba94c43fceea49941b221`（由 `git show --format=fuller --stat --patch 9f7bb33aa71a72804a2ba94c43fceea49941b221` 导出脱敏变更补丁 [9f7bb33.patch](9f7bb33.patch)），并已推送至远程分支 `origin/feature/dev-002-data-job-platform`、开启 [PR #12](https://github.com/Leoyyc1121/DevCheck/pull/12)（`Closes #1`）；PR 合并与跨包联调待 `part3` 复核与 M1 阶段集成验收。

## 5. PR #12 修复与独立复测

2026-12-12，项目负责人授权 AI 修复 [PR #12](https://github.com/Leoyyc1121/DevCheck/pull/12) 并以合并提交接入主分支。`part2` 的三个原始提交保留。复测对应维护者修复提交 `c1c16f7f6e8a97d60d9d8a5d9c9e19417a5cc28b`，见 [修复补丁](pr12-fixes.patch)。本节记录修复后的结果，第 1–4 节保留 `part2` 的原始验证。

复测环境为 Windows 11 amd64、Temurin JDK 25.0.4.1（编译目标 21）、Maven 3.9.11、WildFly 35.0.1.Final 和 PostgreSQL 16.16。PostgreSQL 由 WSL Docker 在本机隔离端口运行，启动前通过环境传入凭据。命令摘要见 [脱敏测试输出](test-and-it-summary.txt)。

| 命令或检查 | 退出码 | 实测结果 |
| --- | --- | --- |
| `.\mvnw.cmd -B -ntp clean` 后用 Git Bash 运行 `./devcheck-it/scripts/dev-env.sh status` | 0、0 | 本地 Maven 仓库没有预装 `devcheck-contracts`，同一 reactor 完成编译和命令执行。后端未启动时返回 `STOPPED`。 |
| `.\mvnw.cmd -B -ntp -pl devcheck-it -am verify -Pintegration` | 0 | Surefire 19 项（3 + 11 + 5），Failsafe 7 项。失败、错误、跳过均为 0，覆盖 AC-03、AC-04、AC-17、AC-18、AC-19 的后端独立验收范围。 |
| 使用错误密码运行 `./devcheck-it/scripts/dev-env.sh start`，再恢复正确密码启动 | 1、0 | 错误密码报告 PostgreSQL 认证失败，恢复原凭据后同一实例正常连接并部署 WAR。 |
| `./devcheck-it/scripts/dev-env.sh start`、`status`、`restart`、`status`、`stop`、`status` | 均为 0 | 启动和重启后 live、ready 均为 `HTTP 200`、`UP`、`REAL`。停止后显示 `STOPPED`，HTTP 和管理端口关闭、PID 文件清除，数据库仍报告 `READY`。 |

新增回归测试验证了两个边界。处理器收到中断后暂未退出时，作业已记录 `TIMEOUT` 且继续占用并发名额，后续作业保持排队，队列满时返回 `QUEUE_FULL`，迟交结果不会保存。旧式 PID 记录和启动时间不符的记录会被丢弃，记录指向的无关进程保持运行。首次 Windows 部署曾超过旧版 45 秒等待窗口，调整到两分钟后，集成测试和独立重启通过。

本轮验证使用独立 PostgreSQL，覆盖 JDBC、迁移和运行时启停。Compose 自动启动、停止数据库容器和清除卷未在本轮执行。`part3` 人工复核、JavaFX 跨包接线与 M1 验收仍待记录。

## 6. 跨模块契约 0.2

2026-12-12，提交 [0b7a092](https://github.com/Leoyyc1121/DevCheck/commit/0b7a09295a301ef5e94c048586cc2f8810161beb) 的 [Git 补丁](0b7a092.patch) 与[测试摘要](test-and-it-summary.txt) 对应本次复测。环境沿用第 5 节，独立 PostgreSQL 16.16 使用临时数据库，测试结束后销毁。`.\mvnw.cmd -B -ntp -pl devcheck-it -am verify -Pintegration` 退出 0，23 项常规测试（4 + 14 + 5）与 8 项集成测试全部通过，失败、错误、跳过均为 0。

| 验证范围 | 复测结果 |
| --- | --- |
| AC-03、AC-04，映射和快照 | `DevCheckPlatformIT` 通过 HTTP 补录空映射，确认同请求重试不增版本、过期修改返回 409，最新与历史查询一致。超长项目名、清单外的片段均返回 400。 |
| AC-17，升级与历史 | `VersionedStorageAndRestContractTest` 在 H2 中预置 V1 数据，首次测试发现旧索引被外键复用，调整迁移后可保留旧键、写入新版并再次重启。真实 PostgreSQL 从空库应用 V1、V2，WildFly 重启后 HTTP 读回草稿、映射版本、测试套件摘要、起止时间、变更片段及 AC 引用。 |
| AC-18、AC-19，恢复与事务 | `BoundedJobAndAtomicRollbackTest` 模拟延迟接通数据库，旧作业收口为 `SERVER_RESTARTED`，新任务不受重复探测影响。解释服务在事务外读到已提交的判定，抛错或引用错误时保留原文。更新映射后旧运行可重放，新运行提交过期映射返回 409。 |
| 共享契约 | `ContentHashesTest` 检查路径排序、分隔符、重复路径、换行差异和固定摘要。`ContractSmokeTest` 覆盖 19 个 HTTP 操作及固定响应。 |

同轮命令行复测执行 `./devcheck-it/scripts/dev-env.sh` 的 start、status、restart、status、stop、status，均退出 0。单独传入错误密码的 start 按预期退出 1。最后补充报告的 `testSuiteHash` 读回断言后，重新执行了上表的完整 Maven 集成命令。

本次仅验证了后端平台及跨模块接口。数据库延迟恢复与已有 V1 数据升级使用 H2，真实 PostgreSQL 覆盖迁移、服务重启及历史回读。解释服务与业务处理器使用测试替身。未验收真实模型、桌面联调、Compose 生命周期和 M1，`part3` 人工复核待记录。

## 7. DEV-002 合并后技术复核

2026-12-12，项目负责人委托 Codex 对 [Issue #1](https://github.com/Leoyyc1121/DevCheck/issues/1) 和 [PR #12](https://github.com/Leoyyc1121/DevCheck/pull/12) 进行合并后复核。检查基线为 [main 的 9f806e9](https://github.com/Leoyyc1121/DevCheck/commit/9f806e9a541d4baa4868f06bc3c4cefca3d53cc1)，包含合并后的修复 `0b7a092`。

**复核结论：DEV-002 的 8 项后端独立交付条件均有对应证据，本轮未发现阻塞 DEV-003 接入的问题。** 复核由 AI 执行。`part3` 人工审阅和 M1 联调仍待记录。

| 核对项 | 核对结果 |
| --- | --- |
| 部署、迁移、生产模式 | 核对第 5、6 节的 WildFly 和 PostgreSQL 记录。真实数据库就绪后可读写，认证失败按预期报错。默认部署缺少业务处理器时返回 `503 NOT_IMPLEMENTED`。 |
| AC-03、AC-04 | 检查需求修订、快照不可覆盖、片段归属及映射更正用例。重复提交不会增加映射版本，过期修改返回 409，历史绑定保留。桌面过期提示留待联调。 |
| AC-17 | 核对重启后读取需求、草稿、运行与变更报告的断言，包括映射版本、测试套件摘要、时间和归档片段。 |
| AC-18、AC-19 | 核对并发上限、超时隔离、重复键冲突、结果与审计回滚及事务外解释。解释失败仍能读取已保存判定。真实模型调用和 JavaFX 响应性留待相关阶段验证。 |
| 提交及 AI 记录 | 核对 [DEV-002 三段摘要](../../../docs/decisions.md#issue-dev-002)。确认 `9f7bb33`、`c1c16f7`、`0b7a092` 均在主分支历史中，三个归档补丁与对应 `git show --format=fuller --stat --patch` 输出在统一换行后逐字节一致。 |

**本次重新执行**　Windows 11、Temurin JDK 25，运行 `.\mvnw.cmd -B -ntp verify`，退出码 0。契约 4 项、服务端 14 项、运行环境 5 项，共 23 项通过，无失败、错误或跳过。见[脱敏输出](test-and-it-summary.txt)末尾。

**本次查验既有证据**　逐项核对 Failsafe 的 8 个测试用例与第 6 节集成结果，全部通过。`git diff --name-only 0b7a092 9f806e9` 确认两个版本之间只更新了文档和证据。本次未重跑真实数据库集成套件。测试替身的结果仅用于核对后端平台行为。
