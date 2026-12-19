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

### M1 验收后的计划复核

2026-12-13，负责人要求先说明剩余 Issue 的问题，听取建议后同意优化。Codex 对照主线代码、四份文档和 GitHub 分工，发现 M2 两项工作集中在 part4，部分 M1 用例固定期待接口不可用，M3 的前后端样本和 M4 评估题集缺少明确交付人。保留 9 个工作包，将 [DEV-006](tasks.md#dev-006) 调为 part2 实施、part3 复核，part1 负责 M2 集成。补充[授权与判定规则](design.md#后续实施约定)、Git 样本交接、测试与部署检查。DEV-007 在 M3 交付冻结题集，DEV-011 在 M4 按首答与重复实验分别统计。

本次[计划提交](https://github.com/Leoyyc1121/DevCheck/commit/e48364d)及[补丁](../evidence/M2/e48364d.patch)只涉及 README、规格、设计与工作包。已校验 28 条 AC 的编号、文档链接和分工，`git diff --cached --check` 与 `git apply --reverse --check evidence/M2/e48364d.patch` 均通过。同步后逐项读取 GitHub #3 至 #11 和 [M2 至 M5](tasks.md#milestone-验收)，正文与预期一致。仅 #5 的实施标签调整，原领取状态和阶段归属保留。未调用模型、运行产品测试或验收后续功能。各 Issue 的实施摘要留待实际开发时填写。

## Implementation

**实现**

负责人委托 AI 搭建发布前基座。新增 Maven Wrapper、根 POM、共享契约模块、17 个 HTTP 操作的开发样例、只监听本机的替身及 PostgreSQL 16 开发配置。M1 由 [DEV-002](#issue-dev-002) 提供后端与数据库，[DEV-003](#issue-dev-003) 提供 JavaFX 与本机执行。

- 产出：[根构建](../pom.xml)、[公共契约](../devcheck-contracts/pom.xml)、[数据库开发配置](../deploy/compose.dev.yaml)。
- 核验：见 [发布前验证](../evidence/pre-release/verification.md)。基座实现见本地提交 `3c7acbb`。

- M1 实现与补丁见 [后端](../evidence/M1/DEV-002/verification.md)、[桌面](../evidence/M1/DEV-003/verification.md) 和 [启动与连通性补充 82940ad](../evidence/M1/82940ad.patch)。

- M2 集成涉及 [DEV-004](#issue-dev-004)、[DEV-005](#issue-dev-005)、[DEV-006](#issue-dev-006)。合并后的修正和补丁见 [M2 复核](../evidence/M2/acceptance.md#本轮修正)。

- M3 的 [DEV-007](#issue-dev-007) 和 [DEV-008](#issue-dev-008) 共用 DEV-006 的 Git 样本与 DEV-004 的授权方式。后端保留不可变历史，桌面独立核对报告与请求及工作区版本。

- M4 的 [DEV-009](#issue-dev-009) 实现覆盖率和 CI 门槛，[DEV-010](#issue-dev-010) 复用真实数据源构建容器，[DEV-011](#issue-dev-011) 保留独立题集和首答。

## Testing and review

**测试与审查**

用 Temurin JDK 21 和 Maven 3.9.11 执行 `mvnw clean verify`。3 个测试通过、失败 0、错误 0、跳过 0。覆盖 17 个 HTTP 操作、所声明的替身错误场景、三态验收和未知路由。替身结果只计为基座验证。真实 Jakarta EE / PostgreSQL 整体联调见 M1 记录。

- 证据：[发布前验证](../evidence/pre-release/verification.md)，已纳入本地提交 `3c7acbb`。

- [M1 的测试与审阅](#m1-集成验收)覆盖两次候选构建、真实数据库与重启回读。最终版的 [检查输出](../evidence/M1/checks.txt) 和 [候选提交补丁](../evidence/M1/82940ad.patch)随仓库保留。

- [M2 的测试与审阅](#m2-集成验收)含真实模型草稿、拒绝与恢复、两轮桌面验收和四组变更交接样本。[检查记录](../evidence/M2/checks.txt)保留测试数、判定、原始摘要和替身范围。

- M3 的 [变更服务复核](../evidence/M3/DEV-007/verification.md#pr-复核) 和 [桌面复核](../evidence/M3/DEV-008/verification.md#pr-复核)记录了缺陷、修正、测试和补丁。[M3 集成验收](#m3-集成验收)记录了真实模型、重启、超时恢复、题集冻结和负责人放行。

- M4 工作包可查 [161 项回归](../evidence/M4/DEV-009/verification.md)、[部署与故障恢复](../evidence/M4/DEV-010/verification.md) 和 [真实评测、人工语义审阅与补丁核对](../evidence/M4/DEV-011/verification.md)。这些是各包的独立证据。[M4 集成验收](#m4-集成验收)补充了 162 项回归、真实模型草稿执行、容器恢复、修复补丁和负责人决定。

## Delivery

**交付**

负责人在基座验收后要求推送并创建仓库、Issue 和 Milestone。AI 创建 GitHub 仓库，把本地提交 `87fa1ab6637a2c2fee15a6990941d93b523c4d8c` 推到 `main`，按 DEV 编号发布 11 项任务并挂入 M1–M5。负责人随后确认公开仓库，AI 更新可见性后用未登录的 Git 查询读到了 `main`。已检查各 Issue 的阶段和标签，组员邀请及最终 Canvas 提交由负责人后续办理。

- 发布证据：[仓库](https://github.com/Leoyyc1121/DevCheck)、[Issues](https://github.com/Leoyyc1121/DevCheck/issues)、[Milestones](https://github.com/Leoyyc1121/DevCheck/milestones)、[首个推送的分支提交](https://github.com/Leoyyc1121/DevCheck/commit/87fa1ab6637a2c2fee15a6990941d93b523c4d8c) 与 [Git 变更补丁](../evidence/pre-release/87fa1ab.patch)。领取方式见 [发布与领取](tasks.md#发布与领取)。

## M1 集成验收

负责人要求“完成M1的集成验收，写好验收文档和ai文档”，验收通过后开放 M2。AI 核对 [DEV-002](#issue-dev-002) 和 [DEV-003](#issue-dev-003)，在临时 PostgreSQL 数据库运行 WildFly、JavaFX、真实 Maven 和 Git 测试。首次合并版技术测试通过后，负责人又要求在客户端输入个人密钥，并提供可双击的 EXE。为避免把密钥交给聊天或打包进程序，AI 增加会话内遮罩输入和显式确认的短请求，Windows 启动器继续复用原脚本。代码见 [82940ad](https://github.com/Leoyyc1121/DevCheck/commit/82940ad07e65bb1d2f4dc060a220af1a6e71dc7e) 和 [补丁](../evidence/M1/82940ad.patch)。

AI 在更新后的版本重跑 39 项常规测试、8 项真实后端测试和 6 次界面与接口测试。另用真实运行包核对映射冲突、幂等、草稿摘要和跨重启时间。负责人明确“用我的审阅作为本次放行决定”。本轮只记负责人阅读技术复核材料，不把自动化操作归给组员。负责人选择校内模型并确认可用额度。实测先返回 HTTP 403。AI 根据反馈修正了笼统的过期提示，改用固定的分类说明并保留未知原因，[诊断补丁 59e6f0d](../evidence/M1/59e6f0d.patch)通过 7 项定向回归和 40 项常规测试。负责人再次提供 403 截图。AI 在本机用虚拟数据核对 HTTP 认证头和重定向，新增[模型列表检查](../evidence/M1/b56cf63.patch)，将只读查询和实际生成分开确认。10 项定向检查通过，未将本机结果记为校内授权通过。

负责人随后提出“要不先试试deepseek的api？”。AI 核对官方接口格式，建议用 `https://api.deepseek.com` 和 `deepseek-flash`，保留客户端可配置入口。负责人在本机使用官方密钥测试并提供[遮罩截图](../evidence/M1/deepseek-connection.png)。生成接口返回 HTTP 200，客户端已收到模型消息。团队采用该结果作为 M1 模型环境就绪证据。校内 403 仍未解决，真实草稿和验收解释由 DEV-004 实施。按负责人的放行授权，M1 验收通过，开放 M2 的 #3、#4 和 #5。详见 [交接与证据](../evidence/M1/acceptance.md)。

## M2 集成验收

负责人要求“检查是否能进入 M3，没有就做修正然后进入 M3”。AI 对照阶段清单检查三个已合并工作包，首次集成发现多条 AC 时间戳并列会打乱重放顺序，另发现 HTTP 演示数据与真实 Git 样本不一致。保留原断言，强制制造时间戳并列复现后修正两个重放入口，并为作业和历史新增四组直接读取冻结请求的响应。见 [c74f1be](../evidence/M2/c74f1be.patch) 与 [1b9a8a2](../evidence/M2/1b9a8a2.patch)。

负责人反馈“草稿作业失败”，随后查模型列表得到 401，并确认误填跟踪标识。AI 补充只显示 HTTP 状态和本地提示的错误处理，拒绝转发供应商原文。负责人在客户端改用有效凭据，确认外发公开 demo，查看自动拒绝并从历史恢复的同一份测试后批准写入、映射、执行和上传。首轮核对三态与重启，负责人再单独同意解释调用。第二轮三条文案均通过校验，两轮判定一致。见 [62a0f40](../evidence/M2/62a0f40.patch)、[验收记录](../evidence/M2/acceptance.md)和[解释界面](../evidence/M2/explained.png)。

候选版本完整构建通过 120 项常规测试、12 项集成测试。负责人审阅 Git 和模型复核结果后确认“按负责人复核放行 M3”，本轮采用负责人审阅替代原定的 part3 和 part4 复核，不记录为两名成员亲自操作。开放 [DEV-007](tasks.md#dev-007) 与 [DEV-008](tasks.md#dev-008)，M3 真实变更服务和报告界面另行验收。

## M3 集成验收

2026-12-14，负责人要求“有问题就修正”，通过后关闭 M3、开放 M4。Codex 复查 [DEV-007](#issue-dev-007) 与 [DEV-008](#issue-dev-008) 时发现相同 Git 内容重新分析会读回上次超时结果。回归断言修正前失败。[ebcd6d9](../evidence/M3/ebcd6d9.patch) 将幂等键限定在一次比较，重复提交原预览仍复用原键，重新比较和授权后才能发起新作业。用真实服务和延迟替身验证超时、拒绝重试和授权恢复，保留两份历史。

负责人同意仅发送公开 Git 样本和测试条件，最多两次，首条无效时才可再确认。负责人在客户端输入并授权，第一次即返回两条带依据的建议。Codex 对照旧优惠券导入和 5000 分折扣限制检查来源，复核重启前后报告及变更后的过期状态。另用本地模型替身控制草稿与超时，真实 Maven 和数据库复现三种判定。共 157 项不同检查通过，详见[验收记录与截图](../evidence/M3/acceptance.md)和[脱敏输出](../evidence/M3/checks.txt)。

负责人审阅后确认由自己替代本次两项复核，冻结题集并放行 M4。未代签 part2、part4。10 题共 38 组独立预期相符。DEV-011 预留 5 元人民币、最多 16 次，执行须另行授权。本次未执行质量评分或认定三项技术亮点已达标。

## M4 集成验收

2026-12-15，负责人要求完成 M4 集成验收并启动 M5。Codex 以 DEV-009 至 DEV-011 的合并版本新建独立 Compose 栈。联调发现未授权生成建议时，桌面把 6 项净变化显示成无净变化。对照相同报告复现后，在 [PR #24](https://github.com/Leoyyc1121/DevCheck/pull/24) 分开判断变化与模型状态，继续拒绝未经请求的建议。[修复补丁](../evidence/M4/aa75ae1.patch)和[同一份报告的复测](../evidence/M4/history.png)可对照。候选 `aa75ae1` 与合并版 `8b38e0e` 产品树一致。

负责人另行同意仅额外调用一次，手工在本机输入密钥。容器生成[公开 Q01 的草稿](../evidence/M4/Q01.md)，随即换回无密钥容器。Codex 在 JavaFX 验证拒绝不会写入。负责人审阅原稿后同意在临时项目写入并运行。写入前后哈希相同，五个断言通过，真实 XML 回传后判定 VERIFIED。冻结评测的 16 份回答只做离线回放，Q02 反复漏测整数上限，保留这一限制。另验证三态、Git 历史和应用重建、停库及恢复。

[最终 CI](https://github.com/Leoyyc1121/DevCheck/actions/runs/49434156744) 162 项全部通过，core 与 ai 分支覆盖率分别为 84.18% 和 82.10%。负责人审阅[集成证据与交接清单](../evidence/M4/acceptance.md)后确认“我已审阅，以负责人复核替代本次四人确认，放行 M5”。这是本次负责人的决定，未代签其他成员。英文交付、独立解压、四人彩排和实际提交由 DEV-012 据实补录。

## M4 后的桌面交互复核

2026-12-15，负责人试用旧演示后指出，手填测试方法不现实，失败结果没有说明问题，Git 关联范围也不清楚。随后明确希望“输入测试自然语言，ai生成测试，给出结果”，保留人工审核和 AI 测试代码历史。Codex 将 DEV-003、004、005 和 008 的相关界面合并为三步，增加单条快捷入口、最多两项并发的多选生成、勾选测试方法及同名文件的独立预览。普通界面只展示每条需求的最新结论，保留后台审计数据和折叠的 Git 作业查询以满足 AC-17。

复核时用临时项目、本机模型替身和真实后端检查部分失败、同名草稿和实际断言差异。模型文案原先会盖住诊断，改为保留 XML 判定与具体证据，再附可选说明。切换草稿时清除其他任务的报错，Git 需求选择变化时保留原有改动清单，重新授权前复核基准、工作区和需求版本。此调整未发起付费请求，不替代 M4 的真实模型实测或 DEV-012 的团队复核。

以本地 `f2beb0a` 为基线，在隔离副本执行 Maven Wrapper 的 `verify -Pcoverage,integration`。完整回归 167 项通过，检查截图后修复测试行号误指 JUnit 框架的问题，增加 Git 简单条件边界说明测试，复跑受影响的证据、服务端和 JavaFX 套件。最终 `python ci/gate.py` 汇总 [168 项结果](../evidence/M5/workflow/reports.json)，退出码 0，无失败或跳过。core 与 ai 分支覆盖率分别为 86.41% 和 82.49%。[JavaFX 审核](../evidence/M5/workflow/batch-review.png)验证两个作业重叠、同名文件分开写入与第三项无效响应隔离。[运行结果](../evidence/M5/workflow/batch-report.png)来自真实 Maven XML，展示预期 1、实际 0 及测试文件位置。[Git 对比](../evidence/M5/workflow/git-review.png)使用临时仓库和本机 HTTP 替身，另一组 11 项差异在切换需求前后保持一致。以上为本地自动化复核，尚未发布。

## 发布前工作

负责人说明需求分析和设计由自己完成，要求 AI 协助把基础工程搭好，等发布后让组员直接领取实际实施任务，并将自己在发布前的工作纳入记录。AI 将原设计与搭建工单移出待发布列表，保留实施编号 DEV-002 至 DEV-012。已有需求和设计纳入 `spec.md` 与 `design.md`，由可构建的公共契约、样例和开发配置承接。

负责人随后说明还没有发 Git，让 AI 先完成发布前的操作，特别是文档。AI 依此整理了开工条件、完整工单正文、阶段验收、README 和本记录，并验证 Maven 构建与 HTTP 替身，形成可推送的本地提交 `3c7acbb`。后来已执行仓库发布，实际结果见 [交付](#delivery)。相关事实与检查见 [发布前验证](../evidence/pre-release/verification.md)。

## 按 Issue 的对话与决定

[DEV-002](#issue-dev-002) · [DEV-003](#issue-dev-003) · [DEV-004](#issue-dev-004) · [DEV-005](#issue-dev-005) · [DEV-006](#issue-dev-006) · [DEV-007](#issue-dev-007) · [DEV-008](#issue-dev-008) · [DEV-009](#issue-dev-009) · [DEV-010](#issue-dev-010) · [DEV-011](#issue-dev-011) · [DEV-012](#issue-dev-012)

### Issue DEV-002

`part2` 领取 [DEV-002](tasks.md#dev-002) 后，委托 AI 分别实施后端、集成运行环境、审查与归档。团队采用 V1 迁移、11 张领域表、版本化存储和有界异步作业。外部调用在事务外完成，结果、作业状态和审计在同一短事务内提交。默认部署缺少业务处理器时返回 `503 NOT_IMPLEMENTED`，脚本处理器仅供显式开启的测试使用。联调修正了 JDK 25 的 WildFly 启动参数和 RESTEasy 对资源类无参构造器的要求。[原始实现 9f7bb33](../evidence/M1/DEV-002/9f7bb33.patch) 通过 17 项常规测试与 7 项真实环境集成测试。

负责人请 AI 复核 [PR #12](https://github.com/Leoyyc1121/DevCheck/pull/12)，确认问题是否依赖桌面端，并要求修正、保留组员贡献后合并。AI 在新检出中复现了 Maven 依赖问题，随后修正启动方式、超时处理器的并发名额、PID 身份检查及认证失败时重置密码的行为。[修复 c1c16f7](../evidence/M1/DEV-002/pr12-fixes.patch) 通过 19 项常规测试、7 项集成测试及独立启停复测。合并提交 `3baa8ef` 保留了 `part2` 的原始提交。

负责人进一步要求核查项目设计并补齐跨模块契约。AI 发现空映射无法更正，且历史结果缺少映射版本和测试套件摘要。负责人同意引入[契约 0.2](design.md#跨模块契约-02)。[修复 0b7a092](../evidence/M1/DEV-002/0b7a092.patch) 支持带版本更正，保留历史，校验片段与字段边界，并在数据库延迟恢复后清理中断任务。桌面可恢复草稿和变更来源，验收判定先提交再调用解释服务。旧库升级测试暴露 H2 复用唯一索引的问题，调整外键迁移顺序后复测通过。详见[验证记录](../evidence/M1/DEV-002/verification.md#6-跨模块契约-02)。负责人随后要求留存复核内容。AI 在 `9f806e9` 复跑 23 项常规测试，核对 8 项已有集成结果及三份补丁，写入[合并后技术复核](../evidence/M1/DEV-002/verification.md#7-dev-002-合并后技术复核)。当时待完成的桌面联调与负责人决定见 [M1 集成验收](#m1-集成验收)。

### Issue DEV-003

**需求与设计。** 负责人要求“完成dev3，严格按照项目要求，完整撰写ai文档”，并要求推送及说明剩余工作。沿用此前“一个 issue 是要有一到 3 段的总结”的记录方式。Codex 对照 Assignment B、[工作包](tasks.md#dev-003)、[需求](spec.md#逐条验收条件)和[契约 0.2](design.md#跨模块契约-02)确认 `part1` 的范围。AI 提出让 JavaFX 通过 HTTP 连接后端，把文件访问、批准和进程管理放在本机。原样例只有一行包声明，无法证明草稿可编译，因此将它换成带 FIXTURE 标识的负价格测试。保留原有 HTTP 接口和独立 demo，避免把固定响应当作模型效果。

**实施与修正。** 按“审核后再在本地运行”的要求，AI 将写入、覆盖、执行、上传分别确认，固定 Maven 入口，绑定需求、映射、快照及测试摘要。实现见 [d8a42d3](https://github.com/Leoyyc1121/DevCheck/commit/d8a42d37771be17058a1936bacca6226a421b1b1) 与 [git show 补丁](../evidence/M1/DEV-003/d8a42d3.patch)。首次真实界面联调在读取映射版本时失败，查明标签缺少控件标识，补上标识后保留原有 v2 断言并增加 409 冲突检查。审查中发现串行等待会阻碍另一份草稿返回，改为允许两项独立等待，验证了排队、正常返回、取消和超时。以上为 AI 在任务范围内作出的实现选择，待组员复核。

**测试、复核与交付。** 首轮完成 14 项独立测试和两组共 4 项界面与接口检查。真实后端读回需求和映射的第二版，未接入的处理器返回 503。负责人要求“一键启动”并强调“需要项目是通用的”，AI 在 [a83efa8](../evidence/M1/DEV-003/a83efa8.patch) 中统一管理服务启动，按平台查找 JDK 和 Docker，支持外部数据库。Windows 已验证自动连接、重复启动、退出与数据卷复用，Linux 仅验证脚本与低版本提示，macOS 未实测。负责人随后要求“检验并通过我自己的pr，完成ai文档的复核撰写”。2026-12-13，Codex 对照 [Issue #2](https://github.com/Leoyyc1121/DevCheck/issues/2) 复核 [PR #13](https://github.com/Leoyyc1121/DevCheck/pull/13) 的 `b453b50`，重跑 36 项常规测试与 2 项固定样例图形测试，全部通过。复算归档和本轮共 5 份 XML 的摘要，核对契约及两份实现补丁，未发现阻塞合并的问题。详见[技术复核](../evidence/M1/DEV-003/verification.md#pr-13-技术复核)和[输出](../evidence/M1/DEV-003/checks.txt)。本轮对真实服务仅做只读检查，自动化确认不计作 `part2` 人工签核。后续合并版本在 [M1 集成验收](#m1-集成验收) 单独验证。

### Issue DEV-004

2026-12-13，part3 领取 [#3](https://github.com/Leoyyc1121/DevCheck/issues/3) 并提交[PR #15](https://github.com/Leoyyc1121/DevCheck/pull/15)。AI 基于 M1 的作业、快照和审核流程实现模型客户端、逐次授权与受限解释。模型只读选定片段，草稿须由用户审核。证据状态由原有验收逻辑决定，模型解释仅能使用状态匹配的文案和已有证据。

本地采用独立 PostgreSQL 和模型 HTTP 替身。首轮核对后补测了重启、请求绑定、同键重放、拒绝写入和并发超时。合成标记未出现在抽查的作业、草稿、审计数据和服务日志中。PR #15 合并后，组员通过本机临时表单授权一次真实验证。桌面会话与后端配置各生成一份待审核草稿，拒绝写入后文件未变。固定失败判定的真实解释通过一致性校验，Issue #3 已关闭。DEV-005 联调与人工复核仍待完成。见[实现补丁](../evidence/M2/DEV-004/05998b6.patch)和[验证记录](../evidence/M2/DEV-004/verification.md)。

负责人先要求只审核，确认问题后要求修正、推送并合并。AI 在同步主分支时发现 [PR #16](https://github.com/Leoyyc1121/DevCheck/pull/16) 已补交真实验证，沿用组员的原始记录，本轮没有重复调用付费服务。针对启动时 Maven 继承后端密钥、注释冒充测试和多条解释累积超时，改为分开构建与启动、解析 Java 测试方法、共享解释时限并按运行编号恢复已提交的报告。Windows 共 84 项测试通过，一键启动连接真实后端。见[修正补丁 506d215](../evidence/M2/DEV-004/506d215.patch)及[独立复核](../evidence/M2/DEV-004/verification.md#合并后修正复核)。本次技术检查未代签 part4 人工复核。

### Issue DEV-005

2026-12-14，M1 通过后，`part4` 从 `9176128` 领取 [#4](https://github.com/Leoyyc1121/DevCheck/issues/4)。组员借助 AI 完成 [2787fec](../evidence/M2/DEV-005/2787fec.patch)。`devcheck-core` 仅依赖共享契约，负责解析 Surefire XML、匹配人工确认的精确用例键及判定三态。服务端通过 SPI 接入，模型只能在提交后解释。重复键无法单独证明结果，未映射的失败不推翻其他条件。组员完成 Linux 实测和 Windows 常规测试，保留了处理器未注册时的 503 回归。

负责人要求审核 [PR #18](https://github.com/Leoyyc1121/DevCheck/pull/18)，修正不足后合并并保留成员贡献。复测发现旧版允许错误的源码清单、未经批准的测试套件和过期需求，10 分钟容差还会接受上一次运行的报告。AI 先复现反例，再追加 [fcf105c](../evidence/M2/DEV-005/fcf105c.patch)。服务端按已存清单重算摘要，在提交前再次核对版本。解析器核对计数和用例结果，时间容差收紧到 1 秒。故障与修复用同一测试、不同源码快照分别运行。

Windows 去重后通过 117 项常规测试、12 项后端集成及 3 项 JavaFX 测试。首次集成尝试中临时数据库停止，重建并维持 WSL 运行后复跑通过。混合运行同时得到三种判定，负价回归从失败变为通过，旧报告保持原值。详见[复核记录](../evidence/M2/DEV-005/verification.md#pr-18-修正复核)和[脱敏输出](../evidence/M2/DEV-005/checks.txt)。本次没有使用付费模型，没有代签成员复核。真实 AI 与桌面全流程由 M2 另验。

### Issue DEV-006

M1 集成验收放行（主线 `8cc851a`）后，`part2` 领取 [DEV-006](tasks.md#dev-006)（[Issue #5](https://github.com/Leoyyc1121/DevCheck/issues/5)），委托 AI 按 `contracts-03` → `git-engine` → `verifier-006` → `docs-006` 四个职责隔离角色顺序实施与只读门禁复核，变更严格限定在 `devcheck-contracts`、`devcheck-local` 与 `fixtures/git/`，不改动服务端生产 DTO 或桌面界面。团队拒绝了用单次 `git diff HEAD` 近似工作区比较的简化方案，采纳“四层来源追踪（`COMMITTED`、`STAGED`、`UNSTAGED`、`UNTRACKED`）与固定 `baselineCommitSha` 到实际工作树净状态分离”的设计：基准后提交或暂存又在工作区还原的改动记为 `NO_NET_CHANGE`，保留参与层但不计为当前净改动、也不触发影响边；暂存后被工作区新编辑覆盖的改动同时保留两层来源并以基准到最终工作树计算净差异；非敏感跳过项强制携带 `skipReason`（`BINARY`、`OVERSIZE`、`EXCLUDED`、`SYMLINK`、`UNREADABLE`），严禁将不可读或链接项伪装为 `DELETED`；`.env`、密钥凭据文件及命中密钥特征的文本仅在本地 `localSensitiveExcludedCounts` 按原因计数，零路径与零内容外发。

为让 M3 的 `DEV-007` 与 `DEV-008` 可同时独立开工，团队将 [共享 HTTP 契约](../devcheck-contracts/src/main/resources/openapi.json) 升级为向后兼容的 `0.3.0`，保留全部 `0.2` 必填字段，以可选字段扩展 `SourceChunk.side`（`BASELINE` / `WORKTREE`）、`ChangeFact.skipReason`（以 `oneOf` 约束仅 `SKIPPED` 必填、非 `SKIPPED` 禁用）、`Impact.changeIds`、`ChangeReport.suggestionStatus`（`AVAILABLE` / `UNAVAILABLE` / `NOT_REQUESTED`）与 `Suggestion` 溯源字段，并在 `http-fixtures.json` 冻结成功、空差异、模型降级和 `0.2` 旧版历史四类替身场景；旧数据缺归档 `sources` 时由 `DiffFacts.resolveSourceLocation` 显式返回 `UNLOCATABLE`，缺 `side` 时保留空侧别而不猜测。`ImpactGraph` 采用剥离注释、字符串与文本块的词法扫描分析 `src/main/java` 与 `src/test/java` 的 `package`、顶层类型、显式/静态/通配符 `import` 及同包引用，输出带 `changeIds`、精确行号 `sourceRefs` 与诚实局限说明的一跳可能影响边；配置文件（`application.properties`、`limits.yml`）仅记为直接变化事实与本地线索，不伪造 Java 调用或导入边。多层与空差异样本通过 `GitFixtureBuilder` 在临时目录以固定虚拟身份和 UTC 时间确定性重建，保证 `fixtures/git/` 零嵌套 `.git` 且双次独立重建的 SHA、快照摘要、ID 与 JSON 逐字节一致。

part2 的原始交付见 [44b462f](https://github.com/Leoyyc1121/DevCheck/commit/44b462fee8e4c4b0b6f90ec769d842fe19782c22) 和 [补丁](../evidence/M2/DEV-006/44b462f.patch)，初次独立检查通过 24 项、全仓通过 55 项。负责人随后要求审核 [PR #14](https://github.com/Leoyyc1121/DevCheck/pull/14)。Codex 在 Windows 复现了干净仓库换行误报、暂存前后幂等键相同和旧版跳过记录被拒绝。负责人要求“修正然后合并”，Codex 在原分支[追加修正](https://github.com/Leoyyc1121/DevCheck/commit/93fcd340c0eaa38580e128291e2c34af428e4ae1)，按 Git 属性比较文本，按完整请求计算默认键，区分旧版读取和新版严格输出。新增四项测试先在原版失败，修正后全仓 59 项通过，Git 样本重建相符。见[修正补丁](../evidence/M2/DEV-006/93fcd34.patch)、[复核记录](../evidence/M2/DEV-006/verification.md#pr-14-修正复核)及[脱敏输出](../evidence/M2/DEV-006/git-facts-and-test-summary.txt)。实际人工复核和 M2 集成验收分别记录，本次只确认独立技术检查结果。

### Issue DEV-007

M2 通过后，part3 按分工领取 [DEV-007](tasks.md#dev-007)，委托 Codex 在后端接入既有 Git 样本、模型授权和作业存储。组员继续负责桌面和 Git 引擎。服务只发送有来源的净改动、相关影响与选定版本的需求。核对建议时同时检查实际发送范围和影响关系，模型失败时保留 Git 事实。

联调补测了请求内存在但未发送的来源、同一请求重放、AC 变更和服务重启。考虑到处理器按时返回后仍可能排队等数据库锁，写入前再次核对作业状态和截止时间。过期结果重复提交两次均未生成报告。[实现 b1cb329](../evidence/M3/DEV-007/b1cb329.patch) 的 [独立验证](../evidence/M3/DEV-007/verification.md)使用真实 WildFly、PostgreSQL 和本地 HTTP 模型替身。part3 提交[草稿 PR #19](https://github.com/Leoyyc1121/DevCheck/pull/19) 时尚未进行真实建议冒烟和 part4 题集复核。

负责人要求“修正使其符合要求然后合并，保留组员贡献”，并限定在本机输入密钥、只调用一次。Codex 保留两条原提交，复现了跨文件或版本的引用错配和假通过声明。[3916da1](../evidence/M3/DEV-007/3916da1.patch) 收紧校验后，唯一一次真实 DeepSeek 请求得到 INVALID_SUGGESTION。服务保留事实和影响，重启回读一致。因未保留原始回答，无法判定具体违规项。[a9afc15](../evidence/M3/DEV-007/a9afc15.patch) 提供可用引用组合，未放宽校验或重试。最终 119 项常规测试、13 项集成测试通过。JavaFX 成功定位本地替身建议的来源。见[复核证据](../evidence/M3/DEV-007/verification.md#pr-复核)。该次未取得有效真实建议，后续有效建议、题集冻结和负责人决定见 [M3 集成验收](#m3-集成验收)。

### Issue DEV-008

2026-12-14，负责人要求“严格按照项目架构和 issue 的验收要求”，测试通过后推送并提交 PR，说明还差什么。Codex 核对 [#7 工作包](tasks.md#dev-008) 和 M2 放行证据后，沿用原 JavaFX 工作台、DEV-006 引擎和 DEV-004 授权流程。把本地事实、一跳影响与建议分栏，按原始 SHA、工作区快照、所选 AC 版本和归档片段追溯。DEV-007 并行开发，独立阶段采用标明 FIXTURE 的共用响应，保留真实后端调用入口与模式校验。

实施中发现空选条件会被序列化省略，改为显式发送空数组，避免被理解为全选。条件版本核对改为只读 AC 修订。整组回归发现选中草稿后正文偶尔未刷新，改为监听选中索引。另用延迟的 A 项目请求验证 B 的结果不会被覆盖，并在源码已被修改后核对原始第 3 行导入。显式配置的后端即便使用 8080 也不能接收个人密钥。

[初版 e3c9cd6](https://github.com/Leoyyc1121/DevCheck/commit/e3c9cd6be80d59179ca7f42ed4b57d6e479a2612) 通过 56 项独立检查并提交 [PR #20](https://github.com/Leoyyc1121/DevCheck/pull/20)。负责人随后要求“有问题就修正，写好ai文档的复核记录，然后合并到main”。Codex 复现了缺少模式标记仍被接受、单条坏引用阻断历史和返回页面未重查工作区三项问题。[修正 af145c6](https://github.com/Leoyyc1121/DevCheck/commit/af145c6c129dbe3b5f63f28954d9f14f4c34371b) 逐条隔离无效报告、严格核验响应模式并重新核对归档版本。复测确认取消授权和版本变化各发出 0 次作业，授权后仅发 1 次。最终 47 项常规、6 项图形、6 项启动器检查均通过。[复核记录、日志和两份补丁](../evidence/M3/DEV-008/verification.md#pr-复核)已归档。这次使用本地 HTTP 替身，未调用真实模型。负责人指示合并，未代签 part2。后续与 DEV-007 的联调、重试修正和负责人决定见 [M3 集成验收](#m3-集成验收)。

### Issue DEV-009

2026-12-15，负责人要求“完成dev的9-11，然后自己发pr，自己审核合并”，强调“注意要符合要求”。Codex 从 M3 基线补入真实桌面到 REST、数据库和 Maven 的联测，仅以回环服务替代供应商。团队沿用每模块独立 80% 和必需套件零跳过的标准。中文路径造成报告缺失时，改用相对路径。ai 初测 193/257 后增加响应边界与语法反例。

自审定位 Linux 下载和 JavaFX 虚拟列表绘制时序问题，保留原断言后复跑。Windows 和 Linux 各 161 项通过，故障版失败、修复版通过，七项门槛反例全部被拦截。负责人授权技术自审合并，未代签 part1。 [实现 e80b618](https://github.com/Leoyyc1121/DevCheck/commit/e80b618)、[PR #21](https://github.com/Leoyyc1121/DevCheck/pull/21)、[验证与补丁](../evidence/M4/DEV-009/verification.md)。

### Issue DEV-010

2026-12-15，负责人要求 DEV-009 至 011 严格按要求实施并自审合并。Codex 复用 DEV-002 的真实数据源配置与 DEV-008 的外部连接入口，构建独立的 WildFly 和 PostgreSQL 栈。按现有架构仅绑定宿主回环地址，使用专用网络和命名卷，避免与本机 8080 混淆。

自审在新建项目后比对四次完整读回及历史，停库得到 503，恢复后仍可查询。实际启动脚本连接成功，JavaFX 控件读回了仅存在于容器的项目 ID，错误地址可重试。部署没有消耗模型额度。镜像与日志复核未发现本次口令，原分工 part3 的人工复核未代签。 [实现 11a7fa7](https://github.com/Leoyyc1121/DevCheck/commit/11a7fa7)、[PR #22](https://github.com/Leoyyc1121/DevCheck/pull/22)、[验证与补丁](../evidence/M4/DEV-010/verification.md)。

### Issue DEV-011

2026-12-15，负责人要求完成 DEV-009 至 011 并自审合并，明确“同意按 5 元和 16 次双上限执行”。Codex 在预检题集和独立预期后，通过本机遮罩框发起 10 次首答与 6 次追加实验。仅发送本题的公开输入。复核发现 Q02 三次都没有检查整数上限，保留原答及对应遗漏，没有补写或重试。

负责人逐题审阅后答复“已审阅并认可逐题评价，同意原样编译”。使用独立 JDK 21 模块仅做 test-compile，首答编译和来源分别为 10/10。另有三份虚假通过输入全部被拒绝。自审增加离线回放、首答分母检查和历史保护，按四阶段核对补丁与交流。已用完次数，未代签 part4 或预填交付。 [实现 69f7113](https://github.com/Leoyyc1121/DevCheck/commit/69f7113)、[PR #23](https://github.com/Leoyyc1121/DevCheck/pull/23)、[验证与补丁](../evidence/M4/DEV-011/verification.md)。

M5 联调时，part3 用离线评测复核报告中的 16 份历史回答。Codex 发现 DEV-012 更新草稿提示后，回放用新提示校验旧记录，第一条就失败。对照 M3 原文和 M4 候选后，将归档模板与当前模板分开校验，不改原答或评分。73 项离线检查通过，临时改动任一侧均会失败。详见[回放复核](../evidence/M4/DEV-011/replay-check.md)和[补丁 0ba62af](../evidence/M4/DEV-011/0ba62af.patch)。

### Issue DEV-012

2026-12-15，负责人希望丰富 AI 测试分析，要求答辩视频直接录制真实模型调用，继续使用无字幕、无旁白的形式。复核发现此前模型只可选固定句子，说明又藏在证据面板中。改为经授权按需求发送有限的测试观测，在测试事实下分别展示「AI 分析」和「下一步」。保留判定、引用校验和超时回退。负责人限定 6 次调用，失败不自动重试。

负责人复核两份真实草稿后确认原样写入、运行。7 个测试中的 1 个揭示了免运费门槛遗漏等号的问题。三条分析均返回，Git 建议指出了合适的复测金额，但把比较方向说反。视频保留原答和两侧源码，以实际差异为准。详见[录屏复核](../evidence/M5/DEV-012/verification.md)。本轮仅准备功能演示，[完整交付及四人彩排](tasks.md#dev-012)仍待完成。

负责人要求修正 Git 建议方向并移除按需求审查。[`7ca3100`](https://github.com/Leoyyc1121/DevCheck/commit/7ca3100ebc5c7beea8afb697ab7eb3041ed7e1ba) 先拦截了旧实录的错误理由。[`0c27ef2`](https://github.com/Leoyyc1121/DevCheck/commit/0c27ef21bcfbf3d489273b58cc4039e6177a2cc7) 将功能、架构、风险和验证建议合并，模型说明条件成立和不成立的业务含义，Java 按 Git 侧别排序。V4 复录的两份新草稿获负责人授权后原样运行，8 项中仅运费边界按设计失败。3 条真实解释通过校验，首次 Git 分析被方向规则拦截。发现旧规则可能误拦架构变化后，[`b7dfc85`](https://github.com/Leoyyc1121/DevCheck/commit/b7dfc85550b833830e763a3615073db60242ec02) 区分了两类表述。负责人在 6 次额度用完后单独授权 1 次 Git 补录，复核确认前后版本方向正确。详见[真实录屏与检查记录](../evidence/M5/DEV-012/verification.md#v4-真实模型录屏及复核)。
