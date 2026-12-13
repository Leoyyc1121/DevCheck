# DEV-003 · JavaFX 与本地执行验证

2026-12-13（UTC+8） · [Issue #2](https://github.com/Leoyyc1121/DevCheck/issues/2) · 实施角色 `part1` · 待复核角色 `part2`

**独立技术检查通过，等待人工复核。** 本轮由 Codex 实施和运行自动化检查。工作从含 DEV-002 的主分支启动，已核对 [7 项完成条件](../../../docs/tasks.md#dev-003)、[规格](../../../docs/spec.md#逐条验收条件)、[契约 0.2](../../../docs/design.md#跨模块契约-02) 和 [Assignment B 所需 AI 记录](../../../docs/decisions.md#issue-dev-003)。[实现 d8a42d37771be17058a1936bacca6226a421b1b1](https://github.com/Leoyyc1121/DevCheck/commit/d8a42d37771be17058a1936bacca6226a421b1b1) · [git show 补丁](d8a42d3.patch)

## 环境和执行结果

Windows 11 amd64，Temurin 25.0.4.1，编译目标 Java 21，Maven Wrapper 3.9.11，JavaFX 21.0.11，JUnit 5.13.4。图形测试在临时目录复制 [demo](../../../demo)，用 JavaFX 线程操作实际控件和模态确认框。每次都在本机启动 Maven 子进程。真实模式为 WildFly 35.0.1.Final 和 WSL Docker 独立 PostgreSQL 16.16，环回端口 56442，密码从临时环境注入。后端关闭测试处理器，检查后停止服务并销毁测试库。

| 执行内容 | 退出码 | 结果 |
| --- | --- | --- |
| `.\mvnw.cmd -B -ntp -pl devcheck-desktop,devcheck-local -am test` | 0 | 契约 4、本地 8、HTTP 客户端 2，共 14 项通过 |
| `.\mvnw.cmd -B -ntp -pl devcheck-desktop -am package -Pdesktop -DskipTests` | 0 | 实测启动独立桌面窗口并关闭。启动检查不计入测试数 |
| `.\mvnw.cmd -B -ntp -pl devcheck-contracts test-compile exec:java` | 0 | 127.0.0.1:18080 的只读替身，图形测试结束后停止 |
| `.\mvnw.cmd -B -ntp -pl devcheck-desktop -am test "-Dtest=WorkbenchIT" "-Dsurefire.failIfNoSpecifiedTests=false"` | 0 | FIXTURE 图形工作流及异常场景 2 项通过 |
| Git Bash 执行 `./devcheck-it/scripts/dev-env.sh start`，随后执行上一条命令并追加 `"-Ddc.real=true"`，最后运行 `./devcheck-it/scripts/dev-env.sh stop` | 0、0、0 | REAL 图形工作流及 HTTP 版本冲突 2 项通过 |
| `.\mvnw.cmd -B -ntp verify` | 0 | 全仓 33 项常规测试通过，含上述 14 项，失败、错误和跳过均为 0。图形回归另计 |

[各轮脱敏输出和结束时间](checks.txt) · [本地测试](../../../devcheck-local/src/test/java/edu/devcheck/local/WorkspaceTest.java) · [HTTP 与过期检查](../../../devcheck-desktop/src/test/java/edu/devcheck/desktop/ApiTest.java) · [图形回归](../../../devcheck-desktop/src/test/java/edu/devcheck/desktop/WorkbenchIT.java)

## AC 对照

| 条件 | 实际检查和结果 |
| --- | --- |
| AC-01、02 | 缺 pom 的目录在发出创建请求前被拒绝。合法 demo 可选源。拒绝绝对路径、上级目录、根外链接、隐藏文件、target 和超额片段。检查[选源界面](fixture/criteria.png)和[操作记录](fixture/actions.txt)。 |
| AC-03、04 | 真实创建和修改条件，重复编号被拒绝。读回 r1、r2、快照和两版映射，旧版本提交获 409。源码、测试、映射或条件变化后，旧报告不能作为当前结论。检查[真实映射](real/mapping.png)与[真实操作记录](real/actions.txt)。 |
| AC-07、08 | 生成[固定测试](fixture/review.png)，拒绝或取消写入后文件不存在。确认后只写入 src/test/java，遇到同名文件再次确认，取消不覆盖。确认框打开后改源码，旧批准被拒绝。注入越界目标触发 PATH_OUTSIDE_PROJECT。 |
| AC-09 | 执行入口只接受授权对象。取消运行不会生成 target，运行期间 UI 可响应。图形测试使用 250 ms 短期限触发 [TIMEOUT](fixture/timeout.png)，正常上限为 120 秒。另运行慢测试并根据 PID 断言取消后测试 JVM 已退出。运行中修改源码得到 SNAPSHOT_CHANGED。 |
| AC-10 | 隔离旧 XML，编译失败时不会重用原报告。真实 Maven 生成含成功、断言失败、异常和跳过的 XML，验证非零退出仍可携带完整证据。坏 XML、零测试和外部实体输入不能标记完整。仅检查结构和采集，判定规则在 DEV-005。 |
| AC-11 | [精确键确认](fixture/mapping.png)按整行保存，不做模糊匹配。真实端空映射补录、历史及过期修改均验证。缺测试和相近名称的实际判定留给 DEV-005。 |
| AC-18 | 一项草稿持续排队时，另一项可完成，取消剩余等待后验证 MODEL_TIMEOUT。客户端最多同时等待两项。真实服务缺少处理器时显示 [草稿不可用](real/unavailable.png) 和 [判定不可用](real/upload-unavailable.png)。 |
| AC-20 | 本地只读取固定范围，拒绝含模拟凭据的文本。HTTP 错误仅显示受控错误码和提示，不展示响应中的敏感消息。运行命令不从模型文本解析。真实模型、容器密钥治理留给相应阶段。 |
| DEV-006 交接 | [Workspace](../../../devcheck-local/src/main/java/edu/devcheck/local/Workspace.java) 提供 SOURCE、TEST、WORKTREE 范围、摘要、片段和读写边界。[GitBoundary](../../../devcheck-local/src/main/java/edu/devcheck/local/GitBoundary.java) 在真实临时仓库解析本地 main 为 40 位 SHA，拒绝错误分支和修订表达式。差异分析属于后续工作包。 |

## 两次真实 Maven 运行

- **FIXTURE**　[运行包](fixture/run.json) · [stdout](fixture/stdout.txt) · [stderr](fixture/stderr.txt) · [运行界面](fixture/run.png)。固定草稿写入后，真实 Maven 产生 [PriceTest](fixture/TEST-demo.PriceTest.xml) 和 [ZeroTest](fixture/TEST-demo.ZeroTest.xml)，退出 0。上传后切换了[通过](fixture/VERIFIED.png)、[失败](fixture/FAILED.png)、[缺证据](fixture/NEEDS_EVIDENCE.png)三种模拟响应。替身只返回预设结果，不能用于证明真实模型或判定效果。
- **REAL**　[运行包](real/run.json) · [stdout](real/stdout.txt) · [stderr](real/stderr.txt) · [ZeroTest](real/TEST-demo.ZeroTest.xml)。未使用生成处理器，只有原有 ZeroTest。读回 AC r2 与映射 v2，源码摘要一致。运行退出 0，上传获 503，未把这次运行标为已通过验收。
- 两份运行包均核对了执行前后源码及测试清单摘要，已逐份校验三份 XML 的原始字节、运行包正文和 SHA-256。日志中的本地用户名和 demo 临时路径已脱敏。JDK 25 启动 Maven 时会输出依赖原生访问及弃用提示，详见 stderr。

## 修正与剩余验收

第一次真实工作流在读取映射版本时因 JavaFX 控件缺少标识中断。补上标识后保留版本断言，另加过期编辑冲突回归。重新执行两种模式均通过。工作台在使用前需要可信的单模块项目；固定命令不会隔离项目自身的插件和测试。

`part2` 请在独立 demo 副本按 [README](../../../README.md#启动-javafx-工作台) 亲自审阅测试、验证批准与拒绝、核对 XML，并在 PR 写明复核提交和结论。测试中自动点击确认和 `automated-demo` 字段只代表模拟操作。DEV-003 合并后再对 M1 同一候选版本核验 M1 清单并记录阶段结论。此次没有代替人工签核、启动 M2 或验收模型。

## 追加验证 通用启动入口

2026-12-13（UTC+8） · [实现 a83efa8](https://github.com/Leoyyc1121/DevCheck/commit/a83efa8cceb3bf409b0aa284300729471f6b4b00) · [补丁](a83efa8.patch) · [启动步骤](../../../README.md#一键启动真实工作台) · [脱敏日志](checks.txt)

- Windows 11、Temurin 25 和 WSL Docker 29.1.3 下运行 `Start-DevCheck.cmd`。未设置 JAVA_HOME，脚本找到了用户目录中的 JDK。PostgreSQL 16 只发布到 127.0.0.1:55433，WildFly 返回 UP / REAL。JavaFX 打开并自动读取项目列表，全程未使用固定样例。
- 首次运行期间重复启动，第二次进程退出 0，原窗口仍可用。正常关闭测试窗口后启动器退出 0，核对专用容器已停止、数据卷仍存在。第二次完整启动后，对比两次 `pg_control_system()` 的集群标识一致，真实项目列表可读取。保留该窗口供使用。未向用户数据库写入测试项目。
- Git Bash 下执行 `bash ./Start-DevCheck.command`，成功找到 JDK，进入相同的 Java 启动器并识别已有会话，退出 0。Ubuntu 22.04（WSL）执行 `sh -n ./Start-DevCheck.command` 退出 0，仅有 Java 17 的环境执行 `sh ./Start-DevCheck.command` 明确提示需要 JDK 21，按预期退出 1。原生 macOS、Linux 图形桌面、原生 Docker 路径及外部 PostgreSQL 的完整启动尚未实测。
- `.\mvnw.cmd -B -ntp verify` 退出 0，36 项常规测试全部通过，含 [3 项启动器回归](../../../devcheck-it/src/test/java/edu/devcheck/it/env/DevCheckLauncherTest.java)，覆盖已有口令保留、外部 PostgreSQL 参数、健康检查及错误端口拒绝。前文 33 项和图形测试属于初次交付，本轮未重跑完整图形回归。M4 Compose 容器化仍按原计划验收。
