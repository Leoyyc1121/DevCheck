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

## 桌面交互与证据复核

本节补充 M4 后的交互调整。JavaFX 沿用既有 HTTP 契约和数据库。验收主流程为输入需求、审核测试、运行与结果。Git 比较和模型设置作为独立工具。以下规则也适用于准备新的答辩截图和演示。

- **生成**。客户端先检查多条需求所选路径的并集，缺快照时展示待发送的清单与实际正文。每个快照最多 8 个文件、32 KiB，超出时需分批。一次确认列明需求、文件及模型请求数。队列每次最多并发两项，每项有独立作业、状态与幂等键。停止等待会清空未发任务，已经提交的作业可能仍会完成并产生费用。
- **审核**。本地 TestCatalog 仅解析 Java 语法，识别普通 JUnit 5 方法，不加载测试类或运行注解处理器。用户可以补选已有测试。参数化用例等以测试套件摘要匹配的当次 XML 为准。确认时固定版本、路径、代码哈希和勾选项。多个需求命中同名文件时可预览独立类名，改名有歧义时停止。先在本地写入，再按乐观版本保存关联。两个操作无法跨设备原子提交，后一步出错时明确提醒刷新核对，禁止静默覆盖。
- **结果**。Java 根据准确的用例键、绑定版本和本次 Surefire XML 判定。失败摘要只提取允许的布尔值、数字、null、异常类型和文件行号，不转抄任意异常内容。缺少可验证信息时指明证据缺口。用户确认后，向模型提供本次需求原文、判定、原因码和相关 ID，并附最多 12 项唯一匹配的测试观测，优先保留错误和失败。观测仅包含普通方法名、结果和受限诊断，不含用例参数、原始 XML 或日志。当前报告将合规的 `modelAnalysis` 按「AI 分析」和「下一步」放在证据摘要下方，旧版单行说明仍可在折叠证据中查看。报告按条件只展示最新记录，过期结果不呈现为当前通过，也不沿用其建议。
- **Git**。逐文件说明由本机基于同一比较的事实和留存片段生成，不额外调用模型。以当前工作区和固定基准做比较，独立列出一跳依赖。新客户端固定发送 `criteria: []`，避免后端隐式读取项目需求。新报告仅复核工作区，旧报告保留关联需求的版本校验。跳过及片段截断均明示，敏感文件只计排除数。模型建议仍需额外授权。归档核对只用当时的片段，入口收在更多选项中。
- **比较边界**。桌面端和模型适配器共用 contracts 的 `BoundaryChange`，用 `BASELINE` 和 `WORKTREE` 标记区分新旧侧，重命名时核对旧路径。两份 Java 源码须从首行开始、无截断且仅一行有实质变化。只解释简单 `if` 或 `return` 中同一对操作数在 `>` 与 `>=` 或 `<` 与 `<=` 之间的切换。缺侧、注释上下文不明、复合条件和其他改动沿用普通差异展示。规则只确定相等时的条件值，运费等业务结果仍须结合需求与测试判断。
- **整体分析**。获授权后将有来源的净改动、关联影响和片段交给模型。按输入次序为变更编号，模型按编号分别概括功能变化，并给出一份架构说明、可能影响及复测建议。编号缺失、重复、越界或输出包含代码及执行结论时拒绝整份分析，仍显示本地事实。片段不足、超出 64 KiB 输入上限或模型不可用时不臆造业务含义。分析不能证明实际运行结果，也无法全面验证架构和业务推断。
- **方向与归档**。对 `boundaryFacts` 识别的等号变化，模型提供场景和条件成立、不成立时的业务结果，Java 依据实际新旧比较符排列。来源和变更、影响编号从同一份输入绑定到整份报告。复用原建议的 `text`、`reason` 存放复测建议与影响，通过可选 `overview` 保存功能清单和架构说明。原有 JSON 存储无需迁移。旧格式仅展示可核对的建议。方向措辞规则可能误拦或漏判，需对照来源复核。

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

