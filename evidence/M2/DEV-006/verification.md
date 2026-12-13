# DEV-006 独立验证记录 · Git 工作区差异与可追溯影响事实引擎（契约 0.3）

日期为 `2026-12-13`（独立质量门禁复测完成于 `2026-12-13T18:48:28+08:00`）。工作范围为 Milestone M2 工作包 [DEV-006](../../../docs/tasks.md#dev-006)（[GitHub #5](https://github.com/Leoyyc1121/DevCheck/issues/5)，实施角色 `part2`，待复核角色 `part3`）。

以下第 1 至 6 节保留 part2 初次交付时的检查范围和结论。后续发现的缺陷、修正和最终复测见 [PR 14 修正复核](#pr-14-修正复核)。

## 1. 验证环境与版本信息

| 项目 | 实际记录 |
| --- | --- |
| Git 分支与实现提交 | `feature/dev-006-git-impact-engine`（基准 `main` `8cc851a`；实现提交 `44b462fee8e4c4b0b6f90ec769d842fe19782c22`，导出补丁 [44b462f.patch](44b462f.patch)，已推送 `origin/feature/dev-006-git-impact-engine` 并开启 [PR #14](https://github.com/Leoyyc1121/DevCheck/pull/14)） |
| 操作系统 | macOS `26.5.1`（`Build 25F80`, `aarch64`） |
| JDK | Oracle JDK `25.0.4.1+1-LTS-5`（`JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home`，编译目标 `--release 21`） |
| 构建工具 | Apache Maven `3.9.11`（通过 `./mvnw`） |
| Git 版本 | `git version 2.50.1 (Apple Git-155)` |
| 脱敏与隔离说明 | 临时多层 Git 样本仓库仅在 `@TempDir` 或 `target/` 下以固定虚拟身份 `fixture@devcheck.invalid` 和固定 UTC 时间重建，`fixtures/git/` 目录零嵌套 `.git`；敏感排除文件仅在本地按原因计数，协议 JSON、样本与日志零明文凭据、密钥或宿主机个人路径 |

## 2. 实际执行命令、退出码与测试统计

脱敏后的完整测试明细与多层 Git 事实逐项转储见 [git-facts-and-test-summary.txt](git-facts-and-test-summary.txt)。

| 序号 | 实际执行命令 | 退出码 | 测试统计与关键输出 |
| --- | --- | --- | --- |
| 1 | `JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B -ntp -pl devcheck-local,devcheck-contracts -am test` | `0` | `BUILD SUCCESS`（`17.977 s`）。Surefire 共运行 **24** 项测试（`devcheck-contracts` **10** 项：`ContentHashesTest` 1、`ContractSmokeTest` 3、`ChangeContract03Test` 6；`devcheck-local` **14** 项：`GitFactsTest` 6、`WorkspaceTest` 8），失败 `0`、错误 `0`、跳过 `0`。 |
| 2 | `JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B -ntp test` | `0` | `BUILD SUCCESS`。全仓 Reactor 共运行 **55** 项常规单元与契约测试（`devcheck-contracts` 10、`devcheck-server` 14、`devcheck-it` 8、`devcheck-local` 14、`devcheck-desktop` 9），失败 `0`、错误 `0`、跳过 `0`；在不修改服务端与桌面端生产类的前提下确认 `0.3.0` 契约完全向后兼容 `0.2`。 |
| 3 | `JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home/bin/java -cp "devcheck-local/target/classes:devcheck-contracts/target/classes:$HOME/.m2/repository/com/fasterxml/jackson/core/jackson-databind/2.20.1/jackson-databind-2.20.1.jar:$HOME/.m2/repository/com/fasterxml/jackson/core/jackson-core/2.20.1/jackson-core-2.20.1.jar:$HOME/.m2/repository/com/fasterxml/jackson/core/jackson-annotations/2.20/jackson-annotations-2.20.jar" edu.devcheck.local.GitFixtureBuilder --verify fixtures/git` | `0` | 独立进程在临时目录重新初始化真实多层与干净基准 Git 仓库并重算 `ChangeJob`，输出 `VERIFIED: Reconstructed Git fixtures match committed JSON payloads 100%.` |

## 3. 四层 Git 变化来源与基准至工作树净结果对照

多层样本仓库在锁定 `main` 初始提交 `baselineCommitSha = aa6401324ab023dd5d74d8faa2da1712fc9806b0` 后继续提交推进至 `HEAD = d42d8de21746226404ee269c177e781fa8b66810`，工作区当前文本清单摘要为 `workingTreeSnapshotId = 8515e6fdc4e687118f3aadd1ce4a79bb27722289a07b6e8591e70581c5423c9b`（对照预期见 [expected-oracle.json](../../../fixtures/git/expected-oracle.json) 与 [change-job-request.json](../../../fixtures/git/change-job-request.json)）。

| 样本路径（及 `oldPath`） | 四层变化轨迹（`ChangeSet.layerPaths`） | 基准→工作树净状态 | `skipReason` / 侧别片段（`side`） | 影响与上传边界 |
| --- | --- | --- | --- | --- |
| `src/main/java/demo/pricing/PriceService.java` | `[COMMITTED]`（基准后已提交，`git diff HEAD` 无法看见） | `MODIFIED`（`chg-fc2438e3138c`） | `BASELINE` + `WORKTREE`（2 份片段） | 触发 `OrderService`、`InvoiceCalculator`、`PriceServiceTest` 3 条 1-hop 影响边 |
| `src/main/java/demo/pricing/TaxRounding.java` | `[COMMITTED, UNSTAGED]`（基准后提交修改，工作区未暂存还原为基准字节） | `NO_NET_CHANGE`（`chg-2677f737e0d0`） | 无净差异片段（`sourceRefs: []`） | 保留两层抵消事实，**不计入当前有效改动**，不触发 `TaxConsumer.java` 影响边 |
| `src/main/java/demo/pricing/DiscountRule.java` | `[STAGED, UNSTAGED]`（暂存改为 `25` 后又被工作区未暂存改为 `15`） | `MODIFIED`（`chg-4c067ea0e463`） | `BASELINE`（`20`）+ `WORKTREE`（`15`） | 保留两层来源，净差异精确比较基准与最终工作树 |
| `src/main/java/demo/pricing/CouponPolicy.java`（`oldPath`: `src/main/java/demo/legacy/LegacyCoupon.java`） | `[STAGED]`（暂存重命名并改包） | `RENAMED`（`chg-c24e141ea54a`） | `BASELINE`（旧路径）+ `WORKTREE`（新路径） | 触发引用旧类型 `demo.legacy.LegacyCoupon` 的 `CouponCheckout.java` 1-hop 影响边 |
| `src/main/java/demo/legacy/ObsoleteAudit.java` | `[UNSTAGED]`（工作区删除已跟踪文件） | `DELETED`（`chg-5624dad20a10`） | `BASELINE`（定位基准原文） | 不在当前 `workingTreeSnapshotId` 清单内，删除事实与基准片段完整保留 |
| `src/main/java/demo/pricing/PromotionBanner.java` | `[UNTRACKED]`（工作区新增未跟踪 Java record） | `ADDED`（`chg-4cd5fb9570db`） | `WORKTREE`（定位工作区新文件） | 计入 `workingTreeSnapshotId` 与净新增事实 |
| `src/main/resources/application.properties` | `[UNSTAGED]`（配置文件未暂存修改） | `MODIFIED`（`chg-f1a69182afc1`） | `BASELINE` + `WORKTREE` | 仅记录直接配置变化事实与本地有限线索，**零伪造 Java 调用/import 影响边** |
| `src/main/resources/logo.bin` | `[UNTRACKED]` | `SKIPPED`（`chg-c865aedc1d4d`） | `skipReason = BINARY`，`sourceRefs: []` | 识别二进制字节头并说明跳过原因 |
| `docs/oversize-report.txt` | `[UNTRACKED]` | `SKIPPED`（`chg-51371bc4b8b9`） | `skipReason = OVERSIZE`（> 256 KiB），`sourceRefs: []` | 超出单文件 256 KiB 上限，明确记录跳过原因 |
| `src/main/resources/external-link` | `[UNTRACKED]` | `SKIPPED`（`chg-fffa1b96bdb4`） | `skipReason = SYMLINK`，`sourceRefs: []` | `NOFOLLOW_LINKS` 拦截符号链接，不跟随越界目标 |
| `target` | `[UNTRACKED]` | `SKIPPED`（`chg-45c03cc3148c`） | `skipReason = EXCLUDED`，`sourceRefs: []` | 构建输出目录归入非敏感排除项跳过 |
| 敏感文件（`.env`、含密钥文本的配置文件、`*.pem`/`*.jks`/`settings.xml`） | 仅本地扫描拦截 | **不生成线上 `ChangeFact`** | 仅本地 `localSensitiveExcludedCounts` 计数（样本 `ENV_FILE=1, SECRET_CONTENT=1`；单测 `CREDENTIAL_FILE=3`） | **严禁上传路径或内容**，线上 JSON 子串扫描验证零泄漏 |

## 4. AC 与 DEV-006 完成条件逐项核验

| 检查项 / AC | 验证方法与测试入口 | 实测观察结果 | 结论 |
| --- | --- | --- | --- |
| **AC-14** · 完成条件 1、5：本地分支固定 `baselineCommitSha`、非法引用拒绝与分支推进锚定 | `GitFactsTest#ac14BranchResolutionPinnedShaAfterBranchAdvancesAndBoundaryRejections`、`WorkspaceTest#realGitBranch` | `GitAnalyzer.resolveBaseline` 复用 `GitBoundary` 将本地 `main` 解析为固定 40 位小写十六进制 SHA；空目录、非 Git Maven 目录、多模块/子目录、空引用、以 `-` 开头的参数注入（`--upload-pack=...`）、不存在分支、修订表达式（`main~1`、`HEAD^`、`HEAD`）及未知 SHA 均确定性抛出 `INVALID_INPUT`；锁定 `baselineCommitSha` 后 `main` 新增提交推进，按原 `baselineCommitSha` 比较仍准确返回已提交差异，空差异工作区返回 0 项净改动。 | 通过 |
| **AC-15** · 完成条件 2、3、7：四层变化与基准→工作树净结果分离、`NO_NET_CHANGE` 与重命名降级 | `GitFactsTest#reconstructsFixturesDeterministicallyMatchesOracleCommittedJsonAndOpenApi03`、`GitFactsTest#ac15StagedThenDeletedCancellationCommittedRevertedInIndexDiskRenameAndDeleteAddFallback` | 独立采集 `COMMITTED`（`baseline -> HEAD`）、`STAGED`（`HEAD -> index`）、`UNSTAGED`（`index -> worktree`）和 `UNTRACKED` 四层；已提交后在工作区或暂存区还原（`TaxRounding.java`）、暂存新文件后在工作区删除（`EphemeralDraft.java`）均输出 `NO_NET_CHANGE` 并保留各自参与层；暂存后被工作区覆盖（`DiscountRule.java`）保留 `[STAGED, UNSTAGED]` 并输出真实净 `MODIFIED`；覆盖 `ADDED`/`MODIFIED`/`DELETED`/`RENAMED`（含未执行 `git mv` 的高相似度磁盘重命名配对），无法配对的删除与无关新增安全降级为 `DELETED` + `ADDED`，不漏任何文件。 | 通过 |
| **AC-02** · 完成条件 3、5、7：越界/链接拦截、`SKIPPED` 必填 `skipReason`、不可读文件保护与敏感项零外发 | `GitFactsTest#ac02UnreadableNeverDisguisedAsDeletedCredentialExclusionsAndLargeSnippetTruncation`、`GitFactsTest#ac14BranchResolutionPinnedShaAfterBranchAdvancesAndBoundaryRejections` | 符号链接仓库根目录、`../outside.java`、绝对路径、`.git/config`、`.env`、`target/X.java` 均返回 `PATH_OUTSIDE_PROJECT`；非敏感跳过项完整覆盖 `BINARY`、`OVERSIZE`、`EXCLUDED`（含 `target` 与非白名单 `.sh`）、`SYMLINK` 及 POSIX `chmod 000` 下的 `UNREADABLE`（**绝不伪装为 `DELETED`**）；合法 ≤256 KiB 但超过单片段上限的大 Java 文件自动截断并附 `[TRUNCATED: ...]` 说明；`.env`、`client.pem`、`signing.jks`、`settings.xml` 及含密钥文本仅在本地 `localSensitiveExcludedCounts` 计数，线上 JSON 零出现。 | 通过 |
| **AC-16** · 完成条件 4、5：1-hop Java 包/类/`import` 可能影响图、精确行号依据与配置文件非伪造边界 | `GitFactsTest#reconstructsFixturesDeterministicallyMatchesOracleCommittedJsonAndOpenApi03`、`GitFactsTest#ac16IgnoresCommentsStringsTextBlocksSupportsStaticAndWildcardImportsAndConfigStaysFactOnly` | `ImpactGraph` 通过词法扫描剥离单行/多行注释、字符串字面量与文本块（`CommentAndStringDecoy.java` 零误报），分析 `src/main/java` 与 `src/test/java` 中的 `package`、顶层类型（`class`/`interface`/`enum`/`record`/`@interface`）、显式 `import`、`import static`、通配符 `import` + 实际引用及同包引用；每条 `Impact` 均绑定非空触发 `changeIds`（排除 `NO_NET_CHANGE` 与 `SKIPPED`）、真实行号 `sourceRefs` 及诚实局限说明（不宣称完整调用图、反射或动态配置覆盖）；`application.properties` 与 `limits.yml` 仅作为直接变化事实与配置线索，零伪造 Java 影响边。 | 通过 |
| 完成条件 6：`0.2` 旧版请求/响应向后兼容与缺失来源显式 `UNLOCATABLE` | `GitFactsTest#legacy02PayloadCompatibilityUnlocatableSourcesAndNegativeReferenceRejections`、`ChangeContract03Test#preservesBackwardCompatibilityForMinimal02Payloads` | 保留全部 `0.2` 必填字段集合，缺省 `side`、`changeIds`、`suggestionStatus`、`criteria` 或未归档 `sources` 的 `0.2` 最小请求与历史报告均通过 Schema 与完整性校验；`DiffFacts.resolveSourceLocation` 对未归档 `sources` 的 `0.2` 报告显式返回 `LocationStatus.UNLOCATABLE` 及中文原因说明，对含归档片段但无 `side` 的 `0.2` 记录保留 `side == null` 绝不猜测基准或工作树侧别。 | 通过 |
| 完成条件 8：`fixtures/git/` 重建入口、独立预期清单、双次重建确定性与 `side` 侧别定位 | `GitFactsTest#reconstructsFixturesDeterministicallyMatchesOracleCommittedJsonAndOpenApi03`、`GitFixtureBuilder --verify fixtures/git` | 交付 [GitFixtureBuilder](../../../devcheck-local/src/main/java/edu/devcheck/local/GitFixtureBuilder.java) 及 `fixtures/git/` 下 4 份受控文件；两个独立临时目录重建比较所得 `ChangeSet`、`workingTreeSnapshotId`、`changeId`/`impactId`/`sourceId`、排序与字节级 JSON 完全一致；`DELETED` 精确关联 `BASELINE` 片段，`ADDED` 关联 `WORKTREE` 片段，`MODIFIED`/`RENAMED` 同时关联两侧片段。 | 通过 |
| 完成条件 9：冻结契约 `0.3.0` OpenAPI、`http-fixtures.json` 四类场景与越界引用反例拒绝 | `ChangeContract03Test`（6 项测试）、`ContractSmokeTest`（3 项测试） | [openapi.json](../../../devcheck-contracts/src/main/resources/openapi.json) 升至 `0.3.0`（全对象 `additionalProperties: false`，`ChangeFact` 以 `oneOf` 强制 `type=SKIPPED` 与 `skipReason` 双向绑定）；[http-fixtures.json](../../../devcheck-contracts/src/test/resources/http-fixtures.json) 在 `FixtureServer` 实测回放成功（`AVAILABLE`）、空差异（`NOT_REQUESTED`）、模型降级（`UNAVAILABLE`，保留事实与脱敏原因）及 `0.2` 旧版历史（`legacy`）场景；12 组反例测试严格拒绝未知/未提交的 `sourceRefs`、`changeIds`、`possibleImpactIds`、侧别错配、缺失 `oldPath` 及引用 `NO_NET_CHANGE`/`SKIPPED` 的非法影响边。 | 通过 |

## 5. M3 交接索引（供 `DEV-007` 与 `DEV-008` 直接复用）

### 5.1 `fixtures/git/` 样本文件与 SHA-256 摘要

| 文件路径 | SHA-256 摘要 | 用途与关键标识 |
| --- | --- | --- |
| [fixtures/git/README.md](../../../fixtures/git/README.md) | `59437882a6ae8386e3a386ef120240b332eb9422e8bf8aa81bde3ea757a579e2` | 重建步骤、样本事实摘要及 `DEV-007` / `DEV-008` 调用说明 |
| [fixtures/git/expected-oracle.json](../../../fixtures/git/expected-oracle.json) | `caf4217de3f3c4e3d7afe92f0e07fa4b8623d8b2dd622a6780a52d18db4a85db` | 独立人工预期清单（四层路径、11 项净结果、4 条影响边、本地敏感计数与反例） |
| [fixtures/git/change-job-request.json](../../../fixtures/git/change-job-request.json) | `1f73b2227604a0c7957cbb15a1ad8fa6bd82905ad3486c6f38c1f3659bccc152` | 多层 `0.3` `ChangeJob` 请求体（`baselineCommitSha = aa6401324ab023dd5d74d8faa2da1712fc9806b0`，`workingTreeSnapshotId = 8515e6fdc4e687118f3aadd1ce4a79bb27722289a07b6e8591e70581c5423c9b`，含 `criteria: [AC-PRICE-01@1]`） |
| [fixtures/git/empty-change-job-request.json](../../../fixtures/git/empty-change-job-request.json) | `5bf18058f6c3fc660975649faba2501ab1cf168e0a52a12448e193ac4aec1fd0` | 空差异 `0.3` `ChangeJob` 请求体（`workingTreeSnapshotId = 3bfeedaaa5a30913b0ccb8ccdd77fb94a3525e8d0eca7464b123e07d292e6699`，`changes`/`impacts`/`sources` 均为空数组） |

### 5.2 `http-fixtures.json` 冻结 `0.3.0` HTTP 替身场景（请求头 `X-DevCheck-Fixture`）

| HTTP 操作 | 冻结场景名称 | 返回状态与契约语义 |
| --- | --- | --- |
| `POST /api/projects/{projectId}/change-jobs` | `default` · `invalid` · `conflict` · `unavailable` | `202 QUEUED`（`kind: CHANGE`） · `400 INVALID_INPUT` · `409 SNAPSHOT_CONFLICT` · `503 NOT_IMPLEMENTED` |
| `GET /api/projects/{projectId}/change-reports` | `default` / `success` · `empty` · `degraded` · `legacy` | `AVAILABLE`（完整 `0.3` 四层、`side`、`changeIds`、`NO_NET_CHANGE`、`SKIPPED+BINARY`、`possibleImpactIds`） · `NOT_REQUESTED`（空差异不调模型） · `UNAVAILABLE`（保留原事实、空建议与脱敏 `suggestionReason`） · `0.2` 旧版历史（含无 `sources` 与无 `side` 两类兼容记录） |
| `GET /api/jobs/{jobId}` | `change` / `changeSuccess` · `changeEmpty` · `changeDegraded` · `changeLegacy` · `changeQueued` · `changeTimeout` | 对应 `CHANGE` 作业终态下的上述四类 `changeReport`、`QUEUED` 排队态与 `TIMEOUT`（`MODEL_TIMEOUT`）超时态，同时完整保留 `DRAFT` 原有 `default`/`missing`/`queued`/`timeout` 场景 |

### 5.3 可运行交接命令

```bash
# DEV-006 独立契约与本地 Git 事实回归（无需启动后端或数据库）
JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home \
  ./mvnw -B -ntp -pl devcheck-local,devcheck-contracts -am test

# 在 target/ 预览重建真实多层临时 Git 仓库（供 DEV-007 / DEV-008 本地手工联调）
JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home \
  ./mvnw -B -ntp -pl devcheck-local -am compile
"$JAVA_HOME/bin/java" -cp "devcheck-local/target/classes:devcheck-contracts/target/classes:$HOME/.m2/repository/com/fasterxml/jackson/core/jackson-databind/2.20.1/jackson-databind-2.20.1.jar:$HOME/.m2/repository/com/fasterxml/jackson/core/jackson-core/2.20.1/jackson-core-2.20.1.jar:$HOME/.m2/repository/com/fasterxml/jackson/core/jackson-annotations/2.20/jackson-annotations-2.20.jar" \
  edu.devcheck.local.GitFixtureBuilder --build-temp target/git-fixture-preview

# 启动 127.0.0.1:18080 HTTP 契约替身（供 DEV-008 独立回放 0.3 变更报告场景）
JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home \
  ./mvnw -B -ntp -pl devcheck-contracts test-compile exec:java -Dexec.mainClass=edu.devcheck.contracts.FixtureServer -Dexec.classpathScope=test
```

## 6. 独立检查边界与未执行项说明

- **本包已验证范围**：`devcheck-local` 在真实临时 Git 仓库（真实执行 `git init`、`commit`、`add`、`mv`、工作区编辑/删除/还原与文件系统链接/权限边界）上的四层差异引擎、1-hop Java 静态影响分析、`0.2` 旧版来源定位器及 `fixtures/git/` 双次确定性重建；`devcheck-contracts` 的 `0.3.0` OpenAPI Schema、`FixtureServer` 实时 HTTP 场景回放、向后兼容性与越界引用反例拦截；全仓 55 项常规测试零回归破坏。
- **替身与未覆盖边界（留待后续工作包、阶段集成及人工环节）**：
  1. **服务端变更作业与真实模型建议（M3 `DEV-007`）**：本包未修改 `devcheck-server` 生产 DTO 或注册 `ChangeJobHandler`；`FixtureServer` 仅验证 `0.3.0` HTTP 协议与降级/历史数据结构，真实 Jakarta EE 变更处理器、PostgreSQL 变更报告持久化回读、模型来源约束校验及 M3 10 题评估集冻结由 `DEV-007` 实施并验证。
  2. **JavaFX 桌面变更报告界面（M3 `DEV-008`）**：本包未修改 `devcheck-desktop` 界面；分支选择、三栏变更报告展示、源码行号片段跳转及降级/不可定位/切项目乱序交互由 `DEV-008` 复用本包引擎与 `0.3.0` 替身场景实施。
  3. **人工复核与 Milestone M2 集成验收**：本轮验证由 AI 在本机自动化执行，不替代 `part3` 对 `DEV-006` 的人工代码与证据复核；M2 候选版本跨包集成（`DEV-004` + `DEV-005` + `DEV-006`）由 `part1` 统一组织并记录于 `evidence/M2/acceptance.md`。
  4. **Git 提交、变更补丁与 PR**：实现代码已提交为 `44b462fee8e4c4b0b6f90ec769d842fe19782c22`（由 `git show --format=fuller --stat --patch 44b462fee8e4c4b0b6f90ec769d842fe19782c22` 导出脱敏变更补丁 [44b462f.patch](44b462f.patch)），并已推送至远程分支 `origin/feature/dev-006-git-impact-engine`、开启 [PR #14](https://github.com/Leoyyc1121/DevCheck/pull/14)（`Closes #5`）；PR 合并与跨包联调待 `part3` 复核与 M2 阶段集成验收。

## PR 14 修正复核

2026-12-13，项目负责人要求修正并合并 [PR #14](https://github.com/Leoyyc1121/DevCheck/pull/14)。保留 part2 的实现 `44b462f` 和记录 `02e03b2`，由 Codex 在原分支追加 [修正提交](https://github.com/Leoyyc1121/DevCheck/commit/93fcd340c0eaa38580e128291e2c34af428e4ae1) 与 [补丁](93fcd34.patch)。使用 Windows、Temurin 25.0.4.1、仓库 Maven Wrapper 和 Git 2.50.1.windows.1。详见[脱敏输出](git-facts-and-test-summary.txt)末尾。

| 用例与要求 | 原版加同一组回归测试 | 修正后的实测 |
| --- | --- | --- |
| AC-15，Windows 换行与真实编辑 | 干净仓库中误报 `pom.xml`、`Item.java`。`text eol=crlf` 文件也误报 | Git 索引 LF、工作树 CRLF 时净变化为 0。普通修改、暂存、还原和 `-text` 原样比较均通过。只对 Git 比较使用规范化内容，清单和证据仍来自实际文件。 |
| AC-15，变化来源与重复提交 | 相同文件从未跟踪到暂存，两个请求共用默认幂等键 | 在相同快照下，完整请求去掉幂等键后再计算摘要。两种来源的键不同，相同请求重试、AC 顺序变化均稳定，显式键保留。 |
| 完成条件 6、9，旧版兼容 | 无 `skipReason` 的 0.2 `SKIPPED` 请求和报告均被新契约拒绝 | 两类旧数据均可读取。带 0.3 字段但缺少跳过原因的请求和报告被拒绝，补齐后通过。新生产者仍使用 `ChangeFact.of03` 和严格模式，旧数据缺失的原因不猜测。 |

原版仅加入四项回归测试后，下面前两条命令分别以退出码 1 结束，三项本地断言失败，一项契约校验报错。修正后本地三项复测退出码 0。全仓 `clean test` 退出码 0，四项回归均实际执行。共有 59 项常规测试通过，失败、错误、跳过均为 0。其中 contracts 11、local 17、server 14、it 8、desktop 9。

~~~powershell
.\mvnw.cmd -B -ntp -pl devcheck-local,devcheck-contracts -am test "-Dtest=GitFactsTest#cleanCheckoutAndRealEditRespectGitEolRules+attributesOverrideAutoCrlfInBothDirections+stagingAnUnchangedFileChangesTheRequestKeyButRetriesAreStable" "-Dsurefire.failIfNoSpecifiedTests=false"
.\mvnw.cmd -B -ntp -pl devcheck-contracts -am test "-Dtest=ChangeContract03Test#historicalSkippedFactsRemainReadableWithoutWeakeningNewPayloads"
.\mvnw.cmd -B -ntp clean test
~~~

按 [样本说明](../../../fixtures/git/README.md) 在包含 local、contracts 及 Jackson 的类路径运行 `edu.devcheck.local.GitFixtureBuilder --verify fixtures/git`，退出码 0。重建结果与已提交的多层和空差异 JSON 相符。复测未调用模型。先前审查时单独尝试的真实平台集成检查因缺数据库配置未运行成功，不计入 59 项。此次仅确认 DEV-006 独立范围，未代签 part3 人工复核，未验收 M2 或 M3 的真实变更作业。

### 与最新主分支的复测

测试期间主分支合入 DEV-004。将 `39e54a9` 与本次修正临时合并，确认无冲突。DEV-006 的本地模块代码与此前通过 17 项的版本相同，复跑其他五个模块的常规测试。`.\mvnw.cmd -B -ntp test "-Dtest=*Test,!GitFactsTest,!WorkspaceTest" "-Dsurefire.failIfNoSpecifiedTests=false"` 退出码 0，contracts 11、ai 6、server 14、it 8、desktop 10，共 49 项通过。这是不同基线的补充检查，不与前一次 59 项相加。合并预检后仅补充本段及脱敏记录。
