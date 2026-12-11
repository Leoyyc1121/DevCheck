# decisions.md · AI4SE 对话摘要与团队决定

项目负责人完成需求分析和技术设计，并负责发布前基座。Codex 协助核对最终任务书、整理成文、搭建和验证基座以及准备实施工单。提交要求以正式 Assignment B 第 2–3 页为准。

## 记录方式

- 本文件上半部分按五个阶段总结目标、交给 AI 的工作、实际产出、人工检查和证据。每个阶段至少引用一个真实相关 Git commit，并保存在该阶段使用的代码、检查结果及引用 commit 的变更补丁。英文报告的 AI4SE 部分也按五个阶段分别写。
- 下半部分按 Issue 保存 **一份 1–3 段的摘要**。按发生顺序保留关键提示、AI 的关键回复和有影响的后续指令，必要时在段落内摘录短句。总结团队采纳、修改或拒绝的内容及理由，注明实际检查结果。省略例行问答和重复调试。跨阶段沿用同一份摘要的链接。
- 实施 AI 只更新当前 Issue 的段落，使用其验收记录的实际路径。阶段验收时统一更新阶段记录。真实验证结果及引用 commit 的补丁产生后放入 `evidence/`，并随源码提交。补丁使用 `git show --format=fuller --stat --patch <commit>` 导出。清除凭据和个人数据，未发生项标记待补。

