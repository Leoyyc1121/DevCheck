# DEV-005 独立验证记录 · 真实测试证据解析与确定性验收引擎

状态：独立检查完成，待 PR 复核（`part1`）与 M2 集成验收。
日期：2026-12-14（UTC+8） · 实施：`part4` 分支 `feature/dev-005-evidence-engine`，从 `main` `9176128` 创建。
实现提交：[2787fec](https://github.com/Leoyyc1121/DevCheck/commit/2787fecb896f594cdc03f7c074b06a60a2cd123e)（分支内提交，PR 合并后进入 main） · [变更补丁](2787fec.patch)

## 范围与改动

在 `devcheck-core` 实现 Surefire 安全解析与确定性证据判定，并在 `devcheck-server` 以生产适配器接入既有运行上传管线（`TestRunRepository` 的事务、幂等与解释流程未改动）。修改文件：

- `devcheck-contracts/src/main/java/edu/devcheck/contracts/DevCheckStates.java`：`EvidenceReason` 追加 `DUPLICATE_KEY`（仅追加枚举值，`reasonCodes` 在 OpenAPI 中为开放字符串数组，契约不做破坏性变更）。
- `devcheck-core/pom.xml`、根 `pom.xml`（新模块）、`devcheck-server/pom.xml`（依赖）。
- `devcheck-core/src/main/java/edu/devcheck/core/SurefireParser.java`：安全解析（禁 DOCTYPE/外部实体、单报告 10 MiB、路径必须项目相对、SHA-256 必须与上传内容一致），覆盖 pass/failure/error/skipped，保留 testcase 原文与套件时间戳。
- `devcheck-core/src/main/java/edu/devcheck/core/EvidenceEngine.java`：按 design.md「验收判定顺序」实现。先整次运行校验（快照/测试摘要冲突 → `SNAPSHOT_CHANGED`；非 `FINISHED`/不完整/编译失败/超时 → 对应原因；无报告 → `NO_REPORT`），再逐 AC 判定：非空映射、必需 key 唯一命中 failure/error → `FAILED`（同时列出缺失/跳过/重复原因）；重复 key 一律 `NEEDS_EVIDENCE`（`DUPLICATE_KEY`，不择一）；缺映射 → `NO_MAPPING`；全部唯一 pass 且版本匹配 → `VERIFIED`；suite 时间戳明显早于本次运行 → `STALE`（容差 ±10 分钟，仅在两时间戳均存在时生效）。非零退出码本身不决定任何 AC；未映射失败不改变已映射 AC。
- `devcheck-server/src/main/java/edu/devcheck/server/spi/CoreRunEvaluationAdapter.java`：生产适配器，非法上传映射为 400 `INVALID_INPUT`，判定完全独立于模型。
- `devcheck-server/src/main/java/edu/devcheck/server/spi/AnalysisHandlerRegistry.java`：默认生产启动注册确定性处理器；脚本测试处理器模式保持不变；`devcheck.run.disabled` 可隔离缺处理器部署以验证 503 守卫。
- `devcheck-server/src/main/java/edu/devcheck/server/support/ServerConfig.java`：`runHandlerDisabled()`（`devcheck.run.disabled` / `DEV_CHECK_RUN_DISABLED`）。
- 测试：`devcheck-core` 新增 `SurefireParserTest`（10）与 `EvidenceEngineTest`（19）；`devcheck-server` 新增 `RunEvidenceFlowTest`（7），改写 `VersionedStorageAndRestContractTest` 的 `/runs` 守卫段（默认部署改为确定性评价 + 隔离部署 503）与 `BoundedJobAndAtomicRollbackTest` 的运行幂等载荷（真实 XML + 真实哈希）；`devcheck-it` 新增 `EvidenceFlowIT`（3），改写 `DevCheckPlatformIT` 的 `/runs` 与重启守卫段；`devcheck-desktop` 的 `WorkbenchIT` `/runs` 分支更新为确定性判定断言。`devcheck-it/pom.xml` 增加 `devcheck-local`（test）与 `dc.maven.home`。

## 环境

Linux x64（隔离工作环境）、Temurin JDK 21.0.13.1+2、Maven Wrapper 3.9.11、WildFly 35.0.1.Final、PostgreSQL 16.2（独立实例，未使用 Docker/Compose，环境变量 `DEV_CHECK_DB_URL/USER/PASSWORD` 注入）、真实 Maven 运行被测 `demo`（JUnit 5.13.4 / Surefire 3.5.4）。工作区为挂载盘，`devcheck-it` 以 `-Dwildfly.unpack.dir`、`-Ddevcheck.it.runtime.dir` 指向本机快速目录；Windows 复验按 README 默认路径执行。

## 独立检查（本包范围）

命令从仓库根目录执行，2026-12-14 实际运行：

1. `mvnw -B -ntp -pl devcheck-core,devcheck-local -am test` → 退出码 0。contracts 11 项、`devcheck-core` 29 项（`SurefireParserTest` 10、`EvidenceEngineTest` 19）、`devcheck-local` 17 项，失败/错误/跳过均为 0。日志摘要见 [checks.txt](checks.txt)。
2. `mvnw -B -ntp -pl devcheck-server test -Dtest='OpenApiAndDtoValidationTest,VersionedStorageAndRestContractTest,BoundedJobAndAtomicRollbackTest,RunEvidenceFlowTest'` → 退出码 0，23 项通过（Bounded 7、OpenApi 5、RunEvidenceFlow 7、Versioned 4），覆盖全部服务端测试类。
3. `mvnw -B -ntp -pl devcheck-it -am verify -Pintegration -Dit.test=EvidenceFlowIT` → 退出码 0，3 项通过（49.5 s）：真实 Maven 运行 `demo` → 上传 → 真实 WildFly/PostgreSQL 判定。
4. 回归确认：`-Dit.test=DevCheckPlatformIT` 8 项通过（82.4 s，含新增 `/runs` 确定性评价、隔离部署 503 守卫与重启后判定读回）；`-Dit.test=DraftFlowIT` 1 项通过（41.8 s）。
5. Windows 原生复验（实施人本机，2026-12-14）：Windows 11 + Temurin 21.0.13.102 + Maven Wrapper，`.\mvnw.cmd -B -ntp -pl devcheck-core,devcheck-server -am test` → BUILD SUCCESS，退出码 0，1 分 28 秒；contracts、core、ai、server 全部 SUCCESS，server 23 项（失败/错误/跳过 0）。

## 判定用例对照

`EvidenceEngineTest`、`RunEvidenceFlowTest` 与 `EvidenceFlowIT` 覆盖以下场景（判定不受模型回复影响；解释缺失/非法引用回退确定性文案）：

| 场景 | 期望 | 覆盖位置 |
| --- | --- | --- |
| 同一次真实运行给出三态 | 三个 AC 分别 VERIFIED / FAILED / NEEDS_EVIDENCE，逐条附原因、映射版本与证据 ID | EvidenceFlowIT#oneRealMavenRun…；RunEvidenceFlowTest |
| 明确失败 + 必需项缺失 | FAILED，原因同时含 `TEST_FAILED` 与 `MISSING_TEST` | EvidenceEngineTest |
| 重复 key（一 pass 一 failure） | NEEDS_EVIDENCE `DUPLICATE_KEY`，不择一 | EvidenceEngineTest、RunEvidenceFlowTest（跨报告重复） |
| 只有 skipped | NEEDS_EVIDENCE `SKIPPED` | EvidenceEngineTest |
| 相似名称不命中 | 仅精确 key 生效，变体名 → `MISSING_TEST` | EvidenceEngineTest |
| 参数化测试名 | 原样保留并可精确命中 | EvidenceEngineTest、SurefireParserTest |
| 过期 XML（残留旧报告） | NEEDS_EVIDENCE `STALE`，不生成 testcase 证据行 | EvidenceEngineTest、RunEvidenceFlowTest |
| 摘要被改（XML 与 sha256 不符） | 上传 400 `INVALID_INPUT`，不落任何运行/证据/报告行 | SurefireParserTest、VersionedStorageAndRestContractTest、RunEvidenceFlowTest |
| 未完成运行 / 编译失败 / 超时 / 取消 | 全部 AC 为 NEEDS_EVIDENCE，残留 failure 不判 FAILED | EvidenceEngineTest、RunEvidenceFlowTest |
| 运行中源码/测试摘要变化 | `SNAPSHOT_CHANGED` | EvidenceEngineTest |
| 非零退出码但映射测试通过 | 该 AC 仍 VERIFIED（无关失败不推翻） | EvidenceEngineTest |
| XXE / DOCTYPE / 非 Surefire 根 / 越界路径 | 上传拒绝（400） | SurefireParserTest |
| 同 runId 同内容重放 | 返回原报告，不重复写证据，不重复调用解释 | BoundedJobAndAtomicRollbackTest、RunEvidenceFlowTest、EvidenceFlowIT |
| 同 runId 异内容 | 409 `SNAPSHOT_CONFLICT` | 同上 |
| 解释 Provider 抛异常 / 返回未知证据 ID | 判定不变，保留确定性文案 | BoundedJobAndAtomicRollbackTest、RunEvidenceFlowTest |
| 解释不可用（无模型授权） | 报告含确定性文案，状态不受影响 | EvidenceFlowIT |
| 故障→修复：同一回归测试先失败后通过 | 两次真实 Maven 运行、同一测试：FAILED → VERIFIED，历史报告冻结 | EvidenceFlowIT#plantedRegressionFailsThenPasses… |
| 隔离部署（`devcheck.run.disabled`） | POST /runs 返回 503 `NOT_IMPLEMENTED`，其余处理器不受影响 | VersionedStorageAndRestContractTest、DevCheckPlatformIT（重启段） |

## 独立检查与集成检查的区别

- 本记录为 `DEV-005` 独立检查：使用真实 PostgreSQL 16 与真实 WildFly 35、真实 Maven/Surefire 运行，但数据库为独立实例而非 M4 容器；解释 Provider 使用替身/无授权路径（真实模型解释属 DEV-004，已在 `main` 合并，本包不以其为前置）。
- 桌面侧 `WorkbenchIT` 的 `/runs` 分支已更新为断言确定性判定（REAL 模式该次运行缺少必需 key → NEEDS_EVIDENCE），本环境（无桌面）仅编译验证；需在 Windows 桌面环境实际执行，列入未验证项。
- M2 集成关口（真实 AI→桌面→Maven→证据闭环、候选版本统一复跑）由 part1 组织的 Milestone 验收执行，本记录不代表该关口结论。

## 未验证项

- `WorkbenchIT` REAL 模式 `/runs` 分支未在本环境执行（需 Windows JavaFX 桌面；主分支此前证据见 [M1 桌面复核](../M1/DEV-003/verification.md)）。
- 集成测试（`EvidenceFlowIT`、`DevCheckPlatformIT`、`DraftFlowIT`）在 Linux 环境执行；Windows 原生复验覆盖 contracts/core/ai/server 测试组，IT 的 Windows 复跑列入 M2 关口。
- 未使用 `deploy/compose.dev.yaml` 启动数据库（M2 关口/DEV-010 范围）。
- 真实模型解释的真实性验证属 DEV-004/DEV-011；本包只保证解释失败不改变判定。

## 交接

- M3/M4 可直接获得不可被模型覆盖的真实 AC 状态、原因码、证据 ID 与历史（`acceptance_reports` / `test_evidences` 表）。
- 后续所有 `/runs` 依赖方：默认生产部署已注册确定性处理器；平台/桌面替身检查仍仅在显式 `DEV_CHECK_TEST_HANDLERS=enabled` 下使用脚本处理器。
