# DEV-009 · 测试与技术复核

2026-12-15，M3 基线 6eca767。Windows 版 8dedb5f 使用 Temurin 25.0.4.1、Maven Wrapper 3.9.11，独立 PostgreSQL 16、WildFly 35.0.1。Linux 版 e80b618 以 Java 21、PostgreSQL 16、Xvfb 运行相同检查。两边均为 141 个 Surefire、20 个 Failsafe，161 通过，失败、错误与跳过均为零。demo 内的 Maven 用例只作输入。独立评测 profile 输出不计入本包。

## 复现

先按 README 准备独立测试库，设置 DEV_CHECK_DB_URL、DEV_CHECK_DB_USER、DEV_CHECK_DB_PASSWORD，保持 8080、18080 和管理端口空闲。不要在生产库运行。清除模型配置。Windows 运行以下两行，Linux 首行替换为 `xvfb-run -a -s "-screen 0 1920x1200x24" ./mvnw -B -ntp clean verify -Pcoverage,integration`。

~~~powershell
.\mvnw.cmd -B -ntp clean verify "-Pcoverage,integration"
python ci/gate.py
~~~

[Windows 输出](windows.txt)、[各套件与用例清单](reports.json)、[Linux 输出](ci.txt)、[Actions](https://github.com/Leoyyc1121/DevCheck/actions/runs/49429019786) 的构建与门槛进程均退出 0。模型 HTTP 使用本机替身。RealWorkbenchIT 启动 JavaFX、真实后端和数据库，核验取消不请求、授权只调用一次、拒绝不写入，再提交真实 Maven 报告，确认缺测试仍判证据不足。另保留六项带 FIXTURE 和延迟对端的图形检查。GitFactsTest 九项实际创建仓库，覆盖 EOL、删除、重命名、抵消、不可读、注释和静态导入等。

| 环境 | [core](core-jacoco.xml) | [ai](ai-jacoco.xml) |
|---|---:|---:|
| Windows | 149/177，84.18% | 212/257，82.49% |
| Linux | 149/177，84.18% | 211/257，82.10% |

JaCoCo 0.8.14 使用各自生产模块全部 BRANCH，不排除业务类，不合并平均。其余模块参与套件门槛，不套用这两个百分比要求。XML 移除会话主机名，测试报告仅保存用例名及计数，CI 不上传系统属性、输出流或供应商密钥。缺必需套件、零用例、跳过、两份 XML 各自缺失或各自降到 79% 均被拒绝。CI 仅支撑 H2。

## PR 自审与修复

同一 demo.PriceTest#rejectsNegative 在注入价格缺陷时 FAILED，修复后 VERIFIED，见两份输出。中文路径曾导致覆盖数据写错目录，现用相对路径。补测前 ai 193/257，增加错误密钥回显、过大响应、无效路径及不可执行单元后达标。首次 [CI](https://github.com/Leoyyc1121/DevCheck/actions/runs/49427700367) 下载失败，增加镜像回退。第二轮 [Linux 失败](https://github.com/Leoyyc1121/DevCheck/actions/runs/49428134883) 在 WorkbenchIT:488，异步列表已更新但虚拟单元尚未渲染。改为限时等待同一“侧别未知”链接，保留原语义，后续全绿。检查了依赖均限测试范围、隔离 JavaFX JVM、CI 只读权限和脱敏白名单。技术自审不代签 part1。补丁 [实现](8dedb5f.patch)、[下载回退](b49034e.patch)、[渲染等待](e80b618.patch) 均通过独立索引重放。

## 28 条 AC 独立检查快照

责任编号为 DEV。前 22 行的路径指向同名套件，均以 e80b618 远端复测为准。后续包和交付状态按本次检查点冻结，M4 需在同一候选版重新归档。

| AC | DEV | 用例或步骤 | 结果与版本 | 证据或待补位置 |
|---|---|---|---|---|
| AC-01 | 003 | 工作台 workflow 空目录拒绝，补入 demo 后进入 | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-02 | 003/006 | WorkspaceTest.scopeAndSensitiveContent 和 GitFactsTest.ac02 检查越界、敏感与不可读 | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-03 | 002/003 | DevCheckPlatformIT.ac03AndAc04 与 realWorkflow 检查重复、编辑和历史 | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-04 | 002/005/007/008 | RunEvidenceFlowTest.concurrentMappingEdit、快照冲突与历史绑定 | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-05 | 004/007 | ModelTasksTest.draftRequiresExactBindingsAndShape，畸形 JSON 拒绝 | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-06 | 004/007 | 同一草稿用例和 ChangeAdviceTest 核对未发送来源 | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-07 | 003/004 | realWorkflow 撤销、授权、拒绝均检查无写入，模型仅收一次 | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-08 | 003/008 | WorkspaceTest.approvalIsScopedAndOneShot、staleApprovalAndTimeout 核验过期与覆盖 | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-09 | 003 | WorkspaceTest.processTreeAndSourceChanges、controlledExecutionAndCancellation | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-10 | 003/005 | SurefireParserTest 与 WorkspaceTest.realMavenAndCompileFailure 检查残留、外部实体与真实 XML | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-11 | 003/005 | EvidenceEngineTest 精确键、缺失、相似名和重复键 | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-12 | 005/008 | EvidenceFlowIT 三态与 WorkbenchIT.workflow 三种视图 | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-13 | 004/005/007 | ModelTasksTest.explanationsAreBoundToCommittedFacts 拒绝反向结论 | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-14 | 006/007/008 | GitFactsTest.ac14 固定提交及分支前移，工作台拒绝非法分支 | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-15 | 006 | GitFactsTest.ac15、重建固定仓库对照独立 JSON | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-16 | 006/007/008 | GitFactsTest.ac16、ChangeFlowIT、changeWorkbench 一跳影响与归档引用 | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-17 | 002/007/008 | DevCheckPlatformIT.ac17、ChangeFlowIT 重启后重查历史 | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-18 | 002/003/004/007/008 | DevCheckPlatformIT.ac18 与 WorkbenchIT 隔离超时及界面取消 | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-19 | 002/009 | DevCheckPlatformIT.ac19、BoundedJobAndAtomicRollbackTest 检查幂等、回滚和事务 | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-20 | 003/004/007/008/010/011 | ModelProbeTest、DraftFlowIT、externalChangeSubmissionRequiresFreshApproval | 代码通过 · e80b618，部署和评测待 part2/3 | [套件](reports.json) · [CI](ci.txt) |
| AC-21 | 009 | 七次反例和两模块 BRANCH 见 ci.txt | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-22 | 005/008/009 | EvidenceFlowIT.plantedRegression、realWorkflow、changeWorkbench，见 windows.txt | 通过 · e80b618 | [套件](reports.json) · [CI](ci.txt) |
| AC-23 | 011/012 | 冻结题 10+6，人工评价及原样编译 | 待核验 · part3 / M4 | ../DEV-011/verification.md |
| AC-24 | 010/012 | 从零部署，JavaFX 按唯一 ID 读回 | 待核验 · part2 / M4 | ../DEV-010/verification.md |
| AC-25 | 010/012 | 重建 app、重启与停用 db 后读回 | 待核验 · part2 / M4 | ../DEV-010/verification.md |
| AC-26 | 012 | 最终 ZIP 解压、核对英文 PDF 和源码 | 待核验 · 全组 / M5 | docs/decisions.md 与 evidence/M5/ |
| AC-27 | 011/012 | 五阶段活动、检查路径与补丁核对 | 待核验 · part3 / M4 与全组 M5 | docs/decisions.md 与 evidence/M5/ |
| AC-28 | 012 | 四人英文限时演示和答辩 | 待核验 · 全组 / M5 | docs/decisions.md 与 evidence/M5/ |
