# design.md · DevCheck 技术设计

本文件记录项目负责人完成的架构、模块、数据与接口设计。仓库内的 [OpenAPI](../devcheck-contracts/src/main/resources/openapi.json) 是组员实现共享的 HTTP 契约。产品规则和验收条件见 [spec.md](spec.md)。

## 部署与职责

~~~mermaid
flowchart LR
  U[开发者] --> F[JavaFX 桌面]
  F --> L[本地适配层]
  L --> W[本地源码 / Git / Maven / Surefire]
  F -->|HTTP REST: 明确上传的快照| S[Jakarta EE 后端]
  S --> C[证据判定与模型校验]
  S --> P[(PostgreSQL)]
  S -->|受控上下文| M[LLM API]
~~~

JavaFX 在用户本机；后端和数据库运行于 Docker Compose。用户本地文件只由本地适配层读取、写入和执行，后端不能根据 D:\ 路径去读客户端磁盘。服务端不能执行用户 Maven，也不能让模型返回的命令直接进入进程执行器。首版为单用户、环回接口；远程多人部署涉及认证隔离，另开范围评审后实施。

## 模块依赖

- contracts：不依赖 JavaFX/JPA，承载 DTO、状态和错误协议。
- core → contracts：DEV-005 新建，承载 Surefire 解析、映射与 EvidenceEngine。
- local → contracts：DEV-003 新建本地路径、审批与执行能力；DEV-006 扩展 GitAnalyzer、DiffFacts 和 ImpactGraph。
- ai → contracts：DEV-004 新建模型客户端和解释 Provider，只读取报告 DTO；DEV-007 扩展变更建议。
- server → contracts：DEV-002 建立 REST、仓储和 SPI，M1 只能通过测试处理器验证通用作业。M2 按实际交付增加 ai、core 适配，二者可以按契约各自接入，不相互依赖。
- desktop → local/contracts：JavaFX + HTTP client；不能直接依赖服务器 JPA 实体或直连数据库。
- it → 公共契约/必要测试支持：连接实际部署的后端与 PostgreSQL；不依赖开发者数据库残留。
- demo 是独立被测项目。其故意失败分支不能使产品 reactor 永久失败。

## Java 实现接口

~~~java
interface ModelClient {
    ModelResponse generate(ModelRequest request);
}
interface ProjectBoundary {
    Path requireInsideRoot(Path root, Path candidate);
}
interface MavenRunner {
    RunResult runApprovedTest(RunApproval approval);
}
interface GitAnalyzer {
    ChangeSet compareToWorktree(Path repository, String baselineCommitSha);
}
interface EvidenceEngine {
    AcceptanceReport evaluate(EvidenceBundle evidence, AcceptanceMapping mapping);
}
interface DraftValidator {
    ValidatedDraft validate(Draft draft, AllowedContext context);
}
~~~

审批对象保存 projectId、sourceSnapshotId、AC revision、draftHash、testSuiteHash/目标路径、动作与时间；内容变化后必须重新确认。模型既不能产生有效审批对象，也不能替用户批准。

错误至少区分 INVALID_INPUT、PATH_OUTSIDE_PROJECT、SNAPSHOT_CONFLICT、INVALID_DRAFT、MODEL_TIMEOUT、MAVEN_TIMEOUT、NO_REPORT、REPORT_INVALID、DB_UNAVAILABLE。HTTP 错误使用可解析 code/message/requestId；非法输入 400、版本冲突 409，内部错误不返回堆栈与凭据。

## 数据模型