M1 的 HTTP 200 仅证明客户端能收到模型回复。真实业务请求按下文的授权约定由 DEV-004 接入。连接检查不会授权后端，也不计作草稿或分析成功。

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
5. 同一 runId 和请求重放返回原结果。首次响应、普通重放和并发重放均按请求中的 AC 与修订顺序返回，不依赖数据库时间戳精度。`RunEvaluationHandler` 只计算确定性结论和保底文案。服务端将运行、证据、结论和审计原子提交后，在事务外调用 `EvidenceExplanation`。从服务端开始处理提交起，全部条件共用 25 秒的解释时限。每次请求取剩余时间与单条时限的较小值。有需求正文时单条时限为 8 秒，兼容无正文的旧调用时为 5 秒。过期即停止发起新调用，迟到或矛盾的回复不覆盖原判定和说明。回复须与 Facts 一致，服务端复查引用后在新事务中更新说明。桌面 POST 超过 45 秒时以 runId 查询一次已提交报告，校验 runId 和 snapshotId。查询不携带模型授权，不自动重发 POST。
6. 旧报告与当前 AC、映射版本、快照或测试套件不一致时只在历史中展示。未知元数据按缺少证据处理。

### 变更与历史来源

DEV-006 为每个片段分配唯一 sourceId，输出 `sources[].path/startLine/text`。DEV-008 将这些片段和 `criteria: [{acId, revision}]` 随 ChangeJob 提交。省略或空列表代表本次没有选取 AC。服务端按项目和精确版本解析需求正文，交给 DEV-007 的 `ChangeJobHandler.Input.criteria()`。请求幂等指纹包含版本选择。改动和影响仅引用随请求提交的来源，建议也须由 DEV-007 校验。历史报告和成功作业均从已保存的作业请求恢复 sources 与 criteria。桌面端按本报告的 ID 导航，文件变化时展示归档片段，旧数据缺失时显示不可定位。

## 后续实施约定

