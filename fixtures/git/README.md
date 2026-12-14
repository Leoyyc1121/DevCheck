# `fixtures/git/` · DEV-006 可重建 Git 差异与一跳影响样本（契约 0.3）

本目录保存 `DEV-006` 交付的可复现 Git 差异样本、独立人工预期清单（Oracle）及真实 `0.3` `ChangeJob` 请求，直接供 M3 的 `DEV-007`（后端变更分析与来源校验）和 `DEV-008`（桌面变更报告与异常体验）复用。

本目录**不包含任何嵌套 `.git` 目录或敏感凭据**。真实多层 Git 仓库通过 `edu.devcheck.local.GitFixtureBuilder` 在 JUnit `@TempDir` 或 `target/` 临时目录中按固定作者身份、UTC 提交时间和 UTF-8 LF 字节流确定性重建。

## 文件清单与用途

| 文件 | 说明 |
| --- | --- |
| `expected-oracle.json` | 独立人工核对清单：固定的 `baselineCommitSha`、推进后的 `HEAD` SHA、`workingTreeSnapshotId`、四层路径归属（`COMMITTED` / `STAGED` / `UNSTAGED` / `UNTRACKED`）、基准到工作树的净变化、1-hop Java 影响边与行号、本地敏感项计数及反例断言。 |
| `change-job-request.json` | 由 `GitAnalyzer` 对重建多层临时仓库实际生成的 `0.3` `ChangeJob` 请求 JSON（含 `side`、`skipReason`、`NO_NET_CHANGE`、`changeIds` 和 `criteria`），可直接作为 `POST /api/projects/{projectId}/change-jobs` 请求体。 |
| `empty-change-job-request.json` | 干净工作区（与 `baselineCommitSha` 完全一致，0 项净变化）生成的 `0.3` `ChangeJob` 请求 JSON，对应服务端不调用模型（`suggestionStatus = NOT_REQUESTED`）的空差异场景。 |

## 固定样本摘要

- **基准分支与固定 SHA（AC-14）**：`main` 初始提交 `aa6401324ab023dd5d74d8faa2da1712fc9806b0`；基准锁定后 `main` 继续提交推进至 `d42d8de21746226404ee269c177e781fa8b66810`，比较结果仍严格锚定原 `baselineCommitSha`。
- **工作区清单摘要（`ContentHashes.manifest`）**：
  - 多层样本 `workingTreeSnapshotId`：`8515e6fdc4e687118f3aadd1ce4a79bb27722289a07b6e8591e70581c5423c9b`
  - 空差异样本 `workingTreeSnapshotId`：`3bfeedaaa5a30913b0ccb8ccdd77fb94a3525e8d0eca7464b123e07d292e6699`
- **四层来源 vs 净结果（AC-15）**：
  - `PriceService.java`：`[COMMITTED]` → `MODIFIED`（附 `BASELINE` + `WORKTREE` 片段）
  - `TaxRounding.java`：`[COMMITTED, UNSTAGED]`（基准后提交修改，工作区未暂存还原为基准字节）→ `NO_NET_CHANGE`（保留两层来源，不触发 `TaxConsumer.java` 影响边）
  - `DiscountRule.java`：`[STAGED, UNSTAGED]`（暂存修改后又被工作区新编辑覆盖）→ `MODIFIED`（净差异精确对比基准 `20` 与工作区 `15`）
  - `LegacyCoupon.java -> CouponPolicy.java`：`[STAGED]` → `RENAMED`（含 `oldPath`，且 `CouponCheckout.java` 对旧类型的 `import` 被识别为一跳影响）
  - `ObsoleteAudit.java`：`[UNSTAGED]` → `DELETED`（关联 `BASELINE` 片段）
  - `PromotionBanner.java`：`[UNTRACKED]` → `ADDED`（关联 `WORKTREE` 片段）
  - `application.properties`：`[UNSTAGED]` → `MODIFIED`（仅作直接配置变化事实，不伪造 Java 调用/import 影响边）
- **跳过项与敏感保护（AC-02）**：
  - 非敏感跳过项均携带必填 `skipReason`：`logo.bin`（`BINARY`）、`docs/oversize-report.txt`（`OVERSIZE`，>256 KiB）、`src/main/resources/external-link`（`SYMLINK`）、`target`（`EXCLUDED`）；不可读文件（`UNREADABLE`）在 `GitFactsTest` 中专项验证，绝不伪装为 `DELETED`。
  - 敏感项（`.env` 及含密钥文本的 `local-provider.properties`）仅在本地 `ChangeSet.localSensitiveExcludedCounts()` 按原因计数（`ENV_FILE=1, SECRET_CONTENT=1`），**绝不出现在线上的 `changes`、`impacts` 或 `sources` 中**。

## 重建与校验命令

在仓库根目录执行：