| 实体/聚合 | 关键字段与约束 |
| --- | --- |
| Project | id、name、createdAt；本地路径由桌面端维护，不作为服务端文件访问依据 |
| AcceptanceCriterion | projectId、stableId、revision、text、selectedFiles；项目内 stableId + revision 唯一 |
| SourceSnapshot | projectId、id、manifest、contentHashes、selectedChunks；不可变 |
| TestDraft | id、snapshotId、AC revision、model/provenance、code、draftHash、REVIEW_REQUIRED/APPROVED/REJECTED |
| AcceptanceMapping | AC revision、mappingVersion、requiredTestcaseKeys、reviewer、reviewedAt；必需测试必须非空才可能 VERIFIED |
| TestRun | id、snapshotId、testSuiteHash、startedAt/endedAt、exitCode、runStatus、完整性与前后 hash |
| TestEvidence | runId、relativeReportPath、reportHash、testcaseKey、原始 XML 与解析状态；限制大小/禁外部实体 |
| AcceptanceReport | snapshotId、AC revision、mappingVersion、runId、deterministicStatus、evidenceIds、explanation 及解释校验结果 |
| AnalysisJob | jobId、type、idempotencyKey、status、startedAt/deadline、version、error；唯一请求键 |
| ChangeReport | baselineCommitSha、workingTreeSnapshotId、diff facts、possible impacts、建议及来源 ID |
| AuditEvent | projectId、jobId、动作、时间、脱敏结果；与对应结果同事务保存 |

JPA 乐观版本处理冲突，结果写入与审计同一事务；单 PostgreSQL 资源事务不包装成“跨资源 JTA 协调亮点”。大段源码与 XML 保存有大小限制，后续可移对象存储但首版不做。

## REST 契约

所有写请求先校验 projectId、所属快照与版本；请求和响应的字段定义及示例以仓库内 OpenAPI 为准，下面列出主要流程。

| 方法与路径 | 作用 |
| --- | --- |
| GET /api/health/live、/api/health/ready | 进程存活 / 能否实际连接和使用数据库 |
| POST /api/projects；GET /api/projects/{id} | 创建与恢复项目 |
| POST /api/projects/{id}/criteria | 添加/更新带 expectedRevision 的 AC |
| POST /api/projects/{id}/snapshots | 保存明确选择的内容与 manifest |
| POST /api/projects/{id}/draft-jobs | 以 snapshot、AC revision 申请测试草稿 |
| GET /api/jobs/{jobId} | 查询有限状态异步模型任务 |
| GET /api/projects/{id}/drafts | 列出项目的历史草稿 |
| POST /api/projects/{id}/mappings | 保存带版本检查的人工映射 |
| GET /api/projects/{id}/mappings/history | 指定 acId 和 revision，按版本读取映射历史 |
| POST /api/projects/{id}/runs | 上传原始报告与运行元数据，服务器重新校验并判定 |
| GET /api/projects/{id}/acceptance-reports | 获取对应版本的确定性验收及合规解释 |
| POST /api/projects/{id}/change-jobs | 上传差异事实、baseline SHA 与工作区快照，生成建议 |
| GET /api/projects/{id}/change-reports | 查看历史变更报告 |

审批和 Maven 运行是桌面本地动作；服务端返回草稿并不等于授予本机执行权限。

## 接口负责人和基座

- DEV-002 实现项目、AC、快照、映射与历史的读写，负责共享作业路由、job 查询、报告和验证仓储、真实 DB 集成入口。OpenAPI 已定义项目列表和详情、指定 AC revision、映射、报告筛选及恢复读写。
- DEV-004 负责草稿作业处理器与解释 Provider。DEV-005 负责上传报告、确定性判定与验收报告查询。DEV-007 负责变更作业处理器和历史查询。DEV-003、DEV-008 按同一协议实现相应桌面调用。
- OpenAPI 在 `devcheck-contracts/src/main/resources/openapi.json`，测试替身在 `devcheck-contracts/src/test/`。job 从提交端点返回 `202` 和 `jobId`，客户端查询 job，成功后读取 `draft` 或 `changeReport`。共享 Java 作业与解释接口在 `devcheck-contracts/src/main/java/`。
- testcase key 的基础形式为 `全限定类名#XML testcase.name`，保留参数化名称原样。若某运行出现重复 key，先判作映射歧义并显示缺少证据。`complete` 与源码/测试 hash、报告 hash、运行状态一同决定 run 是否可信。相同 `runId` + 同请求幂等返回已有报告，内容冲突返回 409。模型解释失败时仅回退解释字段。
- 准备 10 个评估场景和预期的原始样本计划，约定单条 AC、所需源码、编译判据、引用集合和不允许的通过陈述。M3 在真实产品上冻结评估集版本，M4 用同一组场景进行实际评估。

## 客户端模型连接检查

