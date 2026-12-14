# DEV-008 变更工作台独立验收

2026-12-14，part1 实施，Codex 协助开发和执行测试。**独立检查和 [PR 复核](#pr-复核)已通过。** 本记录仅覆盖 [#7](https://github.com/Leoyyc1121/DevCheck/issues/7)。[M2 交接](../../M2/acceptance.md#m3-交接)已通过。开发基线为 `main@1519282`，已有验收工作台、DEV-006 Git 引擎、0.3 请求、0.2 历史和 HTTP 替身。

[PR #20](https://github.com/Leoyyc1121/DevCheck/pull/20) · [实现提交 e3c9cd6](https://github.com/Leoyyc1121/DevCheck/commit/e3c9cd6be80d59179ca7f42ed4b57d6e479a2612) · [脱敏补丁](e3c9cd6.patch) · [测试输出与方法清单](checks.txt) · [AI4SE 摘要](../../../docs/decisions.md#issue-dev-008) · [验收清单](../../../docs/tasks.md#dev-008)

## 初次独立检查

Windows 11，Temurin 25.0.4.1，按 Java 21 编译，JavaFX 21.0.11，Maven Wrapper 3.9.11，Git 2.50.1.windows.1。以下时间为上海时间。未使用真实密钥或供应商额度。运行前清除本进程的外部地址、自动连接和模型授权变量。

~~~powershell
.\mvnw.cmd -B -ntp -pl devcheck-desktop -am test
.\mvnw.cmd -B -ntp -pl devcheck-desktop -am test "-Dtest=WorkbenchIT" "-Dsurefire.failIfNoSpecifiedTests=false"
.\mvnw.cmd -B -ntp -pl devcheck-it -am test "-Dtest=DevCheckLauncherTest" "-Dsurefire.failIfNoSpecifiedTests=false"
~~~

| 命令顺序 | 完成时间 | 退出码 | 通过 / 执行 | 检查对象 |
| --- | --- | --- | --- | --- |
| 1 | 19:45:07 | 0 | 45 / 45 | contracts 12、local 17、desktop 16。含实际 Git、Maven、审批、证据、HTTP 及权限边界 |
| 2 | 19:44:26 | 0 | 5 / 5 | JavaFX 图形桌面上原有 3 项和新增 2 项 |
| 2 复跑 | 19:46:01 | 0 | 5 / 5 | 再次验证草稿选择、跨项目乱序、原始片段和重试 |
| 3 | 19:44:18 | 0 | 6 / 6 | 启动脚本、启动器子进程、模型配置清除和服务就绪 |

共 56 个不同测试，最终各组均无失败、错误或跳过。重复执行未重复计数。预检曾出现历史列表类型不符、条件检查多读映射、整组运行中选中草稿却未刷新正文。分别改为提取列表、直接读取条件修订和监听选中索引。保留原有断言并重跑。日志只取 Maven 结果行、测试方法名及测试场景的 UI 操作，未收录系统属性与个人路径。

## 逐项复现

从仓库根目录在有图形桌面的环境中执行命令 2。它加载 contracts 的测试资源，按需在 18080 启停 FIXTURE。若已有对应服务，则先核验并复用。测试只在临时目录建立 Git 仓库、写入样例和运行 Maven。截图由 JavaFX 场景快照生成，原件位于 `devcheck-desktop/target/workflow/fixture/`。下列截图右上均显示 FIXTURE 和目标地址。手动操作可参照 [README](../../../README.md#07-变更分析) 与 [共用样本](../../../fixtures/git/README.md#m3-同一批事实重放)。

| #7 条件 | 操作与观察 | AC |
| --- | --- | --- |
| 1. 比较、分栏与来源 | 打开 GitFixtureBuilder 生成的多层仓库。进入 07，确认分支列表含 main。选一条 AC，用冻结的基准 SHA 比较。显示 6 项净变化、1 项抵消、4 项跳过、4 条一跳影响，本地另排除 2 项敏感内容。请求只含所选 ID 和修订，空选显式发送空列表。重放成功后点击建议的工作区来源，定位 CouponCheckout.java 第 3 行。 | AC-14、16 |
| 2. 历史与边界 | 输入 missing-branch 得到 INVALID_INPUT，改为有效 SHA 后重试。引擎回归验证分支移动后原 SHA 固定。改写工作区文件后重查原报告，出现过期标记，片段仍含原始 LegacyCoupon 导入。历史缺 sources 显示无法定位，缺 side 显示侧别未知。空差异没有建议。界面标注一跳范围，跳过条目保留原因。 | AC-04、14、16、17 的读取部分 |
| 3. 验收流程 | 空目录被拒，demo 可打开。生成草稿期间并行排队、取消和超时。审批窗口出现后改源码，确认写入触发 SNAPSHOT_CONFLICT，目标文件未生成。覆盖要二次同意，越界拒绝。Maven 超时、三态样例、旧证据绑定及 API 错误脱敏均经回归。 | AC-01、04、08、12、18 |
| 4. 模式隔离 | 本地比较使用真实 Git。固定模式以空对象发起样例作业，不上传本机差异。作业重放 gitSuccess、超时和排队，历史重放 gitSuccess、gitEmpty、gitDegraded、gitLegacy。额外的临时 HTTP 测试服务验证请求正文、轮询、结果绑定及无效引用拒绝。生产目标无样例选择器和样例头。 | AC-16、17、20、22 的客户端部分 |
| 5. 图形取证 | 命令 2 可复跑并生成下方七张图。真实后端的变更报告截图待 M3 同一版本联调。 | AC-22 的独立检查 |
| 6. 可达性与反馈 | 窗口设为 980×650，断言导航和操作控件横向可达，纵向可滚动。切换空差异、降级、旧版、超时、排队，取消等待后保留 SHA，再重试成功。降级仍显示 Git 事实，界面未宣称测试通过。 | AC-12、18、22 |
| 7. 项目隔离 | 临时 HTTP 服务阻塞 A 的历史，带草稿和映射切换至空项目 B，B 返回后才放行 A。网络顺序为 B、A，最终仍为 report-B 和 tree-B，旧条件、草稿、映射、复核人已清空。切换服务后未打开项目时无法进入 07，合成密钥已清空。 | AC-04、08、18、20 |
| 8. 外部后端 | 地址优先级为手填、环境变量、默认。用动态环回端口先返回 FIXTURE，拒绝后改为 REAL 再连成功。停止服务后保留地址并提示重试。脚本探针检查传递 18081，Java 启动器探针检查跳过服务启动并清除凭据。显式 8080 也拒绝客户端密钥。 | AC-20、22 |

## 桌面截图

| 本地事实与报告 | 故障与兼容性 |
| --- | --- |
| [980×650 本地比较](git-minimum.png) | [空差异](gitEmpty.png) |
| [三栏及来源链接](git-success.png) | [模型降级](gitDegraded.png) |
| [工作区改变后查看原报告](git-stale.png) | [旧版缺少来源](gitLegacy.png) |
| [超时和重试入口](git-timeout.png) | |

FIXTURE 的项目条件是 AC-DEMO-01，冻结报告绑定 AC-PRICE-01。成功图中的条件过期提示验证了两者不会被误认成同一版本。故障和建议内容来自测试替身。临时 HTTP 测试服务即使声明 REAL 也仅用于测试客户端协议。

## PR 复核

2026-12-14，负责人要求按项目架构与 #7 的独立验收条件复核、修正并合并到 main。Codex 对比基线 `1519282` 与 PR 原版本 `90d80f5`，在 [af145c6](https://github.com/Leoyyc1121/DevCheck/commit/af145c6c129dbe3b5f63f28954d9f14f4c34371b) 修正并补测。[脱敏补丁](af145c6.patch)已反向校验。复核范围为客户端和启动链，项目按 VERIFIED 记录。未收到 part2 的人工复核结论，未以其名义批准。

**架构检查**　JavaFX 复用原项目、导航与授权流程。Git 事实仍由 devcheck-local 的 GitAnalyzer 和 DiffFacts 产生，桌面通过 HTTP 获取作业和历史。模式标记与后端 RestSupport 的响应一致，外部目标不获得客户端密钥。修正未变更 OpenAPI、DEV-007 处理器或持久化结构。八项要求的独立检查均通过，真实服务联调按 M3 关口另行执行。

| 原版本复现 | 修正与验证 |
| --- | --- |
| 未带模式标记的项目列表被客户端接受 | 每个响应都须包含唯一且匹配的 X-DevCheck-Mode。项目列表、轮询、历史缺标记和冲突标记均被拒绝。 |
| 混合历史中一份报告引用未知来源导致整个查询失败 | 逐份检查结构和引用，仅保留可验证报告并提示跳过数量。验证混合列表、全部失效及项目 B 先返回、项目 A 后返回。 |
| 改动工作区后切换页面再返回，仍保留原来的版本提示 | 重新进入变更页时异步复查原 SHA、工作区快照和 AC 修订。验证无需手动查询即可看到工作区过期，原第 3 行来源仍可追溯。 |

新增桌面场景 `externalChangeSubmissionRequiresFreshApproval` 使用真实 Git 仓库与临时环回 HTTP 服务，实际经过预览和二次授权弹窗。取消授权、条件修订已变化时各发送 0 次作业，重新核对并授权后发送 1 次。核对所选条件与修订、基准、授权头和轮询。模拟建议服务降级后保留事实，未显示无依据的建议。该服务声明 REAL 仅用于验证协议，未使用真实供应商或数据库。

| 检查 | 结果 | 退出码 |
| --- | --- | --- |
| 在原生产代码上加入三项复现检查 | 两项断言失败，一项因坏引用抛错 | 1 |
| 修正后重跑上述检查 | 3 / 3 通过 | 0 |
| 上方命令 1 | 47 / 47 通过，含 contracts 12、local 17、desktop 18 | 0 |
| 上方命令 2 | 6 / 6 通过 | 0 |
| 上方命令 3 | 6 / 6 通过 | 0 |

最终共 59 个不同测试，0 失败、0 错误、0 跳过。三项定向复测已包含在全量结果中。[checks.txt 的 PR #20 review 部分](checks.txt)保留了前后两轮命令、时间与脱敏结果。

## 剩余验收

- 本次由负责人指示合并，Codex 完成代码与自动化复核。原定 part2 的独立人工复核仍待记录。
- M3 合并候选版接入 DEV-007，实测真实 REST、模型、PostgreSQL 保存和重启恢复、故障降级与完整双流程，再补同版本截图。AC-17、AC-22 的整体验收及真实模型并发和授权复核仍开放。
- Windows EXE 由仓库中的 [启动代码](../../../devcheck-desktop/windows/DevCheck.cs) 调用同一脚本。本次实际运行 Windows 脚本与 Java 启动器的隔离探针，未手动双击 EXE 或实跑其他操作系统。容器后端由 DEV-010 在隔离环境复测。
- 补丁由 `git show --format=fuller --stat --patch --unified=0 e3c9cd6` 导出，隐藏提交身份，已通过 `git apply --reverse --unidiff-zero --cached --check`。
