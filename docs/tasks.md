# tasks.md · DevCheck 工作包、分工与 Milestone

组员领取 DEV-002 至 DEV-012，共 11 个实施 Issue，分属 M1–M5。项目负责人完成需求分析、设计和发布前基座，这部分写入 [decisions.md](decisions.md#发布前工作)。DEV 编号保留，方便追踪原计划。

## 阶段开工规则

[M1](../evidence/M1/acceptance.md)、[M2](../evidence/M2/acceptance.md)、[M3](../evidence/M3/acceptance.md) 和 [M4](../evidence/M4/acceptance.md) 已通过。M5 已开放 [DEV-012](#dev-012)，由 part1 实施、part2 复核。

同阶段没有Issue之间的启动或独立检查依赖。AI可在单个工作包内顺序实施多项子步骤，不再为每个小步骤建Issue。独立开发可用前阶段已交付的固定契约/测试替身；真实功能验收必须接入真实组件，不能用替身替代。

| 工作包 | GitHub Issue | Milestone | 实施工作 | 实施人 / 复核人 | 开工前置 |
| --- | --- | --- | --- | --- | --- |
| [DEV-002](#dev-002) | [#1](https://github.com/Leoyyc1121/DevCheck/issues/1) | [M1](https://github.com/Leoyyc1121/DevCheck/milestone/1) | 完成 Jakarta EE 数据平台、版本存储与作业框架 | `part2` / `part3` | 基础工程发布 |
| [DEV-003](#dev-003) | [#2](https://github.com/Leoyyc1121/DevCheck/issues/2) | [M1](https://github.com/Leoyyc1121/DevCheck/milestone/1) | 完成桌面验收工作流与本地受控执行能力 | `part1` / `part2` | 基础工程发布 |
| [DEV-004](#dev-004) | [#3](https://github.com/Leoyyc1121/DevCheck/issues/3) | [M2](https://github.com/Leoyyc1121/DevCheck/milestone/2) | 完成真实模型接入、测试草稿与合规解释 | `part3` / `part4` | M1完整验收通过 |
| [DEV-005](#dev-005) | [#4](https://github.com/Leoyyc1121/DevCheck/issues/4) | [M2](https://github.com/Leoyyc1121/DevCheck/milestone/2) | 完成真实测试证据解析与确定性验收引擎 | `part4` / `part1` | M1完整验收通过 |
| [DEV-006](#dev-006) | [#5](https://github.com/Leoyyc1121/DevCheck/issues/5) | [M2](https://github.com/Leoyyc1121/DevCheck/milestone/2) | 完成 Git 工作区差异与可追溯影响事实引擎 | `part2` / `part3` | M1完整验收通过 |
| [DEV-007](#dev-007) | [#6](https://github.com/Leoyyc1121/DevCheck/issues/6) | [M3](https://github.com/Leoyyc1121/DevCheck/milestone/3) | 完成变更分析后端、来源约束与验证建议 | `part3` / `part4` | M2完整验收通过 |
| [DEV-008](#dev-008) | [#7](https://github.com/Leoyyc1121/DevCheck/issues/7) | [M3](https://github.com/Leoyyc1121/DevCheck/milestone/3) | 完成变更报告界面与全产品异常体验 | `part1` / `part2` | M2完整验收通过 |
| [DEV-009](#dev-009) | [#8](https://github.com/Leoyyc1121/DevCheck/issues/8) | [M4](https://github.com/Leoyyc1121/DevCheck/milestone/4) | 完成全面测试、覆盖率、CI 与发布候选回归 | `part4` / `part1` | M3完整验收通过 |
| [DEV-010](#dev-010) | [#9](https://github.com/Leoyyc1121/DevCheck/issues/9) | [M4](https://github.com/Leoyyc1121/DevCheck/milestone/4) | 完成后端与数据库容器化及隔离复现 | `part2` / `part3` | M3完整验收通过 |
| [DEV-011](#dev-011) | [#10](https://github.com/Leoyyc1121/DevCheck/issues/10) | [M4](https://github.com/Leoyyc1121/DevCheck/milestone/4) | 完成真实模型质量评估与阶段 AI4SE 审计 | `part3` / `part4` | M3完整验收通过 |
| [DEV-012](#dev-012) | [#11](https://github.com/Leoyyc1121/DevCheck/issues/11) | [M5](https://github.com/Leoyyc1121/DevCheck/milestone/5) | 完成英文交付、五阶段证据与四人演示 | `part1` / `part2` | M4完整验收通过 |

## 发布与领取

基座已推送到公开的 [GitHub 仓库](https://github.com/Leoyyc1121/DevCheck)。11 个实施任务已挂入 [M1–M5](https://github.com/Leoyyc1121/DevCheck/milestones)。当前可领取 [#11 · DEV-012](https://github.com/Leoyyc1121/DevCheck/issues/11)。先读 [M5 交接](../evidence/M4/acceptance.md#m5-交接)。

1. 仓库负责人进入 [Settings → Collaborators](https://github.com/Leoyyc1121/DevCheck/settings/access)，用 **Add people** 邀请组员。组员接受邀请后，可领取 Issue 和推送工作分支。
2. 组员打开 [可领取的 Issue](https://github.com/Leoyyc1121/DevCheck/issues?q=is%3Aissue%20is%3Aopen%20label%3Aready)，按自己的 `part1`–`part4` 标签筛选，在 **Assignees** 选自己，再从 `main` 创建 `feature/dev-xxx-short-name` 分支。
3. 完成后推送分支，向 `main` 开 PR。附实际测试证据并更新 [AI4SE 记录](decisions.md)，在 PR 正文写 `Closes #1` 等实际 GitHub Issue 编号。复核和所需验证通过后合并，GitHub 自动关闭对应 Issue。
4. 本阶段集成验收通过后，仓库负责人关闭该 Milestone，并把下一阶段的任务标签从 `waiting-for-milestone` 改为 `ready`。标签更新由阶段负责人执行。

## 如何完成一个工作包

AI在确认的规则与范围内连续完成：设计细化→实现→测试→修复→记录。内部步骤无需各建Issue。跨工作包不得擅自更改已冻结接口；发现漏项要补齐本阶段交付并重测，不能把它留给下一阶段补建。

每个 Issue 的 AI 对话只留一份 1–3 段摘要，相关阶段引用同一份记录。 [填写方法](decisions.md)

Issue独立检查通过后为VERIFIED；本Milestone内各包由阶段集成工作合并、接线、做真实端到端/回归/交付检查，再由人集中验收。阶段集成是Milestone关口的一部分，不另建一个依赖本阶段其他Issue的“收尾Issue”。

真实人工审阅/批准、密钥和环境授权、成员身份、英文口头展示与Canvas提交仍由成员完成，AI不能虚构记录。已确认范围内不为每个内部实施步骤重复请求授权。

状态：OPEN → READY（entryGate通过）→ IN_PROGRESS → IN_REVIEW → VERIFIED → DONE（本阶段被接受）。DEV-002 与 DEV-003 的 READY 由基础仓库可获取和可构建来确认。

阶段验收和下一阶段输入见本页 [Milestone 验收](#milestone-验收)。

## 从功能到最终验收

| 交付要求 | 从哪些 Issue 接起来 | 验收关口 |
| --- | --- | --- |
| JavaFX → Jakarta EE REST → PostgreSQL | 发布前基座提供契约，DEV-002 实现真实后端/存储，DEV-003 接桌面 | M1 基础读写与重启 |
| AC → 草稿 → 审核 → 运行 → 证据判定 | DEV-003 提供本地审核和执行，DEV-004 提供真实模型草稿与解释，DEV-005 用真实报告重算 | M2 真实端到端与三态反例 |
| Git 基准 → 工作区差异 → 可能影响 → 验证建议 | DEV-006 产生可追溯事实，DEV-007 生成并存储建议，DEV-008 接桌面展示 | M3 报告、来源、历史与异常 |
| 三项工程亮点 | DEV-009 全面测试，DEV-010 容器化，DEV-011 SE4AI 效果验收 | M4 同一发布版本和实测证据 |
| 五阶段 AI4SE 与英文提交 | 各 Issue 持续留证，DEV-011 审计，DEV-012 汇总、打包和复现 | M5 源码、报告、演示 PDF 与彩排 |

## Milestone 验收

AI 负责设计细化、实现、测试、修复和文档。四名成员负责方向确认、成果复核和答辩。

| 成员 | 人类责任范围 | 主负责工作包 | 答辩部分 |
| --- | --- | --- | --- |
| `part1` | 桌面与本地流程、M2 集成、异常体验、英文交付与演示整合 | DEV-003、DEV-008、DEV-012 | 创意、桌面审核与真实验收、手册与交付 |
| `part2` | 发布前基座、Jakarta EE/DB/作业平台、Git 事实、容器化 | DEV-002、DEV-006、DEV-010 | 多层架构、事务、Git 分析与容器实测 |
| `part3` | 真实LLM、草稿/解释/变更建议、效果与AI4SE审计 | DEV-004、DEV-007、DEV-011 | SE4AI正负例、效果数据、团队指导验证AI |
| `part4` | 确定性证据、全面测试/CI/回归 | DEV-005、DEV-009 | 判定证据、故障反例与全面测试 |

复核由 `part1` 交给 `part2`、`part2` 交给 `part3`、`part3` 交给 `part4`、`part4` 交给 `part1`。跨模块复核可请相关负责人参与。成员实际身份与截止日待填写。项目负责人承担发布前工作，实际领取人以 GitHub 的 Assignees 为准。

M1 验收记录保留当时的分工。自 M2 领取起，DEV-006 调整为 `part2` 实施、`part3` 复核。`part1` 复核 DEV-005 并负责 M2 集成，不另建收尾 Issue。

同阶段 Issue 可以独立开始并完成各自检查。阶段验收时合并候选版本，做真实集成与必要回归，由非作者复核并记录 commit、环境、命令、结果及证据路径。原计划 M4 和 M5 由四人共同确认。负责人只在 M4 决定以本人复核替代四人确认，M5 保留四人确认。下一阶段所需接口、替身、构建、样本和环境必须齐备，才可通过上一阶段验收。M1 至 M5 的产品验收在对应实现完成后记录。

每次阶段验收在 `evidence/Mn/acceptance.md` 记录实际候选 commit、已通过的 Issue/AC 与证据、集成命令和结果、复核决定，以及下一阶段各包所需输入的路径和可用性。Issue 的独立验证用各自的 `verification.md`。复核通过并能从该记录找到下一阶段的输入后，下一阶段才标记可以开工。


### M1

**后端平台与桌面本地能力**

工作包为 [DEV-002](#dev-002)、[DEV-003](#dev-003)。[候选版 82940ad 的验收记录](../evidence/M1/acceptance.md)包含集成命令、负责人决定和交接输入。负责人审阅两份技术复核文件后，确认由本人审阅作为 M1 放行决定。该安排仅适用于 M1。

真实端使用 WildFly 和独立 PostgreSQL。固定样例只检查桌面交互，显式启用的脚本处理器只检查作业和存储。

- [x] 用同一版接口完成映射更正、过期冲突、历史草稿恢复和摘要对照。核对本地运行起止时间及映射版本在报告中的回读。
- [x] 真实Jakarta EE REST→JPA→PostgreSQL项目/AC/快照CRUD、历史、作业SPI、短事务回滚/幂等检查通过。
- [x] JavaFX真实接入基础CRUD；路径/版本/审批/映射界面具备，固定草稿经界面模拟确认后运行真实 Maven 并采集当次 XML。
- [x] 真实AI/确定性验收/变更处理器尚缺时明确不可用；替身仅用于测试，不能在生产冒充完成。

下一阶段就绪条件

- [x] DEV-002 已提交可运行的后端独立集成入口、公开仓储/SPI 和真实 DB 证据。DEV-003 已提交完整验收桌面调用、本地 Runner、报告包及 demo。M2 模型包、证据包与 Git 包均能用这些输入启动各自的检查。
- [x] M2 Git 工作包已有本地边界、快照和 Git 入口。通过 [DeepSeek 官方接口的 HTTP 200 记录](../evidence/M1/acceptance.md#最终验证与放行决定)确认账号、会话密钥、网络和本次调用额度可用。

### M2

**真实验收闭环与Git事实**

工作包为 [DEV-004](#dev-004)、[DEV-005](#dev-005)、[DEV-006](#dev-006)。[候选版本 62a0f40 验收通过](../evidence/M2/acceptance.md)。负责人亲自完成桌面确认并审阅结果，授权本轮由本人替代原定的 part3 Git 复核与 part4 模型复核。

- [x] `part1` 组织同一候选版本验收。用可外发的单模块项目，从客户端授权、选 AC 与源码，到真实后端返回待审草稿。核对拒绝无副作用，再人工批准、确认映射、运行 Maven 和上传 XML。仅连接检查 200 不能过关。
- [x] 同一轮用 AC、映射版本、快照、测试摘要、runId、XML 和数据库对应证明三态。覆盖失败加缺项、重复 key、空映射、跳过、坏旧报告、编译失败、超时及运行中改动。解释不可用或声称假通过时仍能查到原判定。
- [x] 对照处理器已注册与显式缺失两种部署，分别检查草稿、运行、重启和历史。验证环境授权与会话授权互不串用，密钥不进入存储、日志、截图或 Maven。
- [x] `part2` 交付固定 SHA 至工作树的净变化、四层来源和一跳影响，本次由负责人复核。用临时仓库重建并核对跳过、抵消、删除与重命名。

下一阶段就绪条件

- [x] DEV-007 可直接使用真实 Git 请求、0.3 契约、模型授权、作业和历史存储。记录文件路径、样本摘要和可运行命令。
- [x] DEV-008 可用同一批事实和 HTTP 替身重放成功、空、降级及旧版历史。两包均能独立测试，才放行 M3。

### M3

**完整变更报告与产品体验**

工作包为 [DEV-007](#dev-007)、[DEV-008](#dev-008)。2026-12-14 通过 [M3 集成验收](../evidence/M3/acceptance.md)。候选 ebcd6d9 已冻结，真实模型返回两条有来源的建议。负责人审阅并替代本次两项复核，记录见[人工决定](../evidence/M3/acceptance.md#人工决定)。

- [x] 将 M2 样本接到真实 Git、模型、REST、数据库和 JavaFX。验证四层变化、空差异、非法分支、来源导航、历史与重启。拒绝越界引用，建议服务故障时仍能读到事实和原因。
- [x] 验证两个流程中的过期、取消、重试、超时和切换项目。旧请求晚到不覆盖新项目。最小窗口可操作，指定非默认服务时不启动第二套后端。
- [x] 冻结功能和前期 AI4SE 记录。`part3` 在 DEV-007 交付 10 题、独立预期、评分规则与 3 道重复题，原定 `part4` 的复核由负责人本次替代。将清单路径、提交与 SHA-256 写入阶段验收。后续缺陷修复须复测。

下一阶段就绪条件

- [x] DEV-009 已验证真实服务、数据库、CI 权限和图形环境，不依赖新 Compose 或模型评估报告。
- [x] DEV-010 已有可构建 WAR、迁移与就绪协议、地址选择和容器引擎。DEV-011 已有冻结题集、模型权限、预算与前三阶段证据。三项均齐备才放行 M4。

### M4

**三个亮点与发布候选**

工作包为 [DEV-009](#dev-009)、[DEV-010](#dev-010)、[DEV-011](#dev-011)。[集成验收与人工决定](../evidence/M4/acceptance.md)记录了候选 `aa75ae1`、修复与复测、28 条 AC 索引和交接输入。

- [x] H1 使用冻结的 10 题首答和 6 次追加实验。首答草稿编译至少 8/10、来源合法 10/10，负例中系统误接收假通过为 0。保留失败、波动、复核及预算消耗记录。
- [x] H2 在无真实模型密钥的 PR 中跑完整产品测试。core 和 ai 业务分支覆盖率分别至少 80%，必需测试无跳过、无缺报告。提交 28 条 AC 索引，未发生的交付与人工项注明负责人。
- [x] H3 在隔离的 Compose 环境构建和运行真实后端与数据库。证明宿主机 JavaFX 连到该实例，应用重建和数据库重启后原记录可读，数据库未就绪时服务不报 ready。
- [x] 负责人审阅同一候选，明确替代本次四人确认。新 Compose 上完成桌面、真实模型和持久化回归。修正 Git 归档提示后复测，服务端和模型输入不变。

下一阶段就绪条件

- [x] 前四阶段已关联 Issue 摘要、人工决定、检查路径、真实提交和补丁。交付阶段留待 M5 据实记录。
- [x] 冻结候选版本及其功能清单、真实截图、部署步骤、三亮点数据和限制。DEV-012 能独立完成英文材料、归档、演示和审计。

### M5

**英文交付与四人展示**

工作包为 [DEV-012](#dev-012)。[开工输入](../evidence/M4/acceptance.md#m5-交接)已就绪，以下交付项尚未验收。

- [ ] 英文报告依任务书七项顺序，幻灯片首页身份准确，两份 PDF 逐页复查。每个亮点均可从页码定位到实际演示、证据和限制。
- [ ] 五阶段各有真实提交和补丁，每个 Issue 仅一份 1–3 段摘要。逐项复核 28 条 AC 的结果，明确未验证项。受控交付版与公开脱敏版分开。
- [ ] 记录 ZIP 哈希和目录清单。源码与文档分目录，独立解压后按手册构建、部署并走通验收和变更两个流程。
- [ ] 四人确认实际英文彩排不超过 20 分钟，记录分工、技术问答、协作及问题解决。录屏和替身清晰标明。真实提交和答辩据实更新，Canvas 回执单独留存。

### M4 的亮点验收证据

- SE4AI 留存脱敏的真实模型请求和响应，现场或以可复现实录展示经人工审核后的真实测试和证据解释。测试非法 JSON、未知引用、越界路径、超时和假通过。固定 10 题中首次草稿编译至少 8 题、来源合法 10 题、系统接受的错误通过声明为 0。另选 3 题各重复 2 次。
- 全面测试覆盖 28 条 AC。用 `.\mvnw.cmd -B -ntp clean verify "-Pcoverage,integration"` 跑同一发布候选的单元、Fake、真实 REST/数据库、Maven/Git、桌面与回归检查，保存 Surefire/Failsafe 和 JaCoCo 结果。核心业务分支覆盖率各至少 80%，必需测试跳过数为 0，并用同一测试展示已知缺陷修复前失败、修复后通过。
- 容器化在无预建应用镜像的隔离环境运行 Compose，检查两个服务的就绪状态、宿主机 JavaFX 连接、REST 存取。保留数据卷重建应用并重启数据库，读回已有数据。保存镜像标识、部署日志与实际复现步骤。

80% 和 10 题是团队制定的验收指标。创建实际证据时再用 `evidence/M1/` 至 `evidence/M5/` 归档。


## DEV-002

**完成 Jakarta EE 数据平台、版本存储与作业框架**

- 状态：DONE（后端独立检查和跨模块技术测试通过，M1 已验收）
- 执行者：领取成员，可使用 AI 实施与验证
- 实施人：`part2`。复核人：`part3`。
- Milestone：M1
- entryGate：基础工程发布
- 前置工作：项目负责人发布 [基座](#发布与领取)。
- 同阶段Issue依赖：无
- AC：AC-03、AC-04、AC-17、AC-18、AC-19，定义见 [Issue 总表的验收条件](spec.md#逐条验收条件)
- 远程 Issue：[GitHub #1](https://github.com/Leoyyc1121/DevCheck/issues/1)。

### 接手清单

- [跨模块契约 0.2](design.md#跨模块契约-02)。在相同 AC revision 下修改映射必须附上读取时的 `mappingVersion`。校验空映射补录、过期编辑冲突、历史映射、项目草稿、片段归属、字段长度和数据库延迟恢复。验证报告保存早于模型解释，变更历史可还原当时的片段及 AC 版本。

- 开工输入。发布前基座的 DTO/SPI、OpenAPI、样例和 PostgreSQL 开发配置。DEV-002 启动并验证真实 PostgreSQL。
- 必须交付。`devcheck-server` WAR、`devcheck-it` 基础 PostgreSQL/REST 套件和可独立运行的环境启动入口。提供运行与报告等数据的公开仓储端口、作业状态机、路由与业务处理器注册机制。
- 验收证据。对照 基座 契约实测创建项目、存/改 AC、读取当前与历史版本、保存/读回快照和映射。验证重复键同请求、重复键不同请求、回滚、重启读回和未装处理器返回约定不可用响应。
- 完成后把命令、结果、对应 AC 与日志路径写到 `evidence/M1/DEV-002/verification.md`。阶段集成结果进该 Milestone 的验收记录，AI 摘要按本页「证据与AI4SE」维护。

### 开始时已经具备的输入

使用发布前基座的 Maven Wrapper、固定契约、数据设计与开发配置。数据库启动和真实联调属于本包，独立于 DEV-003。

开工时核对上列输入。基础工程、契约和测试替身随仓库交付。所需业务环境以本包范围和上一阶段验收为准。

### AI实施范围

devcheck-server/ 的共享资源/持久化/作业基础，deploy/db/ 实际迁移，devcheck-it/ 的后端集成测试与启动说明；不改桌面模块。AI可在本包内部按依赖顺序拆步骤并连续实施、检查和修复，不再为内部小步骤建Issue。修改前列出实际文件；保留已确认接口/行为/测试，不通过删除或弱化断言获取通过。

### 完成条件

- [x] 使用 `deploy/compose.dev.yaml` 或可访问的独立 PostgreSQL，记录启动、迁移和连通证据。
- [x] 真实部署Jakarta EE REST/CDI/JPA与PostgreSQL，打通项目、AC revision、不可变源码快照、测试草稿/执行/映射/验收报告/变更报告存储。
- [x] 所有历史记录绑定项目、快照、AC版本、runId/hash或baseline SHA；重启可恢复，不用最新内容覆盖历史。
- [x] 实现有界模型作业平台与固定SPI：幂等键、QUEUED/RUNNING/SUCCEEDED/FAILED/TIMEOUT、并发/期限和查询；处理器以基座脚本替身独立测试。
- [x] 项目、历史 AC、最新快照与映射可按契约查询和恢复。尚未实现处理器的路由返回约定的不可用响应，通用作业和仓储仍可独立检查。
- [x] 外部模型等待放事务外；结果与审计同短事务提交；异常时共同回滚，重复请求不产生两份结果。
- [x] 明确尚未实现的功能处理器为NOT_IMPLEMENTED；禁止在生产模式返回替身成功报告。
- [x] 提供真实REST/PostgreSQL集成测试、部署/健康检查、启动清理流程，供M2业务处理器与M4测试工作包直接复用。

### 独立检查方式

.\mvnw.cmd -pl devcheck-server -am test；.\mvnw.cmd -pl devcheck-it -am verify -Pintegration（后端测试组）；真实API写入/重启读回、冲突、幂等和回滚检查。

本包已独立执行后端测试与真实数据库集成检查。测试使用的脚本处理器及历次运行结果见 [DEV-002 验证记录](../evidence/M1/DEV-002/verification.md)。跨包桌面接线和真实业务处理器的测试分别在对应 Milestone 验收。

### 交付给后续阶段

M2的AI、证据工作包可各自注册处理器和复用仓储；不需要补建数据库、作业引擎、报告表或集成启动脚本。

### Milestone集成职责

将本包合并到阶段候选版本；按 [Milestone 验收条件](#milestone-验收) 做跨包接线和真实集成，保存同一版本证据。跨包接线/回归属于Milestone验收，不新增同阶段前置Issue；接口不一致需本阶段解决，不能留给下阶段开工时处理。

### 证据与AI4SE

有实际结果后，在 `evidence/M1/DEV-002/` 保存实际命令、环境/时间/退出码、原始输出、AC结果、独立检查与集成检查的区别、未验证项。在 [`DEV-002` 的摘要](decisions.md#issue-dev-002) 写一份 1–3 段的 AI 对话摘要，概括关键请求、产出、重要追问或修正、人工决定及验证。相关阶段引用同一份摘要，并关联真实 commit 和 git show 补丁。 [AI 文档要求与模板](decisions.md)

### 真实完成记录

- 当前交付以[跨模块契约 0.2](design.md#跨模块契约-02)为准。后续修复覆盖 19 个 HTTP 操作、共享摘要、V2 迁移和历史查询，见[最新验证](../evidence/M1/DEV-002/verification.md#6-跨模块契约-02)。
- part2 初次交付的改动：根 `pom.xml`（注册 `devcheck-server`、`devcheck-it` 模块与 `-Pintegration`）、`deploy/db/V1__init_schema.sql`（11 张领域表与 `schema_migrations`）、`devcheck-server/`（Jakarta EE 10 REST 17 个端点、严格 OpenAPI Schema 校验、11 个领域实体与公开仓储、有界异步作业协调器与短事务原子提交、公开处理器注册 SPI 及测试开关隔离的 `ScriptedTestHandlers`）、`devcheck-it/`（WildFly `35.0.1.Final` + PostgreSQL `16` 运行时引导与配置补丁器、`scripts/dev-env.sh` 独立启停脚本、`README.md` 及 `DevCheckPlatformIT` 全栈集成套件）；未改动 `devcheck-contracts/`、`deploy/compose.dev.yaml` 与桌面模块。
- 实际检查与结果：`JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B -ntp clean test` 退出码 `0`（Surefire `17` 通过：`devcheck-contracts` 3、`devcheck-server` 10、`devcheck-it` 4，失败 `0`、错误 `0`、跳过 `0`）；`DEV_CHECK_DB_PASSWORD=<REDACTED> JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B -ntp -pl devcheck-it -am verify -Pintegration` 退出码 `0`（Reactor Surefire `17` 通过，Failsafe `DevCheckPlatformIT` `7` 通过，失败 `0`、错误 `0`、跳过 `0`）；`./devcheck-it/scripts/dev-env.sh start|status|stop` 实测 `/api/health/live` 与 `/api/health/ready` 返回 `200 UP`（`mode: REAL`）。证据见 [DEV-002 验证记录](../evidence/M1/DEV-002/verification.md) 与 [脱敏测试摘要](../evidence/M1/DEV-002/test-and-it-summary.txt)。
- entryGate与输入检查：已核验通过。发布前基座（`84ecf72`）可构建，`devcheck-contracts` 的 DTO/SPI、`openapi.json`（17 个操作）、HTTP 样例及 `deploy/compose.dev.yaml`（PostgreSQL `16.16`）均完备可用，本包独立于 `DEV-003` 完成全部后端与数据库验证。
- PR #12 复核修复：项目负责人追加提交 `c1c16f7f6e8a97d60d9d8a5d9c9e19417a5cc28b`，处理 Maven reactor 启动、超时后处理器的实际并发上限、WildFly 进程身份和数据库认证。Windows 上的 19 项常规测试和 7 项真实集成测试全部通过。详情见 [复测记录](../evidence/M1/DEV-002/verification.md#5-pr-12-修复与独立复测) 和 [修复补丁](../evidence/M1/DEV-002/pr12-fixes.patch)。
- AC满足情况：`AC-03`、`AC-04`、`AC-17`、`AC-18`、`AC-19` 在 `DEV-002` 后端平台独立检查范围内均已实测通过（其中通用异步作业状态机、并发超时隔离、幂等键与短事务结果+审计共同回滚通过显式测试开关 `-Ddevcheck.test.handlers=enabled` 在真实 WildFly 35 + PostgreSQL 16 上验证；默认生产模式严格返回 `503 NOT_IMPLEMENTED`）。涉及 JavaFX 桌面端及 M2 真实模型/证据引擎的跨包闭环留待对应阶段集成验收。
- 真实 commit 和 PR：`part2` 的实现提交 `9f7bb33`、证据提交 `c6f6c00` 和发布记录提交 `012325d` 保留在 [PR #12](https://github.com/Leoyyc1121/DevCheck/pull/12) 的历史中。原实现见 [9f7bb33.patch](../evidence/M1/DEV-002/9f7bb33.patch)。
- 项目负责人已授权修复和合并 PR #12，读过[后端复核记录](../evidence/M1/DEV-002/verification.md#7-dev-002-合并后技术复核)，确认以负责人审阅作为本次人工决定。见 [M1 验收](../evidence/M1/acceptance.md)。
- 后续接入：真实草稿生成（`DEV-004`）、Surefire 确定性验收引擎（`DEV-005`）与变更建议处理器（`DEV-007`）按计划在 M2/M3 注册接入，接入前相关请求返回 `503 NOT_IMPLEMENTED`。

## DEV-003

**完成桌面验收工作流与本地受控执行能力**

- 状态：DONE（桌面独立检查和跨模块技术测试通过，M1 已验收）
- 执行者：领取成员，可使用 AI 实施与验证
- 实施人：`part1`。复核人：`part2`。
- Milestone：M1
- entryGate：基础工程发布
- 前置工作：项目负责人发布 [基座](#发布与领取)。
- 同阶段Issue依赖：无
- AC：AC-01、AC-02、AC-03、AC-04、AC-07、AC-08、AC-09、AC-10、AC-11、AC-18、AC-20，定义见 [Issue 总表的验收条件](spec.md#逐条验收条件)
- 远程 Issue：[GitHub #2](https://github.com/Leoyyc1121/DevCheck/issues/2)。

### 接手清单

- [跨模块契约 0.2](design.md#跨模块契约-02)。使用 `ContentHashes` 计算清单和报告摘要。恢复项目时读取 `/drafts` 和最新映射，修改映射须回传 `mappingVersion`，冲突时刷新后重新确认。每次运行冻结映射版本并发送 `startedAt`、`endedAt`。历史版本与当前版本不同或未知时提示过期。

- 开工输入。发布前基座的 OpenAPI、HTTP 替身、DTO/SPI 和 demo 用例设计。
- 必须交付。`devcheck-desktop`、`devcheck-local`、独立 `demo` 实例、完整验收界面、审核/映射、Runner 和新报告包。实现桌面客户端对所有 M2 验收接口的请求拼装和响应展示。
- 验收证据。用既有替身逐步操作启动草稿、拒绝、审核写入、确认映射、执行和上传。实际跑 demo 的 Maven，保存日志及报告。在相同 UI 下检验越界、过期批准、运行超时和状态展示。M1 关口改用真实后端验证基础 CRUD。
- 完成后把命令、结果、对应 AC 与日志路径写到 `evidence/M1/DEV-003/verification.md`。阶段集成结果进该 Milestone 的验收记录，AI 摘要按本页「证据与AI4SE」维护。

### 开始时已经具备的输入

基于发布前基座的固定 API 与 HTTP 替身独立开发，不依赖DEV-002实际服务完成。

开工时核对上列输入。基础工程、契约和测试替身随仓库交付。所需业务环境以本包范围和上一阶段验收为准。

### AI实施范围

devcheck-desktop/ 的项目/AC/草稿/映射/运行/验收界面与HTTP客户端；devcheck-local/ 的路径/审批/写入/Maven/报告收集；独立demo。AI可在本包内部按依赖顺序拆步骤并连续实施、检查和修复，不再为内部小步骤建Issue。修改前列出实际文件；保留已确认接口/行为/测试，不通过删除或弱化断言获取通过。

### 完成条件

- [x] JavaFX导入合法Maven项目，拒绝非法目录；AC编辑、选文件、上传清单、版本/过期提示、草稿预览、映射确认、批准/取消、执行与三态展示界面齐备。
- [x] 项目根/符号链接/排除项受控，不上传.git、target、.env等；明确源码/测试套件hash及前后核对。
- [x] 用已标注的固定测试草稿走通人工审核后写入的界面流程（自动化点击确认，人工实审待记录）；只写合法测试目录，覆盖需单独确认，过期批准与越界路径拒绝。
- [x] 实际运行Maven并采集当次原始XML、stdout/stderr、退出码与hash；超时终止进程树；不采纳模型命令，不复用旧报告。
- [x] AC到精确testcase key的映射有人工确认入口；后台请求不冻结JavaFX；错误/取消不继续启动新进程。
- [x] 本Issue可用契约替身完成桌面调用验证，不声称真实AI/判定已完成；生产环境未就绪功能明确不可用，M2关口再接真实处理器。
- [x] 实现本地Git仓库识别与基准SHA解析的接口边界；提供M2 Git引擎可直接调用的文件访问/快照/范围对象。

### 独立检查方式

.\mvnw.cmd -pl devcheck-desktop,devcheck-local -am test；独立demo真实Maven运行；契约替身驱动UI各状态与副作用检查。

上述检查已执行，记录见[独立验证](../evidence/M1/DEV-003/verification.md)。使用前阶段已交付替身的检查要注明；这些替身证明契约与错误处理，不代替Milestone的真实产品集成/效果验收。不得依赖本阶段另一个Issue的尚未产出内容才能完成本包的独立检查。

### 交付给后续阶段

M2已有完整调用界面、人工审核/映射、真实本地执行与报告上传入口；下一阶段只替换后端处理器，不再等待另一Issue补UI。

### Milestone集成职责

将本包合并到阶段候选版本；按 [Milestone 验收条件](#milestone-验收) 做跨包接线和真实集成，保存同一版本证据。跨包接线/回归属于Milestone验收，不新增同阶段前置Issue；接口不一致需本阶段解决，不能留给下阶段开工时处理。

### 证据与AI4SE

有实际结果后，在 `evidence/M1/DEV-003/` 保存实际命令、环境/时间/退出码、原始输出、AC结果、独立检查与集成检查的区别、未验证项。在 [`DEV-003` 的摘要](decisions.md#issue-dev-003) 写一份 1–3 段的 AI 对话摘要，概括关键请求、产出、重要追问或修正、人工决定及验证。相关阶段引用同一份摘要，并关联真实 commit 和 git show 补丁。 [AI 文档要求与模板](decisions.md)

### 真实完成记录

- 交付物见 [桌面端](../devcheck-desktop)、[本地模块](../devcheck-local)、[独立 demo](../demo)。固定草稿与 OpenAPI 样例使用同一份可编译测试，HTTP 字段与服务端行为保持不变。
- 开工前核对了发布前基座、已合并的 DEV-002、跨模块契约 0.2、Issue #2 及 11 项 AC。桌面端独立检查可使用固定样例。
- [实施提交 d8a42d3](https://github.com/Leoyyc1121/DevCheck/commit/d8a42d37771be17058a1936bacca6226a421b1b1) · [Git 补丁](../evidence/M1/DEV-003/d8a42d3.patch) · [测试与 AC 对照](../evidence/M1/DEV-003/verification.md) · [AI 摘要](decisions.md#issue-dev-003)。
- 14 项独立测试、2 项固定样例图形测试及 2 项真实后端检查均通过。demo 真实执行 Maven，XML 逐份核验 SHA-256。真实服务验证了项目、条件、快照、映射与冲突。未注册的两个处理器返回 HTTP 503。
- 已追加[通用启动入口](../README.md#一键启动真实工作台)。[后续验证](../evidence/M1/DEV-003/verification.md#追加验证-通用启动入口)记录 36 项常规测试和 Windows 自动连接结果，其他平台验收范围单列。
- 2026-12-13，负责人授权通过 [PR #13](https://github.com/Leoyyc1121/DevCheck/pull/13)。Codex 在 `b453b50` 复跑 36 项常规测试和 2 项图形测试，全部通过。见[复核范围与证据](../evidence/M1/DEV-003/verification.md#pr-13-技术复核)。
- 负责人已审阅技术复核记录。模型设置、Windows EXE 启动器与跨重启验证属于本轮追加工作，见 [M1 验收](../evidence/M1/acceptance.md)。真实模型和三态判定在 DEV-004、DEV-005 接入后验证。

## DEV-004

**完成真实模型接入、测试草稿与合规解释**

- 状态：VERIFIED（独立验证、负责人复核与 M2 集成已通过）
- 执行者：领取成员，可使用 AI 实施与验证
- 实施人：`part3`。复核人：`part4`。
- Milestone：M2
- entryGate：M1完整验收通过
- 前阶段工作包：[DEV-002](#dev-002)、[DEV-003](#dev-003)。即使这些包已合并，仍需entryGate真实集成和就绪检查通过。
- 同阶段Issue依赖：无
- AC：AC-05、AC-06、AC-07、AC-13、AC-18、AC-20，定义见 [Issue 总表的验收条件](spec.md#逐条验收条件)
- 远程 Issue：[GitHub #3](https://github.com/Leoyyc1121/DevCheck/issues/3)。

### 接手清单

- [跨模块契约 0.2](design.md#跨模块契约-02)。草稿引用限定在本次发送的片段中，写入前用 `ContentHashes.utf8` 重算草稿摘要。解释 Provider 仅在判定提交后执行，限定调用时长，校验模型返回的 AC、状态和证据引用，发生冲突或不可用时保留确定性文案。

- 开工输入。DEV-002 已提供作业、仓储及 SPI，DEV-003 已提供桌面和 Runner。M1 已核对 [DeepSeek 配置](../README.md#模型设置)，业务授权和真实草稿由本包实现。
- 必须交付。创建 `devcheck-ai`，交付草稿作业处理器和解释 Provider。草稿及其快照引用通过 job 查询返回，解释依据固定报告 DTO。
- 验收证据。用基座报告样例测试解释 Provider，保存实际模型返回的脱敏证据。验证草稿审核状态、非法 JSON、未知引用、错误通过声明及超时。可用固定报告独立检查，不需要 DEV-005 先完成。
- 完成后把命令、结果、对应 AC 与日志路径写到 `evidence/M2/DEV-004/verification.md`。阶段集成结果写入对应 Milestone 验收记录。

### 开始时已经具备的输入

M1通过；作业SPI/仓储、M1 桌面入口及本地执行已存在；证据解释输入使用基座固定的报告DTO，不依赖DEV-005。

开工时核对上列输入。基础工程、契约和测试替身随仓库交付。所需业务环境以本包范围和上一阶段验收为准。

### AI实施范围

在 `devcheck-ai` 实现模型客户端、草稿校验和解释。在 `devcheck-server` 适配 SPI，补齐 JavaFX 模型设置、启动器、请求授权、集成测试及模块注册。保留现有直连检查，不修改判定算法或 Git 引擎。

接口与边界见[模型授权](design.md#模型授权)、[处理器与回归](design.md#处理器与回归)。

在本包内按依赖顺序实现、测试和修复。修改前列出涉及的文件，保留已有接口、行为和断言。新增检查随本包交付，不另拆 Issue。

### 完成条件

以下勾选汇总本包的[分项证据](../evidence/M2/DEV-004/verification.md#合并后修正复核)。真实模型记录来自 `39e54a9`，本轮修正用本地模型替身、一键启动和合成凭据复测。同一候选版本的全流程见 [M2 集成](../evidence/M2/acceptance.md)。

- [x] 实现真实 HTTP ModelClient 和可脚本化 Fake。分开解析供应商响应与业务 JSON，按明确选择使用会话授权或后端环境配置，限制超时、并发和长度。
- [x] 单AC+选定源码片段生成JUnit 5测试草稿；严格校验字段、类型、枚举、AC/快照、路径和本次发送的sourceRefs；合法草稿仍REVIEW_REQUIRED。
- [x] 注册真实草稿处理器，保存脱敏请求和响应，验证同一幂等键重放不重复消耗额度。
- [x] 实现对固定AcceptanceReport的解释Provider：只说明给定确定性状态，状态/证据ID矛盾时拒绝并回退模板；用基座报告样例独立验证。
- [x] 覆盖普通文本/坏JSON/额外字段/缺字段/非法枚举/未知或未发送引用/提示注入/超时/假通过；不授予模型写入执行权限。
- [x] 用一键启动的可信本机服务，在桌面输入会话密钥，确认用途和上传清单后从真实后端取得 `REVIEW_REQUIRED` 草稿。关联 jobId、AC 版本、快照和草稿摘要。仅 `ModelProbe` 返回 200 不通过。
- [x] 另验后端环境配置。用测试标记检查未授权、换址、错误服务、超时、退出与并发隔离，确认不串用账户，数据库、日志、异常、作业和 Maven 环境均无密钥。
- [x] 补 `DraftFlowIT` 及草稿对应的 `DevCheckPlatformIT`、`WorkbenchIT` 分支。覆盖注册、显式缺失、重启、拒绝写入。固定 `EvidenceExplanation.Facts` 上同时验证有效解释与矛盾文案回退。

### 独立检查方式

以下为本包交付后的检查步骤，新增的入口和用例须由本包实现。命令从仓库根目录执行，记录环境、版本、退出码和实际执行数。

~~~powershell
.\mvnw.cmd -B -ntp -pl devcheck-ai,devcheck-server,devcheck-desktop -am test
.\mvnw.cmd -B -ntp -pl devcheck-it -am verify -Pintegration
.\Start-DevCheck.cmd
~~~

配置开发数据库。集成套件须实际执行 `DraftFlowIT`，本地 HTTP 替身检查异常。用本人授权的额度和可外发样例单独做一次真实草稿检查，拒绝后确认无文件变动。保存脱敏作业与解释对照，不等 DEV-005。

独立检查标明替身范围。阶段验收按同一候选版本接入真实组件并重测。

### 交付给后续阶段

DEV-007 可复用模型授权、真实和 Fake 客户端、输出校验及有界作业机制。

### Milestone集成职责

将本包合并到阶段候选版本；按 [Milestone 验收条件](#milestone-验收) 做跨包接线和真实集成，保存同一版本证据。跨包接线/回归属于Milestone验收，不新增同阶段前置Issue；接口不一致需本阶段解决，不能留给下阶段开工时处理。

### 证据与AI4SE

有实际结果后，在 `evidence/M2/DEV-004/` 保存实际命令、环境、时间、退出码、脱敏输出、AC 结果、替身范围与未验证项。在 [`DEV-004` 的摘要](decisions.md#issue-dev-004) 写一份 1–3 段的 AI 对话摘要，概括关键请求、产出、重要追问或修正、人工决定及验证。相关阶段引用同一份摘要，并关联真实 commit 和 git show 补丁。 [AI 文档要求与模板](decisions.md)

### 真实完成记录

- [实现 05998b6](../evidence/M2/DEV-004/05998b6.patch) 已接入模型客户端、单次授权、草稿与受限解释。M1 输入和交接已核对。
- [验证记录](../evidence/M2/DEV-004/verification.md) 记录了 50 项常规测试、9 项集成测试及独立图形回归。另用真实 DeepSeek 验证了两种授权的草稿生成和固定判定解释。
- [PR #15](https://github.com/Leoyyc1121/DevCheck/pull/15) 和[真实验证 PR #16](https://github.com/Leoyyc1121/DevCheck/pull/16) 已合并，Issue #3 已关闭。本轮采用负责人复核，见 [M2 决定](../evidence/M2/acceptance.md)。
- [修正 506d215](../evidence/M2/DEV-004/506d215.patch) 隔离构建凭据、解析草稿语法、限制整次解释时间并支持按 runId 恢复。Windows 复核通过 72 项常规测试、9 项后端集成测试和 3 项 JavaFX 回归，另验一键连接。

## DEV-005

**完成真实测试证据解析与确定性验收引擎**

- 状态：VERIFIED（PR #18 独立复核与 M2 集成已通过）
- 执行者：领取成员，可使用 AI 实施与验证
- 实施人：`part4`。复核人：`part1`。
- Milestone：M2
- entryGate：M1完整验收通过
- 前阶段工作包：[DEV-002](#dev-002)、[DEV-003](#dev-003)。即使这些包已合并，仍需entryGate真实集成和就绪检查通过。
- 同阶段Issue依赖：无
- AC：AC-04、AC-10、AC-11、AC-12、AC-13、AC-22，定义见 [Issue 总表的验收条件](spec.md#逐条验收条件)
- 远程 Issue：[GitHub #4](https://github.com/Leoyyc1121/DevCheck/issues/4)。

### 接手清单

- [跨模块契约 0.2](design.md#跨模块契约-02)。实现 `RunEvaluationHandler` 时仅做确定性判定。核对规范化清单、前后摘要、原始 XML 摘要、运行时间和每项映射版本。判定和审计先落库，解释由服务端在提交后调用。用模型失败和旧映射重放验证已有判定可查。

- 开工输入。DEV-002 的原始报告与映射仓储、REST 路由和扩展点，DEV-003 的独立 demo、run metadata 和真实报告，基座的解释接口与测试替身。
- 必须交付。创建 `devcheck-core`，交付 Surefire 解析与证据判定、本阶段验收处理器、运行及报告查询接线，以及版本/测试方法/证据追踪。
- 验收证据。实际用 demo 生成报告，逐项对照通过、断言失败、错误、跳过、缺映射、旧版本和运行中内容变化。确认模型不可用时 Java 仍返回确定性结果。
- 完成后把命令、结果、对应 AC 与日志路径写到 `evidence/M2/DEV-005/verification.md`。阶段集成结果写入对应 Milestone 验收记录。

### 开始时已经具备的输入

M1通过；真实Runner、报告存储、映射与桌面入口已存在；解释仅依赖基座 Provider接口，独立检查使用确定性替身，不依赖DEV-004。

开工时核对上列输入。基础工程、契约和测试替身随仓库交付。所需业务环境以本包范围和上一阶段验收为准。

### AI实施范围

在 `devcheck-core` 实现 Surefire 解析、映射和判定，在 `devcheck-server` 接入 `RunEvaluationHandler`、运行及报告查询。复用 `TestRunRepository` 的事务和解释流程，补 `fixtures/reports/`、模块注册和集成测试，不改模型模块。

接口与边界见[验收判定顺序](design.md#验收判定顺序)、[处理器与回归](design.md#处理器与回归)。

在本包内按依赖顺序实现、测试和修复。修改前列出涉及的文件，保留已有接口、行为和断言。新增检查随本包交付，不另拆 Issue。

### 完成条件

- [x] 安全解析当次Surefire XML，覆盖pass/failure/error/skipped；拒绝外部实体、过大/坏/空/残留报告。
- [x] 用人工确认的精确testcase集合映射AC；集合非空且完整运行、测试全部通过、源码/测试/AC版本匹配才为VERIFIED。
- [x] 按约定顺序区分无效运行、明确失败、证据不全和全部通过。旧快照不计为当前结论，历史保留原值和原因。
- [x] 实现原始报告上传后的服务端重算、持久化和报告查询。先提交确定性状态，再按固定接口给解释 Provider；缺失、超时或返回非法引用时提供确定性文案。保留相同 runId 的幂等结果，状态与证据不受模型回复影响。
- [x] 故障与修复demo由独立oracle确认：同一回归测试先失败后通过；针对单包的真实REST/DB/Runner检查可使用固定草稿及解释替身。
- [x] [M2 集成](../evidence/M2/acceptance.md#真实桌面验收)已验证真实 AI → 桌面 → Maven → 证据闭环及真实模型解释。
- [x] 用同一次真实运行给出 VERIFIED、FAILED、NEEDS_EVIDENCE 三种结果，逐条附原 XML、映射版本、精确 key、证据 ID 和原因。无关失败不能推翻已完整通过的 AC。
- [x] 表驱动复测明确失败加缺项、重复 key、只跳过、相似名称、参数化测试、过期 XML、摘要被改及未完成运行。可信失败加缺项判 FAILED，重复 key 本身不能证明成败。
- [x] 补 `EvidenceFlowIT` 及 `DevCheckPlatformIT`、`WorkbenchIT` 的 `/runs` 分支。查库验证同 runId 同内容重放只取原报告，冲突 409，回滚无半条证据，解释异常不改状态、不重复调用。

### 独立检查方式

以下为本包交付后的检查步骤，新增的入口和用例须由本包实现。命令从仓库根目录执行，记录环境、版本、退出码和实际执行数。

~~~powershell
.\mvnw.cmd -B -ntp -pl devcheck-core,devcheck-server -am test
.\mvnw.cmd -B -ntp -pl devcheck-it -am verify -Pintegration
~~~

使用真实 PostgreSQL 和 Runner，检查 `EvidenceFlowIT` 的执行数和退出码。用固定草稿及解释替身复现故障与修复，保存相同测试两次的 XML 和 REST/数据库对照表。

独立检查标明替身范围。阶段验收按同一候选版本接入真实组件并重测。

### 交付给后续阶段

M3/M4已能获得不可被模型覆盖的真实AC状态、证据与历史；M2关口必须去掉解释替身并接入真实Provider。

### Milestone集成职责

将本包合并到阶段候选版本；按 [Milestone 验收条件](#milestone-验收) 做跨包接线和真实集成，保存同一版本证据。跨包接线/回归属于Milestone验收，不新增同阶段前置Issue；接口不一致需本阶段解决，不能留给下阶段开工时处理。

### 证据与AI4SE

有实际结果后，在 `evidence/M2/DEV-005/` 保存实际命令、环境、时间、退出码、脱敏输出、AC 结果、替身范围与未验证项。在 [`DEV-005` 的摘要](decisions.md#issue-dev-005) 写一份 1–3 段的 AI 对话摘要，概括关键请求、产出、重要追问或修正、人工决定及验证。相关阶段引用同一份摘要，并关联真实 commit 和 git show 补丁。 [AI 文档要求与模板](decisions.md)

### 真实完成记录

- 实际改动：`part4` 新建 `devcheck-core`（Surefire 安全解析、确定性证据判定引擎）并在 `devcheck-server` 注册生产适配器；`devcheck-contracts` 追加 `DUPLICATE_KEY` 原因码；测试新增 `SurefireParserTest`、`EvidenceEngineTest`、`RunEvidenceFlowTest`、`EvidenceFlowIT`，改写既有 `/runs` 相关守卫与桌面分支。未改模型、仓储事务、幂等与解释调用流程。
- 实际检查与结果：2026-12-14 在 Linux、Temurin 21、WildFly 35.0.1.Final、PostgreSQL 16.2（独立实例）实测：`devcheck-core` 29 项、`devcheck-server` 23 项、contracts 11 项、local 17 项全部通过；`EvidenceFlowIT` 3 项通过（真实 Maven 三态判定、幂等重放/409、故障→修复先失败后通过）；`DevCheckPlatformIT` 8 项、`DraftFlowIT` 1 项回归通过。见 [独立验证记录](../evidence/M2/DEV-005/verification.md)、[脱敏输出摘要](../evidence/M2/DEV-005/checks.txt)和 [AI 摘要](decisions.md#issue-dev-005)。
- entryGate与输入检查：[M1 交接](../evidence/M1/acceptance.md#m2-交接)已通过（基线 `main` `9176128`），仓储、`RunEvaluationHandler`、`MavenRunner` 与真实 XML 样本均可用；本包不依赖 `DEV-004` 独立完成。
- AC满足情况：`AC-04`、`AC-10`、`AC-11`、`AC-12`、`AC-13`、`AC-22` 的 DEV-005 部分全部实测通过（详见验证记录判定用例对照表）；`AC-22` 的完整桌面闭环列入 M2/M3 关口。
- [PR #18](https://github.com/Leoyyc1121/DevCheck/pull/18) 保留组员[实现 2787fec](../evidence/M2/DEV-005/2787fec.patch)及两次证据提交，追加[修正 fcf105c](../evidence/M2/DEV-005/fcf105c.patch)。[Windows 复核与 XML 对照](../evidence/M2/DEV-005/verification.md#pr-18-修正复核)记录 117 项常规、12 项集成、3 项 JavaFX 测试通过。
- 项目负责人授权修正和合并。AI 协助的技术验证与成员本人复核分开记录。真实联调与放行见 [M2 验收](../evidence/M2/acceptance.md)。

## DEV-006

**完成 Git 工作区差异与可追溯影响事实引擎**

- 状态：VERIFIED（PR #14 独立复核与 M2 集成已通过）
- 执行者：领取成员，可使用 AI 实施与验证
- 实施人：`part2`。复核人：`part3`。
- Milestone：M2
- entryGate：M1完整验收通过
- 前阶段工作包：[DEV-002](#dev-002)、[DEV-003](#dev-003)。即使这些包已合并，仍需entryGate真实集成和就绪检查通过。
- 同阶段Issue依赖：无
- AC：AC-02、AC-14、AC-15、AC-16，定义见 [Issue 总表的验收条件](spec.md#逐条验收条件)
- 远程 Issue：[GitHub #5](https://github.com/Leoyyc1121/DevCheck/issues/5)。

### 接手清单

- [跨模块契约 0.2](design.md#跨模块契约-02)。用 `ContentHashes.manifest` 计算工作树范围内的文件清单摘要。输出唯一 `sourceId` 和可回放的 path、startLine、text，保证改动和影响的 `sourceRefs` 都能在同批 `sources` 中解析。

- 开工输入。DEV-003 的本地路径、Git 仓库识别与 SHA 解析，发布前基座的 ChangeSet/影响事实契约。
- 必须交付。在 `devcheck-local` 交付 Git 差异和一跳影响分析、稳定来源 ID 及可重建样本，在 `devcheck-contracts` 冻结 0.3 请求和响应。
- 验收证据。比较基准、HEAD、暂存区、工作树和允许范围内未跟踪文本，核对每类来源及净变化。验证取消或覆盖的改动、重命名、二进制、非法分支与空差异。独立检查只需构建 local 和 contracts。
- 完成后把命令、结果、对应 AC 与日志路径写到 `evidence/M2/DEV-006/verification.md`。阶段集成结果写入对应 Milestone 验收记录。

### 开始时已经具备的输入

M1通过；本地文件/快照/Git入口及0.2 变更请求及响应契约已具备，不依赖DEV-004或DEV-005。

开工时核对上列输入。基础工程、契约和测试替身随仓库交付。所需业务环境以本包范围和上一阶段验收为准。

### AI实施范围

在 `devcheck-local` 实现 `GitAnalyzer`、`DiffFacts`、`ImpactGraph` 和可重建的临时 Git 仓库。在 `devcheck-contracts` 交付 OpenAPI、HTTP 样例和兼容性检查，不修改桌面页、模型服务或后端生产 DTO。

接口与边界见[变更契约交接](design.md#变更契约交接)。

在本包内按依赖顺序实现、测试和修复。修改前列出涉及的文件，保留已有接口、行为和断言。新增检查随本包交付，不另拆 Issue。

### 完成条件

- [x] 选定本地分支解析并固定commit SHA，与当前工作区比较，包含基准后已提交、暂存、未暂存、未跟踪的文本变化。
- [x] 报告用基准到实际工作树的净变化显示当前状态，同时保留已提交、已暂存、未暂存、未跟踪来源。不同层的改动相互抵消时保留来源事实并标明当前无净变化，避免重复计为当前变化。
- [x] 覆盖新增/修改/删除/重命名；重命名不能识别时以删+增保全；二进制/超限/排除项记录跳过原因。
- [x] 构造Java包/类/import的一跳可能影响图，输出真实边来源/行或片段；配置文件仅作变化事实与有限建议线索。
- [x] 空差异、非法ref、根外路径、符号链接及历史SHA移动有明确结果；不宣称完整调用图或反射/动态配置的完整覆盖。
- [x] 核对旧版请求和响应仍可读取，旧数据缺少来源时明确标注无法定位。
- [x] 将每层变化与基准至工作树的净结果分开。构造已提交后被还原、暂存后被覆盖、重命名、删除、忽略项和链接样本，核对 `NO_NET_CHANGE`、`SKIPPED` 与 `skipReason`，敏感项不上传。
- [x] 交付 `fixtures/git/` 中的重建入口、独立预期清单和可回放请求。重复比较同一仓库时 ID、顺序和摘要稳定。删除能定位基准，影响边有真实依据，不能完整展示时说明原因。
- [x] 在 M2 冻结 0.3 样本及 `http-fixtures.json` 的成功、空、降级、旧版历史场景。校验 OpenAPI 兼容性、端到端引用和未知 ID 反例，供 DEV-007/008 同时使用。

### 独立检查方式

以下为本包交付后的检查步骤，新增的入口和用例须由本包实现。命令从仓库根目录执行，记录环境、版本、退出码和实际执行数。

~~~powershell
.\mvnw.cmd -B -ntp -pl devcheck-local,devcheck-contracts -am test
~~~

将临时仓库重建纳入 `GitFactsTest`，用 `ContractSmokeTest` 检查响应。无需先启动后端。保存 Git 逐层对照、预期与实际差异、样本路径及摘要。只运行 `git diff HEAD` 不足以验收。

独立检查标明替身范围。阶段验收按同一候选版本接入真实组件并重测。

### 交付给后续阶段

M3的变更建议后端与桌面报告页可同时使用真实差异引擎、固定来源ID和样本，不需要先等同阶段造出Git事实。

### Milestone集成职责

将本包合并到阶段候选版本；按 [Milestone 验收条件](#milestone-验收) 做跨包接线和真实集成，保存同一版本证据。跨包接线/回归属于Milestone验收，不新增同阶段前置Issue；接口不一致需本阶段解决，不能留给下阶段开工时处理。

### 证据与AI4SE

有实际结果后，在 `evidence/M2/DEV-006/` 保存实际命令、环境、时间、退出码、脱敏输出、AC 结果、替身范围与未验证项。在 [`DEV-006` 的摘要](decisions.md#issue-dev-006) 写一份 1–3 段的 AI 对话摘要，概括关键请求、产出、重要追问或修正、人工决定及验证。相关阶段引用同一份摘要，并关联真实 commit 和 git show 补丁。 [AI 文档要求与模板](decisions.md)

### 真实完成记录

- 实际改动：part2 交付 `devcheck-local` 中的 Git 四层差异、快照、来源与一跳分析，`devcheck-contracts` 中的 0.3 契约与 HTTP 替身，另有 `fixtures/git/` 和对应测试。PR 复核后补充换行比较、默认幂等键、旧版跳过数据兼容与四项回归。未改服务端或桌面生产类。
- 实际检查与结果：初次交付在 macOS 上通过 24 项独立测试及 55 项全仓测试。复核修正后，Windows 运行 `.\mvnw.cmd -B -ntp clean test` 退出码 0，含 contracts 11 项、local 17 项在内的全仓 59 项通过，无失败、错误或跳过。`GitFixtureBuilder --verify fixtures/git` 退出码 0。见 [PR 复核记录](../evidence/M2/DEV-006/verification.md#pr-14-修正复核)、[脱敏输出](../evidence/M2/DEV-006/git-facts-and-test-summary.txt)和 [AI 摘要](decisions.md#issue-dev-006)。
- entryGate与输入检查：[M1 交接](../evidence/M1/acceptance.md#m2-交接)已通过（基线 `main` `8cc851a`），`Workspace`、`GitBoundary`、`ContentHashes` 与 `0.2` 契约均完备可用，本包不依赖同阶段 `DEV-004`、`DEV-005` 独立完成验证。
- M3交接样本与摘要：[fixtures/git/README.md](../fixtures/git/README.md)（`59437882a6ae8386e3a386ef120240b332eb9422e8bf8aa81bde3ea757a579e2`）、[fixtures/git/expected-oracle.json](../fixtures/git/expected-oracle.json)（`caf4217de3f3c4e3d7afe92f0e07fa4b8623d8b2dd622a6780a52d18db4a85db`）、[fixtures/git/change-job-request.json](../fixtures/git/change-job-request.json)（`1f73b2227604a0c7957cbb15a1ad8fa6bd82905ad3486c6f38c1f3659bccc152`，`baselineCommitSha = aa6401324ab023dd5d74d8faa2da1712fc9806b0`，`workingTreeSnapshotId = 8515e6fdc4e687118f3aadd1ce4a79bb27722289a07b6e8591e70581c5423c9b`）、[fixtures/git/empty-change-job-request.json](../fixtures/git/empty-change-job-request.json)（`5bf18058f6c3fc660975649faba2501ab1cf168e0a52a12448e193ac4aec1fd0`，`workingTreeSnapshotId = 3bfeedaaa5a30913b0ccb8ccdd77fb94a3525e8d0eca7464b123e07d292e6699`）及 `http-fixtures.json` 冻结的 `success`/`empty`/`degraded`/`legacy`（含 `GET /jobs/{jobId}` 对应 `change*` 场景）均已就绪，供 `DEV-007` 与 `DEV-008` 直接调用。
- AC满足情况：`AC-02`、`AC-14`、`AC-15`、`AC-16` 在 `DEV-006` 本地 Git 四层差异引擎、1-hop Java 静态影响分析及 `0.3` 契约/替身范围内全部实测通过；服务端变更建议处理器与持久化（`DEV-007`）、JavaFX 变更报告界面与导航（`DEV-008`）按计划在 M3 接入验收。
- 真实commit/PR：[PR #14](https://github.com/Leoyyc1121/DevCheck/pull/14) 关联 #5，保留 part2 实现 `44b462f` 及证据 `02e03b2`，追加修正 `93fcd34`。见[原实现补丁](../evidence/M2/DEV-006/44b462f.patch)和[修正补丁](../evidence/M2/DEV-006/93fcd34.patch)。
- 人工复核与Milestone接受：项目负责人授权修正后合并。Codex 完成独立技术复核，未代记 part3 人工审核。后续阶段决定见 [M2 验收](../evidence/M2/acceptance.md)。
- 遗留问题：本次复现的三个缺陷已修正。DEV-007 的真实变更建议服务和 DEV-008 的桌面报告页仍由 M3 实施。

## DEV-007

**完成变更分析后端、来源约束与验证建议**

- 状态：DONE（[PR #19](https://github.com/Leoyyc1121/DevCheck/pull/19) 已合并，[M3 已验收](../evidence/M3/acceptance.md)）
- 执行者：`part3`（yuyu-yu-yu）
- 实施人：`part3`。复核人：`part4`。
- Milestone：M3
- entryGate：M2完整验收通过
- 前阶段工作包：[DEV-004](#dev-004)、[DEV-005](#dev-005)、[DEV-006](#dev-006)。[M2 交接与复现](../evidence/M2/acceptance.md#m3-交接)提供同一批 Git 请求、作业和历史响应。
- 同阶段Issue依赖：无
- AC：AC-04、AC-05、AC-06、AC-13、AC-14、AC-16、AC-17、AC-18、AC-20，定义见 [Issue 总表的验收条件](spec.md#逐条验收条件)
- 远程 Issue：[GitHub #6](https://github.com/Leoyyc1121/DevCheck/issues/6)。

### 接手清单

- [M2 交付的 0.3 样本及旧版兼容约定](design.md#变更契约交接)。读取 `ChangeJob.criteria` 指定的版本和 `ChangeJobHandler.Input.criteria()` 中对应的需求正文。建议只引用本次 `sources` 内的来源，历史报告按原始请求返回来源与 AC 引用。验证工作区和 AC 修改后仍能还原。

- 开工输入。DEV-006 的 0.3 请求/响应样本及来源 ID、DEV-004 的模型客户端与输出校验、DEV-002 的作业/持久化平台。
- 必须交付。实现变更作业和历史报告查询，生成带来源的解释/建议。原始差异和推断分栏，保存 SHA、工作区快照及实际引用。
- 验收证据。独立用 DEV-006 样本发起真实 REST 作业并查 PostgreSQL 历史，检查 unknown/source ID 拒绝、工作区改动后历史不变及模型超时。
- 完成后把命令、结果、对应 AC 与日志路径写到 `evidence/M3/DEV-007/verification.md`。阶段集成结果写入对应 Milestone 验收记录。

### 开始时已经具备的输入

M2通过；真实Git差异/影响事实、ModelClient、作业/历史存储与基座端点协议都存在，不依赖DEV-008。

开工时核对上列输入。基础工程、契约和测试替身随仓库交付。所需业务环境以本包范围和上一阶段验收为准。

### AI实施范围

在 `devcheck-ai` 实现建议生成和校验，在 `devcheck-server` 实现处理器、`ApiDtos` 适配、存储与历史查询。沿用 DEV-004 授权和 DEV-006 冻结样本，不改 Git 引擎或桌面页面。另负责 M3 评估集交接。

接口与边界见[变更契约交接](design.md#变更契约交接)、[模型授权](design.md#模型授权)、[处理器与回归](design.md#处理器与回归)。

在本包内按依赖顺序实现、测试和修复。修改前列出涉及的文件，保留已有接口、行为和断言。新增检查随本包交付，不另拆 Issue。

### 完成条件

- [x] 接收固定baseline SHA、工作区快照、diff事实、影响关系和AC，生成改动说明/可能影响/验证建议。
- [x] 只引用本次提供的change/impact/source IDs，未知或未发送ID拒绝；事实与推测分开，无证据不编造模块或已执行验证。
- [x] 建议不转为自动命令/写文件，保留模型信息与原始事实，任务有超时/并发/幂等边界。
- [x] 保存并查询不可变历史报告；客户端内容或分支变化后旧报告仍对应原SHA/快照。
- [x] 使用 DEV-006 样本和真实 HTTP 服务完成独立检查。替身覆盖有效建议及负例。真实冒烟仅调用 1 次，结果为 INVALID_SUGGESTION，验证了保留事实与空建议。
- [x] 按 0.3 逐条验证 `changeIds`、`possibleImpactIds`、`reason`、`suggestedChecks` 和 `sourceRefs`，拒绝跨请求引用。结构合法但语义无依据的建议须留给人复核。
- [x] 无净变化时不调模型。模型失效、非法响应或调用超时且作业仍有时限时保存原事实、空建议及原因。作业整体超时禁止晚写。服务重启后回查原 SHA、片段侧别、AC 版本和建议状态。
- [x] 补 `ChangeFlowIT` 及 `DevCheckPlatformIT` 的变更分支。part3 提交 `fixtures/ai-evaluation/manifest.json`，列明 10 题输入、独立预期、3 道重复题、评分规则和文件摘要。
- [x] [M3 集成验收](../evidence/M3/acceptance.md)取得两条有效真实建议，已核对来源和语义。负责人替代本次题集复核并确认冻结。

### 独立检查方式

以下为本包交付后的检查步骤，新增的入口和用例须由本包实现。命令从仓库根目录执行，记录环境、版本、退出码和实际执行数。

~~~powershell
.\mvnw.cmd -B -ntp -pl devcheck-ai,devcheck-server -am test
.\mvnw.cmd -B -ntp -pl devcheck-it -am verify -Pintegration
Get-FileHash fixtures/ai-evaluation/manifest.json -Algorithm SHA256
~~~

确认实际执行 `ChangeFlowIT`。用 DEV-006 的请求和真实 DB 分别测正常、越界和降级路径，另按授权完成真实建议冒烟。保留重启前后历史对比、评估集版本和复核记录，无需 DEV-008。

独立检查标明替身范围。阶段验收按同一候选版本接入真实组件并重测。

### 交付给后续阶段

M4已具备最终真实变更功能、来源验证与历史数据，效果评估与全量测试无需等业务实现。

### Milestone集成职责

将本包合并到阶段候选版本；按 [Milestone 验收条件](#milestone-验收) 做跨包接线和真实集成，保存同一版本证据。跨包接线/回归属于Milestone验收，不新增同阶段前置Issue；接口不一致需本阶段解决，不能留给下阶段开工时处理。

### 证据与AI4SE

有实际结果后，在 `evidence/M3/DEV-007/` 保存实际命令、环境、时间、退出码、脱敏输出、AC 结果、替身范围与未验证项。在 [`DEV-007` 的摘要](decisions.md#issue-dev-007) 写一份 1–3 段的 AI 对话摘要，概括关键请求、产出、重要追问或修正、人工决定及验证。相关阶段引用同一份摘要，并关联真实 commit 和 git show 补丁。 [AI 文档要求与模板](decisions.md)

### 真实完成记录

- M2 验收后从 `1519282` 开工。按 DEV-006 的固定请求接入服务端、授权、来源检查与历史存储。见[实现补丁](../evidence/M3/DEV-007/b1cb329.patch)和[PR #19](https://github.com/Leoyyc1121/DevCheck/pull/19)。
- [初版验证](../evidence/M3/DEV-007/verification.md)通过 114 项常规测试和 13 项集成测试。合入 DEV-008 后，[PR 复核](../evidence/M3/DEV-007/verification.md#pr-复核)修正来源错配与假结论，最终通过 119 项常规测试和 13 项集成测试。JavaFX 实测能从真实服务读取降级报告，也能定位本地模型替身给出的建议来源。
- 已交付 [10 题清单](../fixtures/ai-evaluation/manifest.json)和独立预期，38 组结果一致。冻结版本、摘要、授权和交接说明见 [M4 交接](../evidence/M3/acceptance.md#m4-交接)。

## DEV-008

**完成变更报告界面与全产品异常体验**

- 状态：DONE（PR #20 已合并，[M3 已验收](../evidence/M3/acceptance.md)）
- 执行者：领取成员，可使用 AI 实施与验证
- 实施人：`part1`。复核人：`part2`。
- Milestone：M3
- entryGate：M2完整验收通过
- 前阶段工作包：[DEV-004](#dev-004)、[DEV-005](#dev-005)、[DEV-006](#dev-006)。[M2 交接与复现](../evidence/M2/acceptance.md#m3-交接)提供同一批 Git 请求、作业和历史响应。
- 同阶段Issue依赖：无
- AC：AC-01、AC-04、AC-08、AC-12、AC-14、AC-16、AC-17、AC-18、AC-20、AC-22，定义见 [Issue 总表的验收条件](spec.md#逐条验收条件)
- 远程 Issue：[GitHub #7](https://github.com/Leoyyc1121/DevCheck/issues/7)。

### 接手清单

- [M2 交付的 0.3 样本及旧版兼容约定](design.md#变更契约交接)。提交变更分析时显式附带所选 `criteria` 的 acId 和 revision。历史页面根据返回的 `sources` 定位当时的路径、行号和文本，当前文件有变化时展示原始片段，旧数据缺失时明确标注。

- 开工输入。已有真实验收界面、DEV-006 的 Git 引擎及 0.3 契约替身与样例。
- 必须交付。交付 JavaFX 变更页、基准选择/历史、源码证据跳转和全部异常/过期提示。使用配置化后端地址，支持 M4 宿主机使用容器后端。
- 验收证据。真实 Git 差异接桌面，先以 DEV-006 的替身重放报告、空差异、不可用、超时及历史过期。到 M3 关口再连 DEV-007 的真实接口，保存操作步骤和真实截图。
- 完成后把命令、结果、对应 AC 与日志路径写到 `evidence/M3/DEV-008/verification.md`。阶段集成结果写入对应 Milestone 验收记录。

### 开始时已经具备的输入

M2通过；真实Git/影响引擎、已有验收闭环与基座变更REST契约齐备，建议/历史响应使用 DEV-006 的替身独立开发，不依赖DEV-007。

开工时核对上列输入。基础工程、契约和测试替身随仓库交付。所需业务环境以本包范围和上一阶段验收为准。

### AI实施范围

负责 `devcheck-desktop`、本地 Git 接线、HTTP 客户端和 `DevCheckLauncher` 的目标选择及 UI 验证。使用 DEV-006 提供的固定场景，保留 DEV-004 的授权边界，不改建议后端。

接口与边界见[变更契约交接](design.md#变更契约交接)、[启动与部署](design.md#启动与部署)。

在本包内按依赖顺序实现、测试和修复。修改前列出涉及的文件，保留已有接口、行为和断言。新增检查随本包交付，不另拆 Issue。

### 完成条件

下列勾选记录本包的[独立检查](../evidence/M3/DEV-008/verification.md)，真实联调及复核结论见 [M3 验收记录](../evidence/M3/acceptance.md)。

- [x] 实现分支选择、基准SHA、当前工作区快照、改动事实/可能影响/验证建议的分栏和文件/行/片段来源导航。
- [x] 历史报告明确版本与过期，展示推断局限、空差异、无证据、非法分支和跳过文件理由。
- [x] 打磨全部验收界面的断网、模型超时、后端错误、过期审批/证据、取消等状态；保持输入、不冻结UI、不误报完成。
- [x] 以契约替身独立检查建议/历史界面，以真实DEV-006引擎检查事实；功能生产模式只接真实服务，替身必须明确隔离。
- [x] 提供可重放的桌面检查步骤与实际截图；完整真实后端报告接线在M3关口统一验证。
- [x] 验收与变更共用项目、模式、版本、步骤导航和状态提示。最小窗口 980×650 下关键操作可达。覆盖加载、空结果、超时、重试、取消、降级、过期及无法定位。
- [x] 切换项目或服务后清除旧项目的草稿、审批、映射、报告和选择。模拟 A 请求晚于 B 返回，B 界面不得显示 A 的结果。同项目重试保留合法输入，过期审批不能继续写入。
- [x] EXE、脚本和手动启动使用相同的 `DEV_CHECK_BACKEND_URL` 规则。用非默认环回端口验证连接、模式错误和服务不可用，不额外启动后端。显式外部服务不接收桌面密钥。

### 独立检查方式

以下为本包交付后的检查步骤，新增的入口和用例须由本包实现。命令从仓库根目录执行，记录环境、版本、退出码和实际执行数。

~~~powershell
.\mvnw.cmd -B -ntp -pl devcheck-desktop -am test
.\mvnw.cmd -B -ntp -pl devcheck-desktop -am test "-Dtest=WorkbenchIT" "-Dsurefire.failIfNoSpecifiedTests=false"
~~~

在图形桌面运行，核对 `WorkbenchIT` 实际执行数。用真实 Git 和 0.3 响应重放成功、降级、旧报告及切项目乱序。截图同时显示目标和模式，标出替身。M3 关口再用真实后端复跑。

独立检查标明替身范围。阶段验收按同一候选版本接入真实组件并重测。

### 交付给后续阶段

M4测试和真实模型评估面对完整UI与业务流程；无需先补图形入口或错误状态。

### Milestone集成职责

将本包合并到阶段候选版本；按 [Milestone 验收条件](#milestone-验收) 做跨包接线和真实集成，保存同一版本证据。跨包接线/回归属于Milestone验收，不新增同阶段前置Issue；接口不一致需本阶段解决，不能留给下阶段开工时处理。

### 证据与AI4SE

有实际结果后，在 `evidence/M3/DEV-008/` 保存实际命令、环境、时间、退出码、脱敏输出、AC 结果、替身范围与未验证项。在 [`DEV-008` 的摘要](decisions.md#issue-dev-008) 写一份 1–3 段的 AI 对话摘要，概括关键请求、产出、重要追问或修正、人工决定及验证。相关阶段引用同一份摘要，并关联真实 commit 和 git show 补丁。 [AI 文档要求与模板](decisions.md)

### 真实完成记录

- 实际改动：在同一工作台接入 Git 基准比较、来源导航和变更报告。启动器支持已运行的环回后端，切换目标清理旧状态。
- 实际检查与结果：2026-12-14，PR 复核修正后常规 47 项、图形 6 项、启动器 6 项均通过。见[命令、输出、截图与限制](../evidence/M3/DEV-008/verification.md)。
- entryGate与输入检查：M2 已放行，核对主线 1519282 上的 DEV-004/005 验收流程、DEV-006 Git 引擎及 0.3 样本。
- AC满足情况：覆盖本包列出的十项 AC 的桌面职责。AC-17 真实持久化、AC-22 跨组件演示和真实模型场景均已在 M3 复测。
- 真实commit/PR：[e3c9cd6](https://github.com/Leoyyc1121/DevCheck/commit/e3c9cd6be80d59179ca7f42ed4b57d6e479a2612) · [补丁](../evidence/M3/DEV-008/e3c9cd6.patch) · [复核修正 af145c6](https://github.com/Leoyyc1121/DevCheck/commit/af145c6c129dbe3b5f63f28954d9f14f4c34371b) · [修正补丁](../evidence/M3/DEV-008/af145c6.patch) · [PR #20](https://github.com/Leoyyc1121/DevCheck/pull/20)
- 人工复核与 Milestone 接受：负责人审阅并替代本次复核，见 [M3 决定](../evidence/M3/acceptance.md#人工决定)。
- 遗留问题：已验证真实建议、历史重启和异常恢复。新容器部署归 DEV-010。

## DEV-009

**完成全面测试、覆盖率、CI 与发布候选回归**

- 状态：DONE，已通过独立检查、技术自审及 [M4 集成验收](../evidence/M4/acceptance.md)。见[证据](../evidence/M4/DEV-009/verification.md)。
- 执行者：领取成员，可使用 AI 实施与验证
- 实施人：`part4`。复核人：`part1`。
- Milestone：M4
- entryGate：M3完整验收通过
- 前阶段工作包：[DEV-007](#dev-007)、[DEV-008](#dev-008)。即使这些包已合并，仍需entryGate真实集成和就绪检查通过。
- 同阶段Issue依赖：无
- AC：AC-19、AC-21、AC-22，定义见 [Issue 总表的验收条件](spec.md#逐条验收条件)
- 远程 Issue：[GitHub #8](https://github.com/Leoyyc1121/DevCheck/issues/8)。

### 接手清单

- 开工输入。M3 已集成的全部业务、DEV-002 的独立真实服务器/数据库启动入口、前阶段运行日志与 CI 执行环境。
- 必须交付。交付逐 AC 的测试证据索引和全量可重复测试入口，保存 Surefire、Failsafe、JaCoCo 和 CI 证据。支持本包独立环境和 M4 集成后的 Compose 环境。
- 验收证据。在既有真实环境验证单元、替身、REST/数据库、Maven/Git、桌面回归，保留已知故障修复前后的对比。coverage/integration 两个 profile 和 AC 证据索引须实际有效。
- 完成后把命令、结果、对应 AC 与日志路径写到 `evidence/M4/DEV-009/verification.md`。阶段集成结果写入对应 Milestone 验收记录。

### 开始时已经具备的输入

M3通过；完整业务和M1独立后端/DB集成启动环境已可用，不依赖DEV-010的新Compose产物或DEV-011的模型评估结果。

开工时核对上列输入。基础工程、契约和测试替身随仓库交付。所需业务环境以本包范围和上一阶段验收为准。

### AI实施范围

维护各模块的产品测试、`devcheck-it`、JaCoCo、Maven profile、`.github/workflows/` 和 M4 测试证据。产品测试与被测样例分开计数，按缺陷归属修复。

接口与边界见[处理器与回归](design.md#处理器与回归)。

在本包内按依赖顺序实现、测试和修复。修改前列出涉及的文件，保留已有接口、行为和断言。新增检查随本包交付，不另拆 Issue。

### 完成条件

- [x] 完成单元/Fake/边界、真实REST+PostgreSQL、真实Maven/Git、JavaFX端到端与回归，分清产品测试和被测demo测试。
- [x] devcheck-core 和 devcheck-ai 业务分支覆盖率分别达到 80%；所有必需测试实际运行且skipped=0，保存Surefire/Failsafe/JaCoCo。
- [x] 验收索引对照 28 条 AC，给出负责的 Issue、实际用例或人工检查、结果和证据路径。使用 Git 事实与影响逻辑的本地模块也必须执行覆盖其关键分支与反例的测试。
- [x] 关键误判、路径、副作用、快照冲突、事务回滚、幂等、超时与模型负例全覆盖；已知故障应失败、修复后同一检查通过。
- [x] PR CI用Fake且无密钥，真实DB/REST检查实际运行；保存运行输出和CI证据，仅计测试支持，不冒充CI/CD额外亮点。
- [x] 用M1现有真实环境独立完成本包回归；新Compose部署的复测属于M4关口，不能让DEV-010成为本包前置。
- [x] 将缺陷按所属模块反馈/修复，保留复现输入与未验证风险；候选commit集成后关口统一重跑以避免旧版本证据。
- [x] PR 在无供应商密钥的环境只替换模型 HTTP，真实运行处理器、PostgreSQL、REST、Maven、Git 和 JavaFX，Linux 使用 Xvfb。另行授权的模型评估独立执行，CI 不接触该凭据。
- [x] CI 自动检查必需套件名单、用例数、跳过数和两个模块各自的 BRANCH 比率。零用例、缺报告、必需跳过或任一模块低于 80% 都应失败。列出覆盖范围和每条例外理由，上传脱敏报告。
- [x] 提供 AC-01 至 AC-28 索引，逐行给出用例或人工步骤、结果、版本和路径。尚待评估、集成或人工交付的项写待核验并标负责人，M4、M5 各自补实。

### 独立检查方式

以下为本包交付后的检查步骤，新增的入口和用例须由本包实现。命令从仓库根目录执行，记录环境、版本、退出码和实际执行数。

~~~powershell
.\mvnw.cmd -B -ntp clean verify "-Pcoverage,integration"
~~~

补齐 `coverage` 和 CI 入口。Linux 图形任务用 `xvfb-run -a ./mvnw -B -ntp clean verify -Pcoverage,integration`。核对 Surefire、Failsafe 和两份 JaCoCo XML，留存一次缺陷修复前后和一次门槛失败的证据。独立检查使用 M1 环境。

独立检查标明替身范围。阶段验收按同一候选版本接入真实组件并重测。

### 交付给后续阶段

M5直接拿到完整测试证据和候选版本，不再等待测试体系建设；三亮点总复核由M4关口统一完成。

### Milestone集成职责

将本包合并到阶段候选版本；按 [Milestone 验收条件](#milestone-验收) 做跨包接线和真实集成，保存同一版本证据。跨包接线/回归属于Milestone验收，不新增同阶段前置Issue；接口不一致需本阶段解决，不能留给下阶段开工时处理。

### 证据与AI4SE

有实际结果后，在 `evidence/M4/DEV-009/` 保存实际命令、环境、时间、退出码、脱敏输出、AC 结果、替身范围与未验证项。在 [`DEV-009` 的摘要](decisions.md#issue-dev-009) 写一份 1–3 段的 AI 对话摘要，概括关键请求、产出、重要追问或修正、人工决定及验证。相关阶段引用同一份摘要，并关联真实 commit 和 git show 补丁。 [AI 文档要求与模板](decisions.md)

### 真实完成记录

- 实际改动：加入 coverage 和 integration、回环模型与真实桌面流程、CI、门槛和 28 条 AC 索引。
- 实际检查与结果：Windows 和 Linux 各 161 项，零跳过。Linux core 84.18%、ai 82.10%。 [检查方式及证据](../evidence/M4/DEV-009/verification.md)
- entryGate与输入检查：已核对 [M3 放行和冻结输入](../evidence/M3/acceptance.md#m4-交接)，按工作包独立检查。
- AC满足情况：AC-19、21、22 独立通过。
- 真实commit/PR：[e80b618](https://github.com/Leoyyc1121/DevCheck/commit/e80b618)、[PR #21](https://github.com/Leoyyc1121/DevCheck/pull/21)。
- 人工复核与Milestone接受：负责人要求 Codex 实施、自审并合并。负责人审阅 [M4 集成结果](../evidence/M4/acceptance.md#人工决定)并替代本次四人确认，未代签原分工成员。
- 遗留问题：修复变更历史提示后 162 项全过，独立包保留原 161 项基线。M5 需从最终 ZIP 复现。

## DEV-010

**完成后端与数据库容器化及隔离复现**

- 状态：DONE，已通过独立检查、技术自审及 [M4 集成验收](../evidence/M4/acceptance.md)。见[证据](../evidence/M4/DEV-010/verification.md)。
- 执行者：领取成员，可使用 AI 实施与验证
- 实施人：`part2`。复核人：`part3`。
- Milestone：M4
- entryGate：M3完整验收通过
- 前阶段工作包：[DEV-007](#dev-007)、[DEV-008](#dev-008)。即使这些包已合并，仍需entryGate真实集成和就绪检查通过。
- 同阶段Issue依赖：无
- AC：AC-20、AC-24、AC-25，定义见 [Issue 总表的验收条件](spec.md#逐条验收条件)
- 远程 Issue：[GitHub #9](https://github.com/Leoyyc1121/DevCheck/issues/9)。

### 接手清单

- 开工输入。M3 已通过的 WAR、迁移和健康端点、JavaFX 连接配置、Docker/Compose 环境。
- 必须交付。交付 Dockerfile、Compose、环境变量文档、命名数据卷、就绪检查和自己可运行的部署验证方式。
- 验收证据。在无预建应用镜像的隔离环境构建，记录实际 app/db 就绪、JavaFX 连通、写入/读回、重建应用和重启数据库后持久化。验证外部端口与密钥配置。
- 完成后把命令、结果、对应 AC 与日志路径写到 `evidence/M4/DEV-010/verification.md`。阶段集成结果写入对应 Milestone 验收记录。

### 开始时已经具备的输入

M3通过；真实WAR/DB/部署协议、完整产品与容器引擎已就绪，不依赖DEV-009的CI/覆盖率产物或DEV-011结果。

开工时核对上列输入。基础工程、契约和测试替身随仓库交付。所需业务环境以本包范围和上一阶段验收为准。

### AI实施范围

负责 `deploy/Dockerfile`、`deploy/compose.yaml`、`.env.example`、迁移、健康检查及可单独运行的部署验证。复用 DEV-008 的后端选择，不修改覆盖率或评估体系。

接口与边界见[启动与部署](design.md#启动与部署)、[模型授权](design.md#模型授权)。

在本包内按依赖顺序实现、测试和修复。修改前列出涉及的文件，保留已有接口、行为和断言。新增检查随本包交付，不另拆 Issue。

### 完成条件

- [x] Compose真实构建部署Jakarta EE服务与PostgreSQL，包含独立网络、命名卷、readiness、可重复迁移及环境配置。
- [x] 宿主机JavaFX连接容器后端；明确区分无密钥的模型替身与真实模型。真实模型使用服务端环境配置，镜像与 Git 无凭据。
- [x] 隔离环境无预建应用镜像/应用数据，按文档一条Compose构建启动后实际写入/读回。
- [x] 写入项目/AC/报告后重建应用、重启DB但保留卷，数据仍可查询；DB未ready时服务不报告ready。
- [x] 保存镜像标识、compose ps、日志、真实API与JavaFX连接结果；本包自带部署smoke，不等待DEV-009新测试。
- [x] 使用独立 Compose 项目、网络和命名卷，数据库不发布到宿主。HTTP 默认 `127.0.0.1:18081`，支持改端口。与本机 8080 并存时，用新建的唯一项目和读回 ID 证明连到了容器。
- [x] 记录 EXE 或脚本实际连接目标、镜像标识及就绪状态。容器未就绪时显示可重试错误。退出客户端不停止外部容器。无真实密钥的模型替身必须显式标记，数据库和应用始终真实。
- [x] `.env.example` 仅含示例名和非敏感默认项。只用 `config --quiet` 校验。对脱敏日志、镜像层、构建上下文和可提交文件检查凭据残留。

### 独立检查方式

以下为本包交付后的检查步骤，新增的入口和用例须由本包实现。命令从仓库根目录执行，记录环境、版本、退出码和实际执行数。

~~~powershell
docker compose -p devcheck-m4 -f deploy/compose.yaml config --quiet
docker compose -p devcheck-m4 -f deploy/compose.yaml up --build -d --wait
docker compose -p devcheck-m4 -f deploy/compose.yaml ps
$env:DEV_CHECK_BACKEND_URL = 'http://127.0.0.1:18081'
.\Start-DevCheck.cmd
~~~

在全新隔离环境按样例配置。在独立终端写入后，用相同 Compose 前缀依次执行 `up -d --force-recreate --wait app` 和 `restart db`，等 ready 恢复后比对原 ID、报告与卷。保留卷和其他项目，记录真实读回。服务名约定为 `app`、`db`。

独立检查标明替身范围。阶段验收按同一候选版本接入真实组件并重测。

### 交付给后续阶段

M5可直接按已验证部署步骤制作英文手册和解压复现，不再等待Docker/Compose配置。

### Milestone集成职责

将本包合并到阶段候选版本；按 [Milestone 验收条件](#milestone-验收) 做跨包接线和真实集成，保存同一版本证据。跨包接线/回归属于Milestone验收，不新增同阶段前置Issue；接口不一致需本阶段解决，不能留给下阶段开工时处理。

### 证据与AI4SE

有实际结果后，在 `evidence/M4/DEV-010/` 保存实际命令、环境、时间、退出码、脱敏输出、AC 结果、替身范围与未验证项。在 [`DEV-010` 的摘要](decisions.md#issue-dev-010) 写一份 1–3 段的 AI 对话摘要，概括关键请求、产出、重要追问或修正、人工决定及验证。相关阶段引用同一份摘要，并关联真实 commit 和 git show 补丁。 [AI 文档要求与模板](decisions.md)

### 真实完成记录

- 实际改动：加入多阶段构建、Compose、配置样例、API 和 JavaFX 部署核对工具。
- 实际检查与结果：隔离构建、4 次完整读回、停库 503、宿主桌面和部署内容检查通过。 [检查方式及证据](../evidence/M4/DEV-010/verification.md)
- entryGate与输入检查：已核对 [M3 放行和冻结输入](../evidence/M3/acceptance.md#m4-交接)，按工作包独立检查。
- AC满足情况：AC-20 部署范围和 AC-24、25 独立通过。
- 真实commit/PR：[11a7fa7](https://github.com/Leoyyc1121/DevCheck/commit/11a7fa7)、[PR #22](https://github.com/Leoyyc1121/DevCheck/pull/22)。
- 人工复核与Milestone接受：负责人要求 Codex 实施、自审并合并。负责人审阅 [M4 集成结果](../evidence/M4/acceptance.md#人工决定)并替代本次四人确认，未代签原分工成员。
- 遗留问题：集成实测覆盖一次容器真实模型请求、重建和重启恢复。M5 在独立目录复现，勿复用本次密钥或授权。

## DEV-011

**完成真实模型质量评估与阶段 AI4SE 审计**

- 状态：DONE，已通过独立检查、技术自审及 [M4 集成验收](../evidence/M4/acceptance.md)。见[证据](../evidence/M4/DEV-011/verification.md)。
- 执行者：领取成员，可使用 AI 实施与验证
- 实施人：`part3`。复核人：`part4`。
- Milestone：M4
- entryGate：M3完整验收通过
- 前阶段工作包：[DEV-007](#dev-007)、[DEV-008](#dev-008)。即使这些包已合并，仍需entryGate真实集成和就绪检查通过。
- 同阶段Issue依赖：无
- AC：AC-05、AC-06、AC-20、AC-23、AC-27，定义见 [Issue 总表的验收条件](spec.md#逐条验收条件)
- 远程 Issue：[GitHub #10](https://github.com/Leoyyc1121/DevCheck/issues/10)。

### 接手清单

- 开工输入。M3 已通过的运行时产品、评估集与独立预期、真实模型环境和已产生的 AI4SE 记录。
- 必须交付。记录真实模型固定题集的每例输入编号、脱敏输出、运行/编译结果、期望对比和重复实验，以及前四阶段已产生的 AI4SE 记录审计。
- 验收证据。定量核对 10 题首答及 6 次追加实验，保留版本/模型与原始证据。对前四阶段逐项核对真实交流、人工决定、实际成果与 Git 变更，M4 集成时补齐该阶段最终验证证据。
- 完成后把命令、结果、对应 AC 与日志路径写到 `evidence/M4/DEV-011/verification.md`。阶段集成结果写入对应 Milestone 验收记录。

### 开始时已经具备的输入

[M3 已通过](../evidence/M3/acceptance.md#m4-交接)。依照 ebcd6d9 的 dev007-v1 冻结题集执行，预算上限为人民币 5 元、最多 16 次。真实评测必须另行授权，两项上限以先到者为准。不依赖 DEV-009 或 DEV-010 的新输出。

开工时核对上列输入。基础工程、契约和测试替身随仓库交付。所需业务环境以本包范围和上一阶段验收为准。

### AI实施范围

使用 M3 冻结的 `fixtures/ai-evaluation/`，交付评估入口、脱敏结果与评分表。核对 `docs/decisions.md` 和已引用的补丁，不改容器或覆盖率体系。

在本包内按依赖顺序实现、测试和修复。修改前列出涉及的文件，保留已有接口、行为和断言。新增检查随本包交付，不另拆 Issue。

### 完成条件

- [x] 真实模型10个固定场景记录脱敏原始响应、模型/参数/时间、初次编译与人工语义评价；初次草稿编译≥8/10、来源合法10/10、系统接受的错误通过声明=0。
- [x] 选3题各追加2次观察波动；提示注入、未知来源、非法JSON、假通过、超时均验证，Fake不替代真实质量结果。
- [x] 如果效果未达标，保留原结果、一次改一个关键因素并重测；保留未验证限制与人工修改。
- [x] 核对需求、设计与计划、实现、测试审查四阶段引用的 Issue 摘要。每个 Issue 仅保留 1–3 段，包含关键交流、人工决定与验证。每阶段关联实际输出、检查路径和至少一个真实相关 commit。
- [x] 导出引用commit的git show补丁并脱敏；交付阶段只建真实记录框架，M5完成后再补齐，绝不提前伪造交付验收。
- [x] 记录截至本包检查点的证据，DEV-009/010后续输出由M4关口归档时补录，不作为本包开工前置。
- [x] 核对题集和预期的 SHA-256、模型 ID、参数、提示模板版本与预算上限。先离线校验，真实调用需另行授权。10 次首答和 3 题各 2 次追加共 16 次计划实验，逐次编号，失败和重试均保留。
- [x] 主指标只计前 10 份未人工修改的首答。缺答或无效答不计成功，不能用重试替换。按题独立标注编译、来源、断言是否覆盖预期、是否能发现指定缺陷及人工修改理由。重复结果单列波动。
- [x] 将错误通过声明的输入数、拒绝数及实际误接收数分别列出，有注入负例才能判定零误接收。真实与 Fake 结果分别统计。检查历史补丁和材料脱敏，注明待补的 M4 集成及 M5 人工项。

### 独立检查方式

以下为本包交付后的检查步骤，新增的入口和用例须由本包实现。命令从仓库根目录执行，记录环境、版本、退出码和实际执行数。

~~~powershell
Get-FileHash fixtures/ai-evaluation/manifest.json -Algorithm SHA256
.\mvnw.cmd -B -ntp -pl devcheck-it -am verify -Pai-evaluation "-Ddc.eval.mode=offline"
~~~

本包新增 `ai-evaluation` 入口。离线模式校验清单、统计逻辑及负例，禁止出网调用模型。核准额度和题目后将模式改为 `real`，按上限停止并报告未完成项。留存逐题表、总表、人工复核和脱敏原始材料。

独立检查标明替身范围。阶段验收按同一候选版本接入真实组件并重测。

### 交付给后续阶段

M5已有真实效果、缺陷/局限、前四阶段AI4SE与所有报告输入；无需临时补造历史对话或模型结果。

### Milestone集成职责

将本包合并到阶段候选版本；按 [Milestone 验收条件](#milestone-验收) 做跨包接线和真实集成，保存同一版本证据。跨包接线/回归属于Milestone验收，不新增同阶段前置Issue；接口不一致需本阶段解决，不能留给下阶段开工时处理。

### 证据与AI4SE

有实际结果后，在 `evidence/M4/DEV-011/` 保存实际命令、环境、时间、退出码、脱敏输出、AC 结果、替身范围与未验证项。在 [`DEV-011` 的摘要](decisions.md#issue-dev-011) 写一份 1–3 段的 AI 对话摘要，概括关键请求、产出、重要追问或修正、人工决定及验证。相关阶段引用同一份摘要，并关联真实 commit 和 git show 补丁。 [AI 文档要求与模板](decisions.md)

### 真实完成记录

- 实际改动：固定题集校验、双预算真实请求、首答回放和独立编译、前四阶段补丁审计。
- 实际检查与结果：首答编译 10/10、来源 10/10，错误通过声明 3 拒绝、0 接收。16 次用量上界估算 0.063644 元。 [检查方式及证据](../evidence/M4/DEV-011/verification.md)
- entryGate与输入检查：已核对 [M3 放行和冻结输入](../evidence/M3/acceptance.md#m4-交接)，按工作包独立检查。
- AC满足情况：AC-05、06、20、23 本包通过，AC-27 前四阶段已核对。
- 真实commit/PR：[69f7113](https://github.com/Leoyyc1121/DevCheck/commit/69f7113)、[PR #23](https://github.com/Leoyyc1121/DevCheck/pull/23)。
- 人工复核与Milestone接受：负责人要求 Codex 实施、自审并合并。负责人审阅 [M4 集成结果](../evidence/M4/acceptance.md#人工决定)并替代本次四人确认，未代签原分工成员。
- 遗留问题：Q02 三次均漏测整数上限，保留原答和未覆盖边界。M5 待补交付阶段证据。

## DEV-012

**完成英文交付、五阶段证据与四人演示**

- 状态：演示与复核材料准备中，英文文档、最终打包与完整交付尚未验收。
- 执行者：领取成员，可使用 AI 实施与验证
- 实施人：`part1`。复核人：`part2`。
- Milestone：M5
- entryGate：M4完整验收通过
- 前阶段工作包：[DEV-009](#dev-009)、[DEV-010](#dev-010)、[DEV-011](#dev-011)。即使这些包已合并，仍需entryGate真实集成和就绪检查通过。
- 同阶段Issue依赖：无
- AC：AC-23、AC-24、AC-25、AC-26、AC-27、AC-28，定义见 [Issue 总表的验收条件](spec.md#逐条验收条件)
- 远程 Issue：[GitHub #11](https://github.com/Leoyyc1121/DevCheck/issues/11)。

### 接手清单

- 演示版本。M4 验收与旧视频记录当时的界面。若采用[交互调整](design.md#桌面交互与证据复核)，请用同一版本重新录制输入自然语言、并发生成、图形勾选、实际失败原因及不依赖验收条件的 Git 功能与架构分析，核对英文手册、报告和幻灯片中的按钮与截图。
- 开工输入。M4 同一发布候选、三项亮点的真实证据、已实现功能与部署步骤、前四阶段 AI4SE 记录。
- 必须交付。英文报告 PDF、英文幻灯片 PDF、源码及证据、可复现 ZIP、提交和展示所需材料。按 AI 流程完成交付阶段记录。
- 验收证据。对照 Assignment B 逐项审查七项报告、首页身份和 ZIP 布局，独立解压复现，记录真实英文彩排、四人复核与实际提交状态。
- 完成后把命令、结果、对应 AC 与日志路径写到 `evidence/M5/DEV-012/verification.md`。阶段集成结果写入对应 Milestone 验收记录。

### 开始时已经具备的输入

M4通过；同一发布候选代码、三亮点、真实效果/测试/容器证据、前四阶段AI记录及部署方法全部齐备，本阶段仅此一个Issue。

开工时核对上列输入。基础工程、契约和测试替身随仓库交付。所需业务环境以本包范围和上一阶段验收为准。

### AI实施范围

负责英文手册、报告和幻灯片 PDF，整理五阶段证据、补丁、ZIP 与清单，准备四人讲稿、彩排记录和最终复现。公开仓库只收脱敏版本。

在本包内按依赖顺序实现、测试和修复。修改前列出涉及的文件，保留已有接口、行为和断言。新增检查随本包交付，不另拆 Issue。

### 完成条件

- [ ] 完成英文用户手册，包含真实 UI 截图、场景、前置环境、部署与配置、功能步骤、异常、过期和上传边界。
- [ ] 英文报告按任务书七项顺序组织；英文幻灯片首页项目名及全员真实姓名学号；导出后逐页检查，不把未实现功能写成已实现。
- [ ] 补齐交付阶段记录，引用 DEV-012 的 1–3 段对话摘要及人工决定、检查证据和至少一个真实相关 commit。完成五阶段记录、Issue 摘要和引用 commit 的 git show 补丁的最终审计。
- [ ] 源码与文档分目录打ZIP；独立解压后构建、Compose、宿主机JavaFX与关键流程复现，保存归档hash/清单，无真实Key/私人源码。
- [ ] AI准备英文演示讲稿、三亮点实测步骤、AI4SE接受/修改/拒绝案例、协作/困难解决与Q&A；四名成员实际彩排≤20分钟且能解释自己的责任部分。
- [ ] 网络失败备用标注历史真实录屏/Fake；实际身份、真实人工复核、口头答辩和Canvas提交由成员完成，AI不得代填签字或虚构回执。
- [ ] 建立交付清单，关联发布候选 SHA、实际功能、报告页码、演示步骤、三亮点证据和限制。用 `AC-01` 至 `AC-28` 索引逐项复核待验项，标出真实录屏与替身。
- [ ] 逐阶段检查实际提交、补丁、检查路径及相关 Issue 的唯一一份 1–3 段对话摘要。两份 PDF 逐页检查，含姓名学号的最终材料和提交回执只进受控交付包，公开版脱敏。
- [ ] 在新目录从 ZIP 独立构建并走通两个流程。登记四人各自用时、展示内容、技术问答和缺陷解决实例。彩排、实际答辩与 Canvas 回执分开写，未发生的保留待办。

### 英文报告的七项顺序

1. Project name; full names and matriculation numbers of all members; contact number, email and other particulars if applicable。仅在最终团队文档填写真实个人信息，不复制进模型提示或公开测试日志。
2. Complete list of implemented functionalities and features。计划中但未实现的功能另列限制，不冒充完成。
3. User manual: sample scenarios, UI screenshots, explanations, deployment and configurations。
4. System architecture, components and data storage：三层职责、模块依赖、REST、快照与证据关联、数据库/事务、本地执行边界。
5. Selected engineering highlights：H1 SE4AI、H2 testing、H3 containerization，各写实现、实测、演示和限制。
6. Project-wide AI4SE record：按 requirements、design/planning、implementation、testing/review、delivery 分节，写目标、请求步骤、产出和验证结果，引用相关 Issue 的 1–3 段 AI 对话摘要、证据路径及真实 commit。
7. Other technical details/information：关键困难、解决方案、权衡、未完成项与局限。

### 独立检查方式

以下为本包交付后的检查步骤，新增的入口和用例须由本包实现。命令从仓库根目录执行，记录环境、版本、退出码和实际执行数。

~~~powershell
$zip = Read-Host '最终 ZIP 路径'
Get-FileHash -LiteralPath $zip -Algorithm SHA256
$check = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString())
Expand-Archive -LiteralPath $zip -DestinationPath $check
Get-ChildItem -LiteralPath $check
~~~

核对源码与文档目录，在解压后的源码根运行 `./mvnw.cmd -B -ntp clean verify` 和用户手册的 Compose、JavaFX 步骤。比对清单、实际版本和交付摘要。完成四人英文计时彩排及人工复核，真实提交后另记回执。

独立检查标明替身范围。阶段验收按同一候选版本接入真实组件并重测。

### 交付给后续阶段

M5验收后形成完整源码+英文文档+AI4SE证据+可复现部署和演示；不把AI文本完成当成人工彩排或实际提交完成。

### Milestone集成职责

将本包合并到阶段候选版本；按 [Milestone 验收条件](#milestone-验收) 做跨包接线和真实集成，保存同一版本证据。跨包接线/回归属于Milestone验收，不新增同阶段前置Issue；接口不一致需本阶段解决，不能留给下阶段开工时处理。

### 证据与AI4SE

有实际结果后，在 `evidence/M5/DEV-012/` 保存实际命令、环境、时间、退出码、脱敏输出、AC 结果、替身范围与未验证项。在 [`DEV-012` 的摘要](decisions.md#issue-dev-012) 写一份 1–3 段的 AI 对话摘要，概括关键请求、产出、重要追问或修正、人工决定及验证。相关阶段引用同一份摘要，并关联真实 commit 和 git show 补丁。 [AI 文档要求与模板](decisions.md)

### 真实完成记录

- 实际改动：未开始
- 实际检查与结果：未运行
- entryGate与输入检查：2026-12-15 已核对 [候选、截图、复现步骤与前四阶段记录](../evidence/M4/acceptance.md#m5-交接)。
- AC满足情况：未验收
- 真实commit/PR：未产生
- 人工复核与Milestone接受：未进行
- 遗留问题：待记录
