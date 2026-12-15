# M4 集成验收 · 三项技术亮点与发布候选

2026-12-15，冻结候选 [aa75ae1](https://github.com/Leoyyc1121/DevCheck/commit/aa75ae13e36fb36ba76010755ab1947a54a8740c)。[PR #24](https://github.com/Leoyyc1121/DevCheck/pull/24) 合并至 [8b38e0e](https://github.com/Leoyyc1121/DevCheck/commit/8b38e0e6aa912c259d8d9da6acf54f5f24c94a30)，两者的产品树均为 `6038cbf16d2b9203c93895c99b43f1072658aa49`。本记录和截图在产品冻结后单独归档。

**M4 验收通过，负责人已放行 M5。** 依据 [M4 条件](../../docs/tasks.md#m4) 和 [亮点验收标准](../../docs/tasks.md#m4-的亮点验收证据)。AC-01 至 AC-25 有验证结果，AC-26 至 AC-28 仍有交付工作。

最初在 [1115881](1115881.patch) 跑通[首轮 161 项回归](https://github.com/Leoyyc1121/DevCheck/actions/runs/49432552578)。桌面联调发现一处报告显示错误。[修复补丁](aa75ae1.patch)仅涉及桌面、测试和 CI 最少用例数。重新构建、运行完整 CI、桌面及持久化测试。服务端、部署定义、模型请求和评测输入均无修改，真实模型数据保留原批次和时间。两个补丁均以各提交第一父树为基线，脱敏后用临时 Git 索引重放。

## 候选版检查

| 范围 | 直接证据 | 结果 |
|---|---|---|
| H1 · [DEV-011](DEV-011/verification.md) | [原始批次](DEV-011/attempts/)、[逐题审核](DEV-011/review.md)、[候选版回放](evaluation.txt) | 62 项离线检查通过。原始首答 10/10 编译，来源 10/10，虚假通过拒绝 3/3。|
| H2 · [DEV-009](DEV-009/verification.md) | [候选运行](https://github.com/Leoyyc1121/DevCheck/actions/runs/49434156744)、[日志](ci.txt)、[测试明细](reports.json) | 29 个套件，142 个 Surefire 和 20 个 Failsafe，162 通过，无失败、错误或跳过。|
| H3 · [DEV-010](DEV-010/verification.md) | [部署与桌面记录](checks.txt)、[真实草稿执行](real-test.png) | 重建、重启与故障恢复通过。宿主机读回唯一项目和真实草稿，授权后运行通过。|

### H1 · 模型质量与审核边界

题集清单、来源、oracle、生产提示模板和 SDK 请求结构沿用 M3，按原始顺序重放 10 个首答和 6 个追加回答。三组重复题依次为 Q02、Q05、Q09。负责人已在 DEV-011 编译前核对语义。此次重放未再发送这 16 份请求。Q02 的三份回答均遗漏整数上限，发现分页溢出问题的能力有限。其余题按[评分表](DEV-011/verification.md#首答评分)区分逐值命中和等价边界。编译统计不等同于断言正确率。

非法 JSON、未发送来源、注入、超时、路径越界和伪造“通过”分别由 DraftEvaluationTest、ModelTasksTest、WorkspaceTest 和实际处理器交叉覆盖。三次假通过均为构造的负例，真实 16 份回答没有宣称已执行。系统的 VERIFIED 始终需要真实报告、当前快照和准确映射。

### H2 · 无供应商密钥的全栈回归

GitHub Actions 在 PR #24 触发 quality.yml。Linux、Temurin 21、Maven Wrapper 3.9.11、WildFly 35、PostgreSQL 16、Xvfb 与真实 JavaFX。相同工作流此前也在 [PR 21](https://github.com/Leoyyc1121/DevCheck/pull/21)、[PR 22](https://github.com/Leoyyc1121/DevCheck/pull/22)、[PR 23](https://github.com/Leoyyc1121/DevCheck/pull/23) 通过。真实端到端链路只替换模型 HTTP，另有独立 FIXTURE 反例。被测 demo 用例不计入 162 项产品检查。

| 统计 | core | ai |
|---|---:|---:|
| 生产模块 BRANCH | 149 / 177 | 211 / 257 |
| 覆盖率 | 84.18% | 82.10% |
| 团队门槛 | ≥ 80% | ≥ 80% |

未排除业务类。缺套件、零用例、跳过、两个模块缺 XML、两个模块分别降至 79% 等七项反例全被拦截。AC-REG 的同一个 `demo.PriceTest#rejectsNegative` 对有缺陷版本报 FAILED，修正价格实现后报 VERIFIED，[日志](ci.txt)保留两次 evidenceId。报告只保存用例标识与计数，省略 JVM 属性、环境和控制台原文。

~~~sh
xvfb-run -a -s "-screen 0 1920x1200x24" ./mvnw -B -ntp clean verify -Pcoverage,integration
python3 ci/gate.py
./mvnw -B -ntp -pl devcheck-it -am verify -Pai-evaluation -Ddc.eval.mode=offline
python3 devcheck-it/scripts/score.py
~~~

前两行在 CI 使用独立服务数据库，后两行分别在 Windows 和 WSL Docker 核验，四条命令退出码均为 0。CI 下载包 SHA-256 为 `43988306bbf581e49ac19272586404085c96384fc150b20af3d8f10e75a93b98`，本目录归档解包后的 reports.json。

### H3 · 从新环境到故障恢复

Windows 宿主使用 Temurin 25、JavaFX 21.0.11、Maven 3.9.11。WSL Ubuntu 22.04 使用 Docker Engine 29.1.3 和 Compose 2.40.3，项目名 `devcheck-m4-rc1115881`。从 Git 导出的源码构建，无预建应用镜像。只在宿主回环发布 18081，数据库仅经内部网络访问。随机数据库密码只放在隔离部署目录。完整镜像 ID、健康与业务事件可查[脱敏记录](checks.txt)。

按[部署说明](../../README.md#在独立-compose-项目中部署)准备本机配置。以下命令在专用测试栈执行，冒烟会短暂停库。宿主机按[外部后端说明](../../README.md#使用已运行的后端)指向 `http://127.0.0.1:18081`。复现请用独立项目名、可用端口及空卷。

~~~sh
p=devcheck-m4-rc1115881
docker compose -p "$p" -f deploy/compose.yaml config --quiet
docker compose -p "$p" -f deploy/compose.yaml build --no-cache app
docker compose -p "$p" -f deploy/compose.yaml up --build -d --wait --wait-timeout 180
python3 deploy/smoke.py -p "$p"
~~~

1. 在 1115881 新建网络、应用、数据库与命名卷。构建和启动成功，两个服务均健康。修复后用 aa75ae1 重新执行构建启动，复用了相同的后端构建层和数据卷，应用容器已替换。
2. 最终冒烟退出 0。`proj-cdbda216-206f-4b58-9ebc-0f1d8d0f86ad` 的条件及变更报告，在初建、重建应用、重启数据库、停库恢复四次读取一致。停库期间就绪探针返回 HTTP 503 DOWN。Windows 运行 [DesktopSmoke.java](../../deploy/DesktopSmoke.java) 从 JavaFX REAL 项目列表读到同一个 ID，错误地址显示断开并可重试。
3. 回查之前保存的 Q01 作业和验收结果，与下方两份 JSON 逐字段相同，原 Git 报告仍可查询。以上均使用真实 PostgreSQL 与 Jakarta EE。自动驱动实际工作台控件，人工决定和自动操作分开记录。

### 真实授权与桌面回归

- **模型与人工审核**。负责人另行授权一次 DeepSeek 请求，在本机遮罩框输入密钥。仅使用[公开 Q01](../../fixtures/ai-evaluation/Q01.json)，经容器后端提交一次草稿作业，[作业](Q01.json)成功并返回 REVIEW_REQUIRED。已检查应用日志、移除带密钥容器，在无密钥的新容器恢复同一份[草稿](draft.png)。额外请求独立于 DEV-011 的 16 次，不计入评分。未再次调用模型。
- **写入与执行**。先通过 JavaFX 拒绝，确认没有写文件或执行。负责人查阅 [Q01 代码](Q01.md) 后明确同意在临时项目写入并运行。自动驱动 JavaFX 按授权恢复、写入并映射 `eval.PriceTest#validatesPositiveZeroAndNegativeCents`。审核文本与落盘 SHA-256 都为 `29abb0dcaff5a0c03ecf341bbd6b34ee31e133f6b6e9a086b9e563db6a061971`。Maven 退出 0，[XML](Q01-raw.xml) 记录 1 个测试，对应 5 个断言。回传后 [AC-Q01 判定 VERIFIED](Q01-result.json)，见[界面](real-test.png)。本次用确定性解释，真实模型解释与变更建议分别见 [M2](../M2/acceptance.md) 和 [M3](../M3/acceptance.md)。
- **三态**。在另一个临时 demo 映射负数和零值测试，保留未映射的 AC-ROUND。先取消运行，再授权，首次退出 0 且两项通过。仅在副本把 ZeroTest 的预期 0 改为 1，第二次退出 1。两份 XML 支持[同屏三态](verdicts.png)，AC-ZERO 失败，AC-NEGATIVE 通过，AC-ROUND 缺证。预期失败仅用于校验判定。
- **Git 事实与变更建议**。重建 DEV-006 真实多层 Git 仓库，非法基线被拦截。固定 `aa6401324ab023dd5d74d8faa2da1712fc9806b0`，6 项净变化、1 项抵消、4 项跳过、4 条一跳影响。通过 REST 归档未授权模型的事实并重放相同请求，复用同一作业。JavaFX 读取同一份 `change-1644ef0a-800a-4000-a90b-dcef87bc75fe`，[修复前](history-before.png)有改动却显示无净变化，[修复后](history.png)准确区分。`ChangeReportTest.unrequestedAdviceDoesNotImplyAnEmptyDiff` 修复前退出 1、修复后退出 0。仍拦截未请求却附带建议的结果，空差异分支也做了桌面验证。

## M5 交接

| 输入 | DEV-012 复用位置和边界 |
|---|---|
| 功能和环境 | [README](../../README.md) 的客户端启动、单模块 Java/Maven、JUnit 5、英文手册所需部署及异常路径。[规格](../../docs/spec.md)与[设计](../../docs/design.md)界定了可信目录、明确授权及数据边界。 |
| 两条演示 | 需求修订、源快照、审核测试、人工映射、运行、三态及过期历史用[本次桌面截图](verdicts.png)和 [M2 实录](../M2/acceptance.md)。Git 基线、净变化、一跳影响及带来源建议用[本次事实报告](history.png)与 [M3 实录](../M3/acceptance.md)。标明真实服务、替身和录制时间。 |
| 三项亮点 | 本文 H1 至 H3、DEV-009 至 DEV-011 的独立证据、CI 明细、模型审核和部署日志。模型可能漏测边界，Git 静态分析仅一跳，容器部署限后端与数据库，JavaFX 留在宿主机。 |
| 前四阶段 | [AI4SE 决策](../../docs/decisions.md)、[四阶段审计](DEV-011/verification.md#四阶段证据审计)、[补丁清单](DEV-011/patches.txt)、[本次回归补丁](aa75ae1.patch)。编写英文报告时对应到实际决策、提交、测试结果和限制。 |

[DEV-012 / #11](https://github.com/Leoyyc1121/DevCheck/issues/11) 由 part1 实施、part2 复核。按[工作包](../../docs/tasks.md#dev-012)核对报告七项、幻灯片首页、英文手册、五阶段记录、ZIP 解压复现和四人英语彩排。姓名学号与提交回执只进入受控交付版。若修改产品，重新核验受影响证据。本轮授权已用完。

## 人工决定

2026-12-15，负责人已授权一次额外的真实冒烟，并在查看 Q01 后同意临时写入和运行。Codex 完成自动化检查和技术复核。负责人审阅本记录后确认“我已审阅，以负责人复核替代本次四人确认，放行 M5”。本次决定仅适用于 M4。未记录为四人分别签核，M5 的四人复核及英文彩排要求保留。

## 28 条 AC 对照

以下每行均对应 aa75ae1。DEV 列给出工作包。前 22 条对照本次 [CI 日志](ci.txt) 和 [29 个套件](reports.json)，保留 [DEV-009 独立检查时的快照](DEV-009/verification.md)。交付条目继续由 DEV-012 负责。

| 条件 | DEV | 可复查的用例或步骤 | 本次范围 | 依据 |
|---|---|---|---|---|
| AC-01 | 003 | 工作台 workflow 空目录拒绝，补入 demo 后进入 | 通过 | [候选套件](reports.json)、[联调](checks.txt) |
| AC-02 | 003/006 | WorkspaceTest.scopeAndSensitiveContent 和 GitFactsTest.ac02 检查越界、敏感与不可读 | 通过 | [候选套件](reports.json) |
| AC-03 | 002/003 | DevCheckPlatformIT.ac03AndAc04 与 realWorkflow 检查重复、编辑和历史 | 通过 | [候选套件](reports.json)、[联调](checks.txt) |
| AC-04 | 002/005/007/008 | RunEvidenceFlowTest.concurrentMappingEdit、快照冲突与历史绑定 | 通过 | [候选套件](reports.json)、[联调](checks.txt) |
| AC-05 | 004/007 | ModelTasksTest.draftRequiresExactBindingsAndShape，畸形 JSON 拒绝 | 通过 | [候选套件](reports.json) |
| AC-06 | 004/007 | 同一草稿用例和 ChangeAdviceTest 核对未发送来源 | 通过 | [候选套件](reports.json) |
| AC-07 | 003/004 | realWorkflow 撤销、授权、拒绝均检查无写入，模型仅收一次 | 通过 | [候选套件](reports.json)、[联调](checks.txt) |
| AC-08 | 003/008 | WorkspaceTest.approvalIsScopedAndOneShot、staleApprovalAndTimeout 核验过期与覆盖 | 通过 | [候选套件](reports.json) |
| AC-09 | 003 | WorkspaceTest.processTreeAndSourceChanges、controlledExecutionAndCancellation | 通过 | [候选套件](reports.json) |
| AC-10 | 003/005 | SurefireParserTest 与 WorkspaceTest.realMavenAndCompileFailure 检查残留、外部实体与真实 XML | 通过 | [候选套件](reports.json) |
| AC-11 | 003/005 | EvidenceEngineTest 精确键、缺失、相似名和重复键 | 通过 | [候选套件](reports.json)、[联调](checks.txt) |
| AC-12 | 005/008 | EvidenceFlowIT 三态与 WorkbenchIT.workflow 三种视图 | 通过 | [候选套件](reports.json)、[联调](checks.txt) |
| AC-13 | 004/005/007 | ModelTasksTest.explanationsAreBoundToCommittedFacts 拒绝反向结论 | 通过 | [候选套件](reports.json) |
| AC-14 | 006/007/008 | GitFactsTest.ac14 固定提交及分支前移，工作台拒绝非法分支 | 通过 | [候选套件](reports.json)、[联调](checks.txt) |
| AC-15 | 006 | GitFactsTest.ac15、重建固定仓库对照独立 JSON | 通过 | [候选套件](reports.json)、[联调](checks.txt) |
| AC-16 | 006/007/008 | GitFactsTest.ac16、ChangeFlowIT、changeWorkbench 一跳影响与归档引用 | 通过 | [候选套件](reports.json)、[联调](checks.txt) |
| AC-17 | 002/007/008 | DevCheckPlatformIT.ac17、ChangeFlowIT 重启后重查历史 | 通过 | [候选套件](reports.json)、[联调](checks.txt) |
| AC-18 | 002/003/004/007/008 | DevCheckPlatformIT.ac18 与 WorkbenchIT 隔离超时及界面取消 | 通过 | [候选套件](reports.json) |
| AC-19 | 002/009 | DevCheckPlatformIT.ac19、BoundedJobAndAtomicRollbackTest 检查幂等、回滚和事务 | 通过 | [候选套件](reports.json)、[联调](checks.txt) |
| AC-20 | 003/004/007/008/010/011 | ModelProbeTest、DraftFlowIT、externalChangeSubmissionRequiresFreshApproval | 通过 | [候选套件](reports.json)、[联调](checks.txt) |
| AC-21 | 009 | 七次反例和两模块 BRANCH 见 ci.txt | 通过 | [候选套件](reports.json) |
| AC-22 | 005/008/009 | EvidenceFlowIT.plantedRegression、realWorkflow、changeWorkbench，见 checks.txt | 通过 | [候选套件](reports.json)、[联调](checks.txt) |
| AC-23 | 011/012 | 冻结题 10+6，人工评价及原样编译 | 通过 | [逐题](DEV-011/verification.md) 和 [回放](evaluation.txt) |
| AC-24 | 010/012 | 从零部署，JavaFX 按唯一 ID 读回 | 通过 | [部署验证](checks.txt) |
| AC-25 | 010/012 | 重建 app、重启与停用 db 后读回 | 通过 | [部署验证](checks.txt) |
| AC-26 | 012 | 最终 ZIP 解压、核对英文 PDF 和源码 | M5 待核验 | [DEV-012](../../docs/tasks.md#dev-012) |
| AC-27 | 011/012 | 五阶段活动、检查路径与补丁核对 | 前四阶段已核对，交付待 M5 | [阶段审计](DEV-011/verification.md#四阶段证据审计) |
| AC-28 | 012 | 四人英文限时演示和答辩 | M5 待核验 | [DEV-012](../../docs/tasks.md#dev-012) |