项目负责人在 M1 集成时要求通过客户端输入个人 API Key。[模型设置](../devcheck-desktop/src/main/java/edu/devcheck/desktop/ModelProbe.java) 仅在用户核准目标后发起所选的 HTTPS 请求。列表检查使用 GET /models，在客户端比对 ID。生成检查使用 POST /chat/completions，仅提交固定短消息。两个操作均需单独确认，不自动重试。更改地址会清空原密钥。禁止把授权头、响应正文、密钥或用户名写入诊断和提交材料。

这一入口只用于验证账户和网络。DEV-004 接入实际业务时仍按后端 SPI 与环境密钥约定执行，禁止把客户端密钥写入项目 DTO、数据库或 Maven 子进程。若未来需要后端使用个人密钥，须先明确授权范围和会话生命周期，在双方接口中另行设计。

## 跨模块契约 0.2

[OpenAPI](../devcheck-contracts/src/main/resources/openapi.json) 定义 19 个 HTTP 操作。桌面端使用 [HTTP 样例](../devcheck-contracts/src/test/resources/http-fixtures.json) 与 [共享摘要工具](../devcheck-contracts/src/main/java/edu/devcheck/contracts/ContentHashes.java)。JPA 实体与仓储留在 WAR 内。替身返回固定样例，编辑、重试与重启用真实服务验证。

### 文件与摘要

- 本机校验根目录、符号链接及排除项后再调用 `ContentHashes.relativePath`。项目相对路径统一使用 `/`，保留大小写，拒绝空段、点段、绝对路径和规范化重名。片段路径必须在 manifest 内，sourceId 在本次请求内唯一。客户端根据同一份文件内容计算摘要并提取片段，服务端校验清单归属。
- `sha256(byte[])` 对磁盘原始字节计算摘要。草稿和上传的 XML 文本用 `utf8(String)`，固定 UTF-8，保留换行和 BOM。输出 64 位小写十六进制。换行改变会使摘要改变。XML 读取后到上传、服务端重算前都保留原文。
- `manifest(Map<路径,文件摘要>)` 先规范路径，按 Java String 自然序排列。每项编码为 UTF-8 路径、单字节 0、十六进制摘要、单字节 LF，拼接后取 SHA-256。[跨平台测试向量](../devcheck-contracts/src/test/java/edu/devcheck/contracts/ContentHashesTest.java) 固定预期值。
- `sourceHashBefore/After` 覆盖生产源码、构建文件和选定配置的同一清单，前值应与快照 manifest 重算值一致。`testSuiteHash` 是批准运行时的测试源清单，写入的草稿按实际目标路径只计一次。`testHashBefore/After` 覆盖同一范围。`workingTreeSnapshotId` 对 Git 分析范围内当前存在的文本文件清单计算，包含测试和未跟踪文件。删除事实另存于 changes，与 baselineCommitSha 共同解读。
- DEV-003 在执行前后计算摘要，DEV-005 再次核对快照、套件和 `reports[].sha256`。任何不一致都禁止判定为 VERIFIED。DEV-002 的脚本处理器只用于平台测试。

### 需求、映射与运行

1. 桌面重开项目后恢复 AC 和最新快照，调用 `GET /api/projects/{projectId}/drafts` 列出历史草稿。依据 snapshotId 与 AC revision 标明过期。写入、运行前重新核对本地文件并请求授权。
2. 每个 `(projectId, acId, revision)` 有独立的 `mappingVersion`。第一次 POST 省略此字段或传 0，结果为 1。修改时传读取的版本，成功后加 1。内容和审核人完全相同的重试返回已有版本。过期修改返回 409，刷新后由用户重新确认。允许空映射，判定为缺证据。
3. GET mappings 默认每条当前 AC 只返回最新映射。用 `mappings/history?acId=AC-1&revision=1` 按升序恢复明确版本。V2 迁移把 V1 映射保留为版本 1。旧报告缺少映射版本时显示来源未知，禁止推断为当前结果。
4. `POST /runs` 的 criteria 数组元素携带 acId、revision 和 mappingVersion，0 表示当时无映射。新运行遇到版本冲突时返回 409，禁止自动换用新映射提交旧结果。旧客户端缺字段时以服务端读取的最新映射为准。`startedAt`、`endedAt` 为 Runner 采集的 UTC ISO-8601 时间，成对上传，结束时间不得早于开始。缺失时按未知处理。查询报告返回绑定的映射版本、`testSuiteHash` 和可用的起止时间，供桌面端核对当前测试文件是否发生变化。
5. 同一 runId 和请求重放返回原结果。`RunEvaluationHandler` 只计算确定性结论和保底文案。服务端将运行、证据、结论和审计原子提交后，在事务外调用 `EvidenceExplanation`。DEV-004 的 Provider 设置网络超时并验证回复与 Facts 一致。服务端复查引用，只在新事务中更新合规解释。失败时原结论和文案仍可读。DEV-003 用后台请求处理等待，必要时按 runId 查询。
6. 旧报告与当前 AC、映射版本、快照或测试套件不一致时只在历史中展示。未知元数据按缺少证据处理。

