# M1 集成验收 · 后端平台与桌面本地能力

**M1 验收通过，DEV-004、DEV-005、DEV-006 可以开工。**　2026-12-13（UTC+8） · 候选版本 [82940ad](https://github.com/Leoyyc1121/DevCheck/commit/82940ad07e65bb1d2f4dc060a220af1a6e71dc7e) · [检查输出](checks.txt) · [AI4SE](../../docs/decisions.md#m1-集成验收)

## 范围与决定

- [DEV-002](DEV-002/verification.md) 与 [DEV-003](DEV-003/verification.md) 已合入 main。按 [M1 清单](../../docs/tasks.md#m1) 对同一候选版本执行检查。Windows 11、Temurin 25.0.4.1、Maven 3.9.11、JavaFX 21.0.11、WildFly 35.0.1.Final、PostgreSQL 16.16、Git 2.50.1。数据库是 WSL Docker 下的独立临时实例，绑定本机 56449。未使用桌面持久化卷。
- **人工决定**　负责人阅读 [PR #12](https://github.com/Leoyyc1121/DevCheck/pull/12) 和 [PR #13](https://github.com/Leoyyc1121/DevCheck/pull/13) 的技术复核材料，明确指定由本人审阅作为本次放行决定。此为 M1 的一次性调整。没有将其记作 part3、part2 分别签核。固定测试草稿的拒绝、批准、覆盖与运行由界面自动化驱动，未记录为组员亲自点击。
- **测试结果**　候选版 39 项常规测试、8 项 WildFly 集成测试、3 项 REAL 界面与接口测试和 3 项 FIXTURE 界面测试通过，共 53 次执行，失败、错误、跳过各 0。两个模式各执行一次模型设置取消测试。跨重启核对脚本及模型连通性单列，不计入 53 次。

## 逐项结果

| M1 检查 | 实测结论 | 证据 |
| --- | --- | --- |
| 契约 0.2、历史与版本 | 当前映射 v2。用 v1 新交运行获 409，重放同一运行复用证据。关闭脚本处理器并重启 WildFly 后，客户端重新读取同一草稿、来源、摘要、运行 ID、AC r2、映射 v2、测试套件摘要和两端时间。时间差 分别为 500 和 300 纳秒，均小于 1 微秒。 | [回读检查](M1RoundTrip.java) 和 [两轮输出](checks.txt) |
| 真实数据与作业 | REST、JPA、PostgreSQL 的项目、条件、快照、版本和历史通过。作业独立超时、并发上限、幂等、审计与结果原子回滚以及重启持久化均通过。对应 AC-03、04、17、18、19。 | [DevCheckPlatformIT](../../devcheck-it/src/test/java/edu/devcheck/it/DevCheckPlatformIT.java) |
| 桌面与 Maven | 真实端创建项目、上传快照、修订、保存和恢复映射。固定草稿经模拟批准后实际执行 Maven。复核两次运行的 3 份 XML 原文和 SHA-256。覆盖无效目录、链接、越界、撤销、覆盖、失效批准、超时及旧报告隔离。对应 AC-01、02、03、04、07、08、09、10、11、18、20 的 M1 部分。 | [WorkbenchIT](../../devcheck-desktop/src/test/java/edu/devcheck/desktop/WorkbenchIT.java) 和 [WorkspaceTest](../../devcheck-local/src/test/java/edu/devcheck/local/WorkspaceTest.java) |
| 部署边界 | 默认模式的草稿、运行判定和变更请求均返回 503 NOT_IMPLEMENTED。只有显式启用的脚本处理器用于验证传输、幂等和存储。固定三态只检查界面。 | [作业注册](../../devcheck-server/src/main/java/edu/devcheck/server/spi/AnalysisHandlerRegistry.java) |
| 启动与模型连接 | 本机编译并运行 DevCheck.exe，JavaFX 自动连接 REAL，健康检查返回 UP。 [模型设置界面](model-settings.png) 覆盖遮罩输入、取消、换地址清空密钥。校内网关返回 403。负责人切换至 DeepSeek 官方接口后，`deepseek-flash` 的[生成连接检查](deepseek-connection.png)返回 HTTP 200，模型环境就绪。 | [启动器源码](../../devcheck-desktop/windows/DevCheck.cs) 和 [连接测试](../../devcheck-desktop/src/main/java/edu/devcheck/desktop/ModelProbe.java) |

本次 REAL 模式的运行只有 ZeroTest，映射里另有 PriceTest。脚本处理器给出的状态不具备业务判定意义。DEV-005 必须将缺少必需测试的情况判为 NEEDS_EVIDENCE。禁止将本轮测试解释为真实模型生成、确定性判定或变更建议验收通过。

## 模型环境复查

平台页面显示新密钥启用、模型运行正常。负责人确认额度。客户端首次测试与更新提示后手动复测均返回 HTTP 403。首次版本将所有 403 归为密钥过期或模型无权访问。该提示无法证明实际原因。AI 在 [59e6f0d](https://github.com/Leoyyc1121/DevCheck/commit/59e6f0d1cfd1971997e385e413aa169622dd47fa) 改为将响应映射到固定的本地提示，未知原因单列。不打印响应正文或认证头。见 [补丁](59e6f0d.patch) 和 [诊断测试](../../devcheck-desktop/src/test/java/edu/devcheck/desktop/ModelProbeTest.java)。

补充版本只修改连接测试与提示。7 项定向回归及全仓 40 项常规测试通过，统计有重叠。上文 53 次执行对应 82940ad，未把补充版本标为再次跑过整套后端集成。只有收到一次有效的模型响应后，才把模型环境记为就绪。

### 区分目录查询与生成权限

2026-12-13，负责人提供新版客户端截图，确认校内接口仍返回 403，具体原因未知。AI 对学校模型列表做了不携带凭据的对照检查，返回 403 并提示缺少密钥。该结果只说明平台也会用 403 表示缺少认证信息，无法据此推断用户发出的生成请求是否带有密钥。

在 [b56cf63](https://github.com/Leoyyc1121/DevCheck/commit/b56cf6338779d6636535f9e1a1382b6f692909e6) 新增独立的「检查模型列表」。本地回环服务用虚拟数据验证 GET 与 POST 均携带预期认证头且未跟随重定向，图形测试核对两次取消。10 项定向检查与 43 项常规测试通过，部分重叠。详见[变更补丁](b56cf63.patch)、[界面](model-settings.png)和[测试摘要](checks.txt)。目录检查不触发生成，无法替代实际调用成功的证据。

### 最终验证与放行决定

2026-12-13，负责人提出改用 DeepSeek 官方 API，并在 JavaFX「模型设置」中使用个人会话密钥测试。负责人提供的[脱敏结果截图](deepseek-connection.png)显示服务为 REAL，Base URL 为 `https://api.deepseek.com`，模型 ID 为 `deepseek-flash`，结果为“连接成功 · HTTP 200 · 已收到模型响应”。[客户端检查逻辑](../../devcheck-desktop/src/main/java/edu/devcheck/desktop/ModelProbe.java)向 `/chat/completions` 发送一条固定短消息，输出上限 16 个 token。该成功提示要求 HTTP 200 且回复包含文本或推理字段。查询模型列表不会产生此提示。见[证据摘要及截图校验值](checks.txt)。

据此确认该账号、密钥、网络及额度足以执行本次小规模调用。未核实长期余额，也未验证校内网关已恢复。负责人已确认采用本人审阅作为本轮人工决定。结合前述集成结果，M1 的六项条件均已满足。[M2 的三个工作包](../../docs/tasks.md#m2)均可独立开工。真实项目源码生成测试、确定性判定、解释质量和 Git 差异分析仍需在后续阶段单独验收。

## M2 交接

| Issue | 可复用的输入 | 仍需实现 |
| --- | --- | --- |
| [#3 / DEV-004](https://github.com/Leoyyc1121/DevCheck/issues/3) · part3 | [作业与注册入口](../../devcheck-server/src/main/java/edu/devcheck/server/spi)、[解释接口](../../devcheck-contracts/src/main/java/edu/devcheck/contracts/EvidenceExplanation.java)、[桌面 API](../../devcheck-desktop/src/main/java/edu/devcheck/desktop/Api.java)、[已验证的 DeepSeek 配置](../../README.md#模型设置) | 真实模型调用、输出和来源校验、超时与解释降级。每人自行配置授权凭据，禁止共享个人密钥。客户端连接测试不会将密钥交给后端。 |
| [#4 / DEV-005](https://github.com/Leoyyc1121/DevCheck/issues/4) · part4 | [仓储](../../devcheck-server/src/main/java/edu/devcheck/server/repository)、[RunEvaluationHandler](../../devcheck-server/src/main/java/edu/devcheck/server/spi/RunEvaluationHandler.java)、[MavenRunner](../../devcheck-local/src/main/java/edu/devcheck/local/MavenRunner.java)、[前次真实 Maven XML 样本](DEV-003/fixture/run.json)、[demo](../../demo) | 重算 XML 和快照证据，按精确映射给出三态，独立于模型解释。 |
| [#5 / DEV-006](https://github.com/Leoyyc1121/DevCheck/issues/5) · part4 | [GitBoundary](../../devcheck-local/src/main/java/edu/devcheck/local/GitBoundary.java)、[Workspace](../../devcheck-local/src/main/java/edu/devcheck/local/Workspace.java)、[变更契约](../../devcheck-contracts/src/main/resources/openapi.json) | 分支差异、来源和一跳影响。已有真实临时 Git 仓库基准 SHA 测试。 |

## 复现

只在独立测试库使用以下流程。预先设置 DEV_CHECK_DB_URL、DEV_CHECK_DB_USER、DEV_CHECK_DB_PASSWORD，保留 8080、19990 和 18080 空闲。日志已去掉路径、用户名、凭据与原始响应。运行包、XML 和截图可从本地 `devcheck-desktop/target/workflow/{real,fixture}` 查阅，公开材料仅保留摘要及无密钥截图。

1. 在候选版根目录执行 `.\mvnw.cmd -B -ntp verify -Pintegration`。Maven 通过后，使用 Git Bash 运行 `./devcheck-it/scripts/dev-env.sh start` 和 `./devcheck-it/scripts/dev-env.sh status`。
2. 在 PowerShell 执行 `.\mvnw.cmd -B -ntp -pl devcheck-desktop -am test "-Dtest=WorkbenchIT" "-Dsurefire.failIfNoSpecifiedTests=false" "-Ddc.real=true"`。仅在测试库运行，会新增两个测试项目。
3. 在 Git Bash 运行 `./devcheck-it/scripts/dev-env.sh restart --test-handlers`。在另一个终端按 [README](../../README.md#启动-javafx-工作台) 启动 FixtureServer。重跑第 2 步 Maven 命令，去掉 `"-Ddc.real=true"`。
4. 在同一 PowerShell 执行下列命令。使用当前 POM 的 Jackson 版本及默认 Maven 缓存。仅向第 2 步创建的特定测试项目写入脚本草稿和已生成的运行包。完成后停止本轮测试服务，回收临时数据库。

~~~powershell
$j = "$env:USERPROFILE\.m2\repository\com\fasterxml\jackson\core"
$cp = "devcheck-desktop\target\classes;devcheck-local\target\classes;devcheck-contracts\target\classes;$j\jackson-core\2.20.1\*;$j\jackson-annotations\2.20\*;$j\jackson-databind\2.20.1\*;devcheck-desktop\target\m1"
javac -encoding UTF-8 -cp $cp -d devcheck-desktop/target/m1 evidence/M1/M1RoundTrip.java
java -cp $cp edu.devcheck.desktop.M1RoundTrip scripted
# 在 Git Bash 执行 ./devcheck-it/scripts/dev-env.sh restart，等待默认部署就绪
java -cp $cp edu.devcheck.desktop.M1RoundTrip afterRestart
# 在 Git Bash 执行 ./devcheck-it/scripts/dev-env.sh stop
~~~

[本次变更补丁](82940ad.patch) · [后端复核与历次补丁](DEV-002/verification.md) · [桌面复核与历次补丁](DEV-003/verification.md)