M2 已完成真实草稿、运行判定、可选解释和 Git 事实引擎。变更契约已扩展为 0.3，保留 0.2 历史兼容。M3 接入变更建议、持久化与桌面报告。详见 [M2 交接](../evidence/M2/acceptance.md#m3-交接)。

### 模型授权

DEV-004 负责桌面、启动器、服务端适配和模型客户端的整条链路。用户可单独选择以下模式。CI 使用本地模型替身，不注入真实凭据。

| 选择 | 如何使用 | 出错时的行为 |
| --- | --- | --- |
| 本次使用客户端密钥 | 一键启动的本机后端验证通过后，展示供应商、模型、用途、发送范围和额度提示。用户单独同意后，仅对本次业务 POST 带上专用请求头 `X-DevCheck-Model-Key` 和已登记的 `X-DevCheck-Model-Profile`。 | 地址变化清空密钥。未授权、身份不符、配置不匹配或鉴权失败时拒绝调用，禁止自动切到其他账户。 |
| 使用后端配置 | 手动启动和 Compose 可明确选择此模式。仅服务端读取 `DEV_CHECK_MODEL_KEY` 和 `DEV_CHECK_MODEL_PROFILE`。桌面只发送本次选择及已确认的业务数据。 | 缺配置则提示不可用。不能退到假结果，证据计算和历史读取仍可用。 |

- 仅允许经过确认的草稿、运行解释和变更建议请求使用模型。`POST /runs` 可不申请解释。列表、连接检查、轮询、历史查询和重放不触发额外生成。首个配置 `deepseek-flash` 对应 M1 验证的 `https://api.deepseek.com` 和同名模型，其他配置须在后端显式登记。禁止客户端指定任意转发 URL，模型请求只走 HTTPS，禁用重定向。
- 仅向启动器本次拉起且已核验身份的环回服务转交个人密钥。启动器为双方建立临时信任，例如用一次性随机挑战与共享会话密钥验证服务身份，限制到该进程和已验证连接。禁止仅靠端口或 ready 认定可信。复用旧进程、外部指定地址、容器及 FIXTURE 不接受客户端密钥。一键脚本和开发服务脚本先在移除模型配置及旧会话凭据的子环境里运行 Maven，再以独立 JVM 启动运行环境。桌面构建产物 desktop-launch.txt 只记录 Maven 路径和类路径。后端配置仅供服务端使用，桌面与 Docker 子进程均清除它。首次启动的临时会话凭据在构建后生成，直接传给本次启动的后端和桌面。
- 服务端把授权绑定到本次请求或作业，交给独立的内存调用上下文。不得写入业务 DTO、作业参数、幂等指纹、提示词、数据库、磁盘、日志、异常、截图或 Maven 子进程。请求头也要脱敏。禁止使用可被下一请求继承的全局密钥。完成、排队拒绝、异常、取消、超时和退出均释放对应上下文，重启不恢复授权。清除或退出桌面会话后不能再次使用旧密钥。
- DEV-004 在 server 内适配 `DraftJobHandler` 和 `EvidenceExplanation`，复用已提交事实并限定解释时限。DEV-005 只实现 `RunEvaluationHandler` 和确定性查询路径，无需获取凭据。DEV-007 复用相同授权层。模型不可用或输出不合规时，草稿拒绝、解释保留模板、变更保留事实并注明建议不可用。

### 验收判定顺序

DEV-005 按下列顺序执行，先校验提交和整次运行，再逐 AC 判定。每个结果保留命中的原因、映射版本和证据 ID。

| 顺序 | 条件 | 期望 |
| --- | --- | --- |
| 1 | 同 runId 重传相同内容，或同 ID 异内容、新提交使用过期版本 | 相同重放只读原结果，不重复解释。冲突返回 409。旧报告保持原值并标为历史。 |
| 2 | 已接收的运行不完整、非 FINISHED、编译失败、超时、前后摘要冲突、无有效当次 XML | 全部 AC 缺证据，不能凭残留 failure 判失败。格式或摘要非法的上传按接口拒绝，不创建有效结论。 |
| 3 | 有效运行中，某必需 key 唯一命中 failure 或 error | 该 AC 为 FAILED。其他必需项缺失、跳过或重复时同时列出原因。 |
| 4 | 无确定失败且映射为空，或任一必需 key 缺失、重复、跳过或不能确认 | NEEDS_EVIDENCE。重复 key 即使一条 pass 一条 failure 也不能择一作为证据。 |
| 5 | 非空映射中每个必需 key 唯一且全部 pass | VERIFIED。未映射失败不改变此 AC 的状态，另列整次执行信息。 |

Runner 核对实际文件并提供前后摘要和本轮报告。服务端核对已存快照、所报测试摘要的一致性、运行时间和 XML 原文摘要。只有摘要时不能声称重新读取过客户端测试源。非零退出码本身不决定任何 AC。模型解释始终在判定提交之后进行。

服务端根据已保存的清单重算源码摘要。新提交必须绑定当前快照、AC 修订和确认的映射版本，提交事务取得项目锁后再核对一次，版本冲突返回 409。已存在的相同请求优先读回历史。测试套件摘要与运行前后测试摘要不一致时，整次运行缺少可信证据。

仅接收 `target/surefire-reports/TEST-*.xml`。摘要按未修改的原文计算。解析时拒绝声明数量与明细不符、测试键不完整或相互矛盾的结果。Runner 先隔离旧目录。若 XML 提供套件时间且运行时间已知，最早与最晚时间都须在本次运行窗口内，考虑秒级精度允许 1 秒偏差。没有时间戳的 XML 不能单独证明生成时间。文件级证据保留原始 XML，测试级证据保留精确键和序列化片段。

### 变更契约交接

两个读取端点提供共用的 gitSuccess、gitEmpty、gitDegraded、gitLegacy 替身。FixtureServer 在测试资源中读取 DEV-006 的两份冻结请求，作业和历史共享同一份事实。测试入口与请求头见 [Git 样本说明](../fixtures/git/README.md#m3-同一批事实重放)。

DEV-006 在 M2 结束前交付 0.3 兼容扩展。同步维护 `devcheck-contracts/src/main/resources/openapi.json`、`src/test/resources/http-fixtures.json`（同模块）与契约测试。保留原必填字段及 0.2 样例。新字段在旧数据上可缺省，新生产者遵守以下约定。

| 对象 | 约定与反例 |
| --- | --- |
| `ChangeFact` | `type=SKIPPED` 必须有 `skipReason`，区分二进制、超限、排除、链接和无法读取。禁止把不可读项伪装为删除。`NO_NET_CHANGE` 保留变化层但不计入净变化。敏感排除项仅在本地按原因计数，不发送路径或内容。 |
| `sources` 与 `Impact` | 用 `sourceId` 关联 `path/startLine/text`，片段增补 `side` 取 `BASELINE` 或 `WORKTREE`。删除引用基准，新增引用工作树，修改保留前后依据。影响边用 `changeIds` 绑定触发改动并附可核对的引用。旧数据无侧别时不猜测。 |
| `ChangeReport.suggestedChecks[]` | 保留 `text/sourceRefs`。DEV-007 将模型建议逐条映射为带 `changeIds/possibleImpactIds/reason` 的记录。引用必须属于本次实际发送的集合，不能以全库存在代替。无影响时允许空影响列表。 |
| `ChangeReport` | 增补 `suggestionStatus`（`AVAILABLE`、`UNAVAILABLE`、`NOT_REQUESTED`）及可选 `suggestionReason`。无可分析净变化时不调用模型。模型失败时保存原事实、空建议及脱敏原因。用户取消或整项作业超时沿用作业终态，不允许晚到结果覆盖。 |

样本由 DEV-006 用临时 Git 仓库重建，提供基准、期望清单、请求、成功/空/降级/旧版历史响应和越界引用反例。HTTP 替身在同一操作的 `scenarios` 下扩展。DEV-007 对接 `ApiDtos`、存储及回读，DEV-008 先用同一份样本开发界面。M3 关口用真实服务重放同一批数据，核对 ID、行号、版本与历史内容。

### 处理器与回归

`devcheck-ai`、`devcheck-core` 各自只依赖共享契约，server 按包增量注册适配器及依赖。DEV-004 负责草稿和解释，DEV-005 负责运行，DEV-007 负责变更。各包分别提交对应的注册、测试和构建项。禁止用其他包尚未交付的模块作为本分支构建条件。

| 测试场景 | 必须断言 |
| --- | --- |
| 显式缺少本处理器的隔离部署 | `DevCheckPlatformIT` 的首次请求、重启后保护及 `WorkbenchIT` 对应不可用路径仍精确断言 `503 NOT_IMPLEMENTED`。按处理器隔离，不能关闭其他业务检查。 |
| 平台脚本或桌面 FIXTURE | 仅显式开启 `DEV_CHECK_TEST_HANDLERS=enabled` 的平台测试使用脚本。桌面固定样例独立运行，不能计入真实功能。 |
| 已注册的正常部署 | 分别验证草稿待审核、真实 XML 判定和变更报告历史。PR 在模型 HTTP 边界替换供应商，保留产品处理器、REST 和数据库。真实模型另行授权验证。禁止同时接受正常结果与 503。 |

每个处理器的负责人都要在自己的分支上交付对应的缺失与注册用例。复用 M1 集成启动环境，按处理器拆开混在同一测试中的断言，并保留原有数据恢复、历史与重启检查。集成时由 part1 合并交叉改动，验证所有已交付处理器同时注册。

### 启动与部署

DEV-008 统一桌面和启动器的地址选择，DEV-010 在隔离环境复测。显式选择优先于 `DEV_CHECK_BACKEND_URL`，默认本机 `127.0.0.1:8080`。仅接受受支持的环回地址，固定样例 `18080` 需单独选择。指定外部管理的后端时只连接并检查模式与就绪，失败时显示目标及重试入口，禁止偷偷启动第二套服务或切到样例。退出只清理本次启动器拥有的进程。

Compose 默认仅将 HTTP 发布到 `127.0.0.1:18081`，数据库走独立网络与命名卷。与开发库及一键启动库分离。部署验证需对照所连端口、健康响应和新写入的数据，证明 JavaFX 访问的是目标实例。Windows EXE、脚本和手动启动均不依赖开发者机器上的绝对路径。

## 运行时 AI 契约

| 功能 | 模型允许输出 | Java 必须校验 |
| --- | --- | --- |
| 测试草稿 | acId、snapshotId、relativeTestPath、code、sourceRefs | 精确字段/类型、当前 AC/快照、引用属于发送集合、src/test 目标范围、长度、Java 语法、包名及文件名与类名一致、真实 Jupiter 测试方法 |
| 验收解释 | 已提交的 acId、status、evidenceIds 和模型给出的 analysis、nextStep | 逐条核对条件、判定和全部证据 ID，屏蔽常见越权判定、控制符与链接。校验不通过时保留确定性文本 |
| 变更建议 | changeIds、possibleImpactIds、reason、suggestedChecks、sourceRefs | ID 存在且本次提供，建议不能变为自动执行动作；不编造验证结果 |

合法格式与 ID 只能拦截可机器验证的错误；语义充分性仍需人检查。源码文本与 diff 只作数据；不因其中出现指令就改变权限。首版固定工作流，不向模型开放通用写文件/执行工具，也不引入不必要的工具循环。

首版按 Maven Surefire 的默认类名模式接收 `Test*`、`*Test`、`*Tests` 或 `*TestCase`。服务端通过 JDK 编译器树 API 解析一份内存中的 Java 21 源码，关闭注解处理，只做语法解析。目标类必须是非抽象顶层类，至少有一个非 private、非 static、有方法体、返回 void 的 Jupiter @Test 方法。支持显式导入、Jupiter 通配导入或全限定注解。此时不做依赖解析、编译和执行，仍需人工审阅及本地验证。

初始建议边界：单次模型 HTTP 30 秒、并发 2、一次草稿最多 8 个片段/总 32 KiB、单个文本文件 256 KiB、当次报告总量 10 MiB、Maven 运行 120 秒。参数作为首版起点，由对应实施 Issue 集中配置并测试边界，真实模型预算由团队填写。

模型调用在数据库事务外，由受管理的有界后台任务处理；提交结果时新开短事务。超时/服务重启的运行中任务标失败或需重试，不承诺首版自动恢复长任务。Fake 仅用于确定性工程测试，真实模型验证独立开展。

处理器使用 `AnalysisHandler.Request.deadline()` 为外部调用设置剩余时限，并在中断时尽快结束。作业到期立即标记 `TIMEOUT` 并请求中断。处理器返回前仍占用一个并发名额，晚到的候选结果会被丢弃。所有名额占满时，后续作业留在有界等待队列，队列满后返回 `503 QUEUE_FULL`。

## 本地开发环境

发布前基座使用 JDK 21、Maven Wrapper 3.9.11，父 POM 固定 Jakarta EE 10 API、JavaFX 21.0.11 和 JUnit 5。后端使用支持 Java 21 的 Jakarta EE 10 运行时，DEV-002 以 WildFly 35 系列为基准固定版本、WAR 部署方式和驱动。PostgreSQL 16 的开发配置在 `deploy/compose.dev.yaml`，连接为 `jdbc:postgresql://127.0.0.1:55432/devcheck`，默认用户为 `devcheck`，密码从开发环境读取。M4 再容器化真实后端。