### 变更与历史来源

DEV-006 为每个片段分配唯一 sourceId，输出 `sources[].path/startLine/text`。DEV-008 将这些片段和 `criteria: [{acId, revision}]` 随 ChangeJob 提交。省略或空列表代表本次没有选取 AC。服务端按项目和精确版本解析需求正文，交给 DEV-007 的 `ChangeJobHandler.Input.criteria()`。请求幂等指纹包含版本选择。改动和影响仅引用随请求提交的来源，建议也须由 DEV-007 校验。历史报告和成功作业均从已保存的作业请求恢复 sources 与 criteria。桌面端按本报告的 ID 导航，文件变化时展示归档片段，旧数据缺失时显示不可定位。

## 运行时 AI 契约

| 功能 | 模型允许输出 | Java 必须校验 |
| --- | --- | --- |
| 测试草稿 | acId、snapshotId、relativeTestPath、code、sourceRefs | 精确字段/类型、当前 AC/快照、引用属于发送集合、src/test 目标范围、长度 |
| 验收解释 | 已给定的 acId/status、说明文本、evidenceIds | status 与 EvidenceEngine 完全一致，所有 ID 均实际提供；不匹配回退确定性文本 |
| 变更建议 | changeIds、possibleImpactIds、reason、suggestedChecks、sourceRefs | ID 存在且本次提供，建议不能变为自动执行动作；不编造验证结果 |

合法格式与 ID 只能拦截可机器验证的错误；语义充分性仍需人检查。源码文本与 diff 只作数据；不因其中出现指令就改变权限。首版固定工作流，不向模型开放通用写文件/执行工具，也不引入不必要的工具循环。

初始建议边界：单次模型 HTTP 30 秒、并发 2、一次草稿最多 8 个片段/总 32 KiB、单个文本文件 256 KiB、当次报告总量 10 MiB、Maven 运行 120 秒。参数作为首版起点，由对应实施 Issue 集中配置并测试边界，真实模型预算由团队填写。

模型调用在数据库事务外，由受管理的有界后台任务处理；提交结果时新开短事务。超时/服务重启的运行中任务标失败或需重试，不承诺首版自动恢复长任务。Fake 仅用于确定性工程测试，真实模型验证独立开展。

处理器使用 `AnalysisHandler.Request.deadline()` 为外部调用设置剩余时限，并在中断时尽快结束。作业到期立即标记 `TIMEOUT` 并请求中断。处理器返回前仍占用一个并发名额，晚到的候选结果会被丢弃。所有名额占满时，后续作业留在有界等待队列，队列满后返回 `503 QUEUE_FULL`。

## 本地开发环境

发布前基座使用 JDK 21、Maven Wrapper 3.9.11，父 POM 固定 Jakarta EE 10 API、JavaFX 21.0.11 和 JUnit 5。后端使用支持 Java 21 的 Jakarta EE 10 运行时，DEV-002 以 WildFly 35 系列为基准固定版本、WAR 部署方式和驱动。PostgreSQL 16 的开发配置在 `deploy/compose.dev.yaml`，连接为 `jdbc:postgresql://127.0.0.1:55432/devcheck`，默认用户为 `devcheck`，密码从开发环境读取。M4 再容器化真实后端。