```bash
# 1. 运行 DEV-006 完整单元测试与契约校验（包含双独立临时仓库确定性重建对比）
JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home \
  ./mvnw -B -ntp -pl devcheck-local,devcheck-contracts -am test

# 2. 使用 CLI 在临时目录重建仓库并逐字节核对本目录两份 JSON 请求
JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home \
  ./mvnw -B -ntp -pl devcheck-local -am compile
"$JAVA_HOME/bin/java" -cp "devcheck-local/target/classes:devcheck-contracts/target/classes:$HOME/.m2/repository/com/fasterxml/jackson/core/jackson-databind/2.20.1/jackson-databind-2.20.1.jar:$HOME/.m2/repository/com/fasterxml/jackson/core/jackson-core/2.20.1/jackson-core-2.20.1.jar:$HOME/.m2/repository/com/fasterxml/jackson/core/jackson-annotations/2.20/jackson-annotations-2.20.jar" \
  edu.devcheck.local.GitFixtureBuilder --verify fixtures/git

# 3. 如需在 target/ 下保留重建后的真实临时 Git 仓库供手工查看或联调（禁止指向 fixtures/git/）
"$JAVA_HOME/bin/java" -cp "devcheck-local/target/classes:devcheck-contracts/target/classes:$HOME/.m2/repository/com/fasterxml/jackson/core/jackson-databind/2.20.1/jackson-databind-2.20.1.jar:$HOME/.m2/repository/com/fasterxml/jackson/core/jackson-core/2.20.1/jackson-core-2.20.1.jar:$HOME/.m2/repository/com/fasterxml/jackson/core/jackson-annotations/2.20/jackson-annotations-2.20.jar" \
  edu.devcheck.local.GitFixtureBuilder --build-temp target/git-fixture-preview
```

## M3（`DEV-007` 与 `DEV-008`）对接入口

- **`DEV-007`（后端变更作业与来源约束）**：
  - 直接读取 `fixtures/git/change-job-request.json` 与 `fixtures/git/empty-change-job-request.json` 调用 `POST /api/projects/{projectId}/change-jobs`，验证正常建议生成、空净变化不调模型（`NOT_REQUESTED`）、模型失败保留原事实（`UNAVAILABLE`）及越界 `sourceRefs`/`changeIds`/`possibleImpactIds` 拒绝。
- **`DEV-008`（JavaFX 变更报告页与异常体验）**：
  - 本地直接调用 `new GitAnalyzer().compareToWorktree(projectPath, baselineBranchOrSha)` 获取 `ChangeSet` 并通过 `toChangeJobJson(...)` 组装请求；历史旧数据使用 `DiffFacts.resolveSourceLocation(reportJson, sourceRef)` 安全识别 `UNLOCATABLE`（旧版无 `side` 时不猜测、缺归档 `sources` 时明确提示无法定位）。
  - 配合 `devcheck-contracts` `FixtureServer`（请求头 `X-DevCheck-Fixture`）重放冻结的 `0.3` 响应场景：
    - `GET /api/projects/{projectId}/change-reports`：`success`（默认，`AVAILABLE`）、`empty`（`NOT_REQUESTED`）、`degraded`（`UNAVAILABLE`）、`legacy`（`0.2` 历史兼容）
    - `GET /api/jobs/{jobId}`：`change` / `changeSuccess`、`changeEmpty`、`changeDegraded`、`changeLegacy`、`changeQueued`、`changeTimeout`

## M3 同一批事实重放

从仓库根目录执行 `./mvnw -pl devcheck-contracts test-compile exec:java`，Windows 用 `.\mvnw.cmd`。另开终端请求本机 18080 端口。两条路径都设置同一 `X-DevCheck-Fixture` 请求头，每次响应应有 `X-DevCheck-Mode: FIXTURE`。

~~~powershell
$base = 'http://127.0.0.1:18080/api'
foreach ($case in 'gitSuccess','gitEmpty','gitDegraded','gitLegacy') {
    $headers = @{'X-DevCheck-Fixture' = $case}
    $job = Invoke-RestMethod -Uri "$base/jobs/job-$case" -Headers $headers
    $list = Invoke-RestMethod -Uri "$base/projects/project-demo/change-reports" -Headers $headers
    if (($job.changeReport | ConvertTo-Json -Depth 20 -Compress) -ne ($list[0] | ConvertTo-Json -Depth 20 -Compress)) {
        throw "Inconsistent report for $case"
    }
    Write-Output "$case $($job.status) $($job.changeReport.reportId)"
}
~~~

gitSuccess 的建议是固定示例，引用 LegacyCoupon 重命名和 CouponCheckout 的导入。gitEmpty 读取空请求。gitDegraded 保留真实 Git 事实，建议为空。gitLegacy 移除归档来源、AC 引用和建议状态，页面应标注不可定位。原有的简化场景保留供旧版兼容测试使用。绑定由 `ChangeContract03Test.archivedGitRequestsAndHttpJobAndHistoryAgree` 校验。