五阶段：[需求](#requirements) · [设计与计划](#design-and-planning) · [实现](#implementation) · [测试与审查](#testing-and-review) · [交付](#delivery)

## Requirements

**需求分析**

状态：负责人已完成需求分析。四人正式分配和后续产品验收按实际进展记录。

用户选择 DevCheck 作为四人期末项目。目标是在交付 Java/Maven 项目之前，从用户录入的验收条件和所选源文件生成 JUnit 5 测试草稿。用户审核后在本机运行，系统根据当次真实报告把每条条件标为通过、失败或缺少证据。另一个流程比较 Git 基准与当前工作区，列出实际改动、可能影响及验证建议。选题约定 JavaFX 桌面端、Jakarta EE 后端和 PostgreSQL。

需求分析和设计由项目负责人完成。负责人请 AI 核对任务书、整理分工和验收标准。早期 PDF 为 Assignment A，材料更新后已逐页核对 Assignment B。正式要求包括多层 Jakarta EE 应用、至少三项工程亮点和贯穿五个阶段的 AI4SE 证据。AI 建议用真实 LLM、全面测试和容器化对应三个条目，具体完成判据已进 M4。用户明确由 AI 完成 Issue，上一阶段完成后下一阶段各包都可以开工，并采用每个 Issue 1–3 段的 AI 对话摘要。原计划由 32 项合并为 12 个工作包。负责人随后将需求、设计和基础搭建归入自己的发布准备，留下 11 个实施 Issue。

AC 的硬边界是人工批准本机写入/执行、实际报告与源码/测试/需求版本一致、Java 形成验收结果、模型解释保留来源。需求与 Issue 的对应关系可在总表逐项追踪。当前已核对任务书、项目选题和计划中的 28 条 AC，三项亮点仍以后续实测为准。

| 项目 | 当前记录 |
| --- | --- |
| 课程来源 | Assignment B (Final Project) 任务书 |
| 关键交流 | [发布前工作](#发布前工作) |
| 实际产出 | [需求规格](spec.md)和[技术设计](design.md) · [28 条 AC](spec.md#逐条验收条件) · [阶段验收](tasks.md#milestone-验收) |
| 人工已明确 | 四人分工、AI 执行、粗粒度工作包、阶段就绪规则、每包 1–3 段、按需创建代码目录 |
| 实施前团队确认 | 成员身份与排期、Jakarta EE 运行时部署配置、模型服务和预算，以及产品最终验收 |
| 实际验证 | 已读取正式任务书并走查计划。规格保留 28 条 AC，发布列表包含 11 个实施 Issue 和 5 个 Milestone，五个 AI4SE 阶段均有记录位置。产品实测待执行。 |
| Git commit、补丁 | 本地基座 `3c7acbb71979759f6b1af00afe651b0e14af7f94` · [变更补丁](../evidence/pre-release/3c7acbb.patch) |

## Design and planning

**设计与计划**

项目负责人完成架构、模块划分、数据和接口设计。AI 协助整理为 `design.md`，核对阶段依赖，把后端和桌面的并行分工落实为可运行的公共契约和 HTTP 替身。负责人明确基础搭建属于发布前工作，团队 Issue 从实施开始。

- 产出：[技术设计](design.md)、[共享 HTTP 契约](../devcheck-contracts/src/main/resources/openapi.json)、[实施与领取计划](tasks.md)。
- 核验：发布清单只含 DEV-002 至 DEV-012。DEV-002 可按真实数据库配置开发，DEV-003 可按固定替身独立开发。
- 相关交流：[发布前工作](#发布前工作)。设计与契约基线见本地提交 `3c7acbb` 和 [变更补丁](../evidence/pre-release/3c7acbb.patch)。

## Implementation

**实现**

负责人委托 AI 搭建发布前基座。新增 Maven Wrapper、根 POM、共享契约模块、17 个 HTTP 操作的开发样例、只监听本机的替身及 PostgreSQL 16 开发配置。后端、桌面与其他产品实现留给 DEV-002 至 DEV-012。

- 产出：[根构建](../pom.xml)、[公共契约](../devcheck-contracts/pom.xml)、[数据库开发配置](../deploy/compose.dev.yaml)。
- 核验：见 [发布前验证](../evidence/pre-release/verification.md)。基座实现见本地提交 `3c7acbb`。

## Testing and review

**测试与审查**

用 Temurin JDK 21 和 Maven 3.9.11 执行 `mvnw clean verify`。3 个测试通过、失败 0、错误 0、跳过 0。覆盖 17 个 HTTP 操作、所声明的替身错误场景、三态验收和未知路由。替身结果只计为基座验证。真实 Jakarta EE / PostgreSQL 整体联调由 DEV-002 实施。

- 证据：[发布前验证](../evidence/pre-release/verification.md)，已纳入本地提交 `3c7acbb`。

## Delivery

**交付**

负责人在基座验收后要求推送并创建仓库、Issue 和 Milestone。AI 创建 GitHub 仓库，把本地提交 `87fa1ab6637a2c2fee15a6990941d93b523c4d8c` 推到 `main`，按 DEV 编号发布 11 项任务并挂入 M1–M5。负责人随后确认公开仓库，AI 更新可见性后用未登录的 Git 查询读到了 `main`。已检查各 Issue 的阶段和标签，组员邀请及最终 Canvas 提交由负责人后续办理。

- 发布证据：[仓库](https://github.com/Leoyyc1121/DevCheck)、[Issues](https://github.com/Leoyyc1121/DevCheck/issues)、[Milestones](https://github.com/Leoyyc1121/DevCheck/milestones)、[首个推送的分支提交](https://github.com/Leoyyc1121/DevCheck/commit/87fa1ab6637a2c2fee15a6990941d93b523c4d8c) 与 [Git 变更补丁](../evidence/pre-release/3c7acbb.patch)。领取方式见 [发布与领取](tasks.md#发布与领取)。

## 发布前工作

负责人说明需求分析和设计由自己完成，要求 AI 协助把基础工程搭好，等发布后让组员直接领取实际实施任务，并将自己在发布前的工作纳入记录。AI 将原设计与搭建工单移出待发布列表，保留实施编号 DEV-002 至 DEV-012。已有需求和设计纳入 `spec.md` 与 `design.md`，由可构建的公共契约、样例和开发配置承接。

负责人随后说明还没有发 Git，让 AI 先完成发布前的操作，特别是文档。AI 依此整理了开工条件、完整工单正文、阶段验收、README 和本记录，并验证 Maven 构建与 HTTP 替身，形成可推送的本地提交 `3c7acbb`。后来已执行仓库发布，实际结果见 [交付](#delivery)。相关事实与检查见 [发布前验证](../evidence/pre-release/verification.md)。

## 按 Issue 的对话与决定

[DEV-002](#issue-dev-002) · [DEV-003](#issue-dev-003) · [DEV-004](#issue-dev-004) · [DEV-005](#issue-dev-005) · [DEV-006](#issue-dev-006) · [DEV-007](#issue-dev-007) · [DEV-008](#issue-dev-008) · [DEV-009](#issue-dev-009) · [DEV-010](#issue-dev-010) · [DEV-011](#issue-dev-011) · [DEV-012](#issue-dev-012)

### Issue DEV-002

状态：已完成独立实施、验证与 PR 提交（[PR #12](https://github.com/Leoyyc1121/DevCheck/pull/12)），待 `part3` 复核与 M1 阶段集成验收。

`part2` 领取 [工作包 DEV-002](tasks.md#dev-002)，委托多智能体按“服务端实现（`server`）→ 真实运行时集成（`it-runner`）→ 独立只读审查（`verifier`）→ 留证归档（`docs-evidence`）”协作完成 Jakarta EE 10 数据平台、版本化存储与有界异步作业框架。实施严格遵守冻结契约与人工边界：不修改 `devcheck-contracts`、`deploy/compose.dev.yaml` 及桌面模块范围，不在代码、配置或日志中硬编码数据库密码。团队采纳 `deploy/db/V1__init_schema.sql` 一次建齐 `design.md` 规定的 11 张领域表并在 WAR 启动时幂等迁移，公开实体仓储、`AnalysisHandlerRegistry` 及 `DraftJobHandler`、`ChangeJobHandler`、`RunEvaluationHandler` 扩展端口供 M2/M3 直接复用；同时采纳严格的生产防伪边界——默认启动未注册业务处理器时对 `POST /draft-jobs`、`POST /change-jobs` 和 `POST /runs` 统一返回 `503 NOT_IMPLEMENTED`（健康接口强制 `REAL`/`FAKE` 模式并以真实 JDBC `SELECT 1` 判定就绪，禁止返回 `FIXTURE`），仅在测试环境显式传入 `-Ddevcheck.test.handlers=enabled` 时注册受控脚本处理器以验证通用作业平台。

实施与联调过程中完成了两项关键技术细化与一次容器集成修正。第一，将外部 `AnalysisHandler` 执行严格隔离在数据库事务之外，待处理器返回后再开启 `REQUIRES_NEW` 短 JTA 事务，将结果实体（`TestDraft` 或 `ChangeReport`）、作业终态与 `AuditEvent` 原子提交；配合故障注入钩子实测任一环节异常时结果与审计在 PostgreSQL 中共同回滚为零残留，并通过 `idempotencyKey` 区分同请求幂等复用与异请求 `409 SNAPSHOT_CONFLICT`。第二，针对本机 JDK `25.0.4.1`（`--release 21`）拒绝 WildFly 35 默认 `standalone.conf` 中 `-Djava.security.manager=allow` 的问题，`DevCheckRuntimeHarness` 改为直接用受控模块参数启动 `jboss-modules.jar`，自动注入 `${env.DEV_CHECK_DB_PASSWORD}` 占位符并移除内置 H2 `ExampleDS`。首次部署 `ROOT.war` 时，`it-runner` 发现 `RESTEASY003190` 构造器解析失败（3 个 JAX-RS 资源类的无参构造器为 `protected`），`server` 随即改为 `public` 无参构造器配合 `@Inject` 字段注入（保留非 `@Inject` 多参构造器供单测调用），并新增 `ResourceBuilder` 回归单测防止回归。

独立只读审查重新运行 `./mvnw -B -ntp clean test`（退出码 `0`，Surefire 17 个测试全部通过）与 `./mvnw -B -ntp -pl devcheck-it -am verify -Pintegration`（退出码 `0`，Failsafe 7 个全栈集成测试在 WildFly `35.0.1.Final` + PostgreSQL `16.16` 上全部通过，0 失败、0 错误、0 跳过），并实测 `./devcheck-it/scripts/dev-env.sh` 独立启停入口与 WildFly 完整重启后的历史版本读回，确认 AC-03、AC-04、AC-17、AC-18、AC-19 及 `openapi.json` 全部 17 个端点契约满足要求。详细环境、命令结果与未执行边界见 [DEV-002 验证记录](../evidence/M1/DEV-002/verification.md)，实现提交见 `9f7bb33aa71a72804a2ba94c43fceea49941b221` · [变更补丁](../evidence/M1/DEV-002/9f7bb33.patch)，已推送至远程分支 `origin/feature/dev-002-data-job-platform` 并提交 [PR #12](https://github.com/Leoyyc1121/DevCheck/pull/12)（`Closes #1`）；合并与跨包桌面联调待 `part3` 复核与 M1 阶段集成验收。

### Issue DEV-003

状态：待开始。

开始后在本节填写 1–3 段摘要。 [工作包](tasks.md#dev-003)

### Issue DEV-004

状态：待开始。

开始后在本节填写 1–3 段摘要。 [工作包](tasks.md#dev-004)

### Issue DEV-005

状态：待开始。

开始后在本节填写 1–3 段摘要。 [工作包](tasks.md#dev-005)

### Issue DEV-006

状态：待开始。

开始后在本节填写 1–3 段摘要。 [工作包](tasks.md#dev-006)

### Issue DEV-007

状态：待开始。

开始后在本节填写 1–3 段摘要。 [工作包](tasks.md#dev-007)

### Issue DEV-008

状态：待开始。

开始后在本节填写 1–3 段摘要。 [工作包](tasks.md#dev-008)

### Issue DEV-009

状态：待开始。

开始后在本节填写 1–3 段摘要。 [工作包](tasks.md#dev-009)

### Issue DEV-010

状态：待开始。

开始后在本节填写 1–3 段摘要。 [工作包](tasks.md#dev-010)

### Issue DEV-011

状态：待开始。

开始后在本节填写 1–3 段摘要。 [工作包](tasks.md#dev-011)

### Issue DEV-012

状态：待开始。

开始后在本节填写 1–3 段摘要。 [工作包](tasks.md#dev-012)
