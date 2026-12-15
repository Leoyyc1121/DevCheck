# DevCheck | 软件交付前验收与变更助手

DevCheck 帮开发者在交付前检查 Java/Maven 项目。输入自然语言需求，审核 AI 生成的 JUnit 5 测试，在本机运行后查看逐条结论。也可以在「Git 变更」独立比较全部改动，请 AI 解释功能和架构变化。

需求分析和设计由项目负责人完成。[M1 验收](evidence/M1/acceptance.md)和 [M2 验收](evidence/M2/acceptance.md)已通过。变更契约已扩展为 [0.3](docs/design.md#变更契约交接)，保留 0.2 历史兼容。

| 文档 | 内容 |
| --- | --- |
| [spec.md](docs/spec.md) | 项目范围、28 条验收条件和期末提交要求 |
| [design.md](docs/design.md) | 架构、数据模型和接口职责 |
| [tasks.md](docs/tasks.md) | 11 个实施 Issue、5 个 Milestone 与发布/领取规则 |
| [decisions.md](docs/decisions.md) | 五阶段 AI4SE 以及发布前工作和各 Issue 的对话摘要 |

## M5 英文交付与四人展示

[M4 集成验收](evidence/M4/acceptance.md)已通过。候选 `aa75ae1` 的 162 项 CI 检查全部通过，三项亮点均有实测。可查[软件回归](evidence/M4/DEV-009/verification.md)、[容器部署](evidence/M4/DEV-010/verification.md)和[模型评测及限制](evidence/M4/DEV-011/verification.md)。

| 可领取的 Issue | 实施 / 复核 | 交付目标 |
| --- | --- | --- |
| [#11 · DEV-012](https://github.com/Leoyyc1121/DevCheck/issues/11) | part1 / part2 | 英文手册、报告与幻灯片、五阶段证据、可复现 ZIP 及四人英文展示 |

按[领取说明](docs/tasks.md#发布与领取)从最新 `main` 建分支。先核对 [M5 交接清单](evidence/M4/acceptance.md#m5-交接)，再按[任务书对应工作包](docs/tasks.md#dev-012)准备材料。公开仓库只保留脱敏版本。最终解压复现、四人确认与实际提交尚待完成。

## 一键启动真实工作台

准备好 **JDK 21 或更高版本**、图形桌面及正在运行的 **Docker Desktop / Docker Engine**。已有 PostgreSQL 或已经启动的真实后端也可以直接使用，见下文。首次启动需要联网下载 Maven、JavaFX、WildFly 及数据库镜像，后续优先使用本机缓存。无需安装全局 Maven 或手工启动三个终端。

| 平台 | 在仓库根目录启动 |
| --- | --- |
| Windows | 首次双击 [Build-DevCheck.cmd](Build-DevCheck.cmd) 生成根目录的 `DevCheck.exe`，以后双击它即可。也可直接运行 [Start-DevCheck.cmd](Start-DevCheck.cmd) |
| macOS | 双击 [Start-DevCheck.command](Start-DevCheck.command)，或在终端执行 `sh ./Start-DevCheck.command` |
| Linux | 执行 `./Start-DevCheck.command`。从 ZIP 解压后如丢失执行权限，用 `sh ./Start-DevCheck.command` |

启动器会查找 JDK。如果未找到，设置 `JAVA_HOME` 指向 JDK 根目录。启动期间保留终端，等窗口右上角出现 **REAL · 127.0.0.1:8080** 或指定地址 和项目数量。点击「浏览目录」选择自己的单模块 Maven 项目，填写名称并点「创建并进入」。已有项目用「恢复项目」。不需要 demo 或样例服务。请使用含 DEV-007 的新版后端查询变更建议与历史。

Windows 启动器由[源码](devcheck-desktop/windows/DevCheck.cs)在本机编译，需要 .NET Framework 4.x 的 C# 编译器。EXE 与脚本共用同一套 JDK、数据库和项目配置，留在仓库根目录即可。可以发送快捷方式到桌面。下载源码后或启动器源码更新后重新生成，无需提交二进制文件。

### 模型设置

在左侧点「模型设置」，无需先选项目。默认接口地址为 `https://agi.tongji.edu.cn/v1`，模型为 `DeepSeek-V4.1-Flash`，可以按自己的服务调整。使用支持 Chat Completions 的 HTTPS 服务。

**M1 实测通过的配置** 为 `https://api.deepseek.com` 和 `deepseek-flash`，见[验证记录](evidence/M1/acceptance.md#最终验证与放行决定)。先填写这两个值，再粘贴 DeepSeek 官方平台签发的密钥。校内密钥只用于校内网关。客户端连接测试仅验证连通性。M2 的[业务授权](docs/design.md#模型授权)由 #3 实现。

把有效的 API Key 粘贴到遮罩框，选择需要的检查，核对接收方后确认。两项操作独立，均不上传项目文件、不跟随重定向。

- **检查模型列表** 只向接口地址下的 `/models` 发一次 GET，使用当前密钥，不请求生成。客户端在本机比较模型 ID。列表可读不保证有生成权限，有些服务也不提供列表。
- **测试连接** 向 `/chat/completions` 发一次「回复 OK」，最多生成 16 个 token，可能消耗服务额度。收到 403 时可先查模型列表和套餐授权。不要反复请求或向他人发送密钥。

密钥只在当前客户端会话使用。换地址会清空密钥，也可点「清除密钥」或退出客户端。不要将密钥贴进 Issue、截图、聊天或仓库。生成草稿时，在「模型设置」中选择以下一种授权方式，返回「审核测试」确认条件、快照和片段范围。每批生成确认一次，弹窗列出每条需求及文件范围。单项失败不会自动重试。取消只停止本机等待和未提交的任务。可选的运行解释另行授权。

- 「本次使用客户端密钥」要求一键启动器新建本机后端。接口填写 `https://api.deepseek.com`，模型填写 `deepseek-flash`。复用已运行的后端时无法转交客户端密钥。
- 「本次使用后端配置」要求服务端预先设置 `DEV_CHECK_MODEL_PROFILE=deepseek-flash` 和 `DEV_CHECK_MODEL_KEY`。客户端不发送个人密钥。

使用后端密钥时，通过一键入口或 `devcheck-it/scripts/dev-env.sh` 启动。脚本在构建时移除模型配置，构建完成后单独启动后端。请勿把 Key 写进命令、项目文件或全局环境。手动运行 `mvnw` 的终端应当不含密钥。

草稿保留 `REVIEW_REQUIRED`，检查代码和目标路径后再决定是否写入。[测试记录](evidence/M2/DEV-004/verification.md)包含本机 HTTP 替身回归、两种授权方式的真实 DeepSeek 草稿生成和固定判定解释。同一套件的三态、重启历史与模型解释见 [M2 验收](evidence/M2/acceptance.md#真实桌面验收)。

草稿必须包含与路径、包名和文件名相符的 Java 21 测试类和 JUnit 5 测试方法。收到 `INVALID_DRAFT` 时，本次草稿不会保存或写入。静态检查无法保证能编译或满足需求，批准前请核对断言和副作用。上传超时后客户端按运行编号查一次已有报告，不自动重发。

在「模型设置」勾选「上传报告时请求 AI 分析」，上传前核对分享范围。每条需求最多请求一次，发送需求原文、条件与运行等标识、判定、原因码、证据编号，以及最多 12 条关联测试的受限信息，包括方法名、结果、数值或布尔断言、异常类型和测试位置。分析请求不附源码、原始 XML 或日志。所有条件共用 25 秒，每条最多 8 秒。

「运行与结果」先列出本次测试证据。收到合规回复后，下面会出现「AI 分析」和「下一步」，分别说明可能的影响和建议补测的场景。请结合源码核对推测。超时或校验未通过时仍可查看原判定，过期结果需重新运行。

### Git 变更

1. 创建或恢复一个以 Git 仓库根目录为项目目录的单模块 Maven 工程。选择本地分支或输入 40 位提交 SHA，点「本地比较」。基准是该分支的提交，比较对象是本地工作区，含尚未提交的改动。无需录入或选择验收需求。
2. 左侧「全部改动」说明当前范围内新增、删除、修改、重命名、抵消和跳过原因。「可能影响」列出一跳静态依赖。点来源链接可查看原始片段。未发现关联不能排除反射或动态配置带来的影响。
3. 在 REAL 下点「AI 变更分析」。先核对将发给后端的比较内容，有净变化时再授权模型。右侧[「AI 变更分析与验证建议」](evidence/M5/DEV-012/git-overview.png)列出有片段依据的功能变化，解释架构变化、潜在影响及应复测的场景。展开「查看依据」可核对来源。Git 分析不发送验收需求。工作区改变后请重新比较。结论仅供参考，不会自动执行测试。
4. 如需核对已提交作业，在「更多选项」点「查询历史」并选择报告。按报告原始 SHA 复核版本。旧版缺少来源时显示无法定位，缺少侧别时不推测。取消只停止本机等待，已提交的作业请先查历史再决定是否重试。

例如，订单达到 5000 分时原本免运费，修改后恰好 5000 分仍须付费。对于能从两侧源码核实的简单比较，程序按 Git 版本顺序排列模型解释的两个分支结果，「全部改动」保留新旧条件及边界复测值。若出现「方向未核实」或 `UNVERIFIED_DIRECTION`，请对照原始片段复核。

遇到 `INVALID_SUGGESTION` 时，服务已丢弃不合规的建议。可核对改动、可能影响和原始片段，查询历史不会重新调用模型。若需再次生成，请点击「本地比较」再提交并授权。网络中断时优先查历史，同一预览重试复用原作业。详见 [DEV-007 复核](evidence/M3/DEV-007/verification.md#pr-复核)。

固定样例的「重放样例」只发送空对象，展示 DEV-006 的冻结响应，不会将本机 Git 差异发给样例服务。样例项目的条件与冻结报告不同，出现过期提示符合预期。详见 [DEV-008 实测与截图](evidence/M3/DEV-008/verification.md)。

### 在独立 Compose 项目中部署

准备支持 Linux 容器和 BuildKit 的 Docker、Compose v2（含 `--wait`）、网络和宿主机 JDK 21–25。部署冒烟另需 Python 3.10+。从仓库根目录复制 `deploy/.env.example` 为 `deploy/.env`，只在本机填入新生成的随机数据库密码 `DEV_CHECK_DB_PASSWORD`。复用同一数据卷时保持密码不变。可选 `DEV_CHECK_HTTP_PORT` 默认 18081。用独立终端，确保现有同名环境变量没有覆盖该文件。不要把真实密钥交给构建、版本库或客户端启动脚本。

~~~powershell
docker compose -p devcheck-m4 -f deploy/compose.yaml config --quiet
docker compose -p devcheck-m4 -f deploy/compose.yaml up --build -d --wait
docker compose -p devcheck-m4 -f deploy/compose.yaml ps
~~~

构建阶段用 Maven 编译 WAR 并复用 WildFly 35 配置器、JDBC 驱动和 SQL 迁移。运行阶段仅应用的 HTTP 端口绑定宿主回环，数据库留在项目默认网络。首次启动和重建会校验迁移。`/api/health/live` 只验证进程，`/api/health/ready` 需要数据库和模式校验。若连接失败，检查 app 与 db 是否均为 healthy，恢复后在桌面点击“重试连接”。

默认不调用模型，也不会自动替换为样例。显式选择外部后端时，模型功能可由部署者在服务端运行环境注入 `DEV_CHECK_MODEL_PROFILE=deepseek-flash` 和 `DEV_CHECK_MODEL_KEY` 后重建 app，仅在受信任主机上启用。拥有 Docker 管理权的用户能读取容器环境。每次业务请求仍需在桌面授权。检查配置只用 `config --quiet`，不要打印配置全文。

在专用测试栈执行 `python deploy/smoke.py -p devcheck-m4`。脚本会创建带唯一 ID 的项目、条件和空差异报告，重建 app，重启并暂时停止 db，核对 503 和恢复后完整历史。它会中断该栈，保留数据卷。接下来按下节启动桌面并核对相同项目 ID。用 `docker compose -p devcheck-m4 -f deploy/compose.yaml stop` 停止测试栈，`up -d --wait` 可复用原卷。不要给其他项目执行清卷操作。

### 使用已运行的后端

启动前在当前进程设置 `DEV_CHECK_BACKEND_URL`。Windows 可在仓库根目录执行以下命令，端口替换为已映射到宿主机的实际端口。

~~~powershell
$env:DEV_CHECK_BACKEND_URL = "http://127.0.0.1:18081"
.\Start-DevCheck.cmd
~~~

EXE、脚本和手动 JavaFX 入口使用同一规则。连接页手填地址优先，其次读取环境变量，两者均留空才使用默认本机后端。接受带端口的 HTTP 环回地址（127.0.0.1、localhost、[::1]），可带 /api。18080 仅通过「固定样例」选择。指定外部地址后启动器跳过数据库和后端启动，连接失败时核对右上角目标并点「重试连接」。切换目标会清除密钥和项目状态。显式地址即使是 8080 也只允许后端配置授权。PowerShell 可用 `Remove-Item Env:DEV_CHECK_BACKEND_URL` 清除当前会话设置后重启。

### 服务、端口与数据

以下流程适用于未指定外部地址的一键启动。

1. 首先检查 `127.0.0.1:8080/api/health/ready`。只复用状态为 UP 且模式为 REAL 的后端。端口被其他应用占用时会停止启动并提示，不会终止该应用或回退到固定样例。
2. 没有后端时，默认由 Docker 运行 PostgreSQL 16，容器名为 `devcheck-desktop-postgres`，仅绑定 `127.0.0.1:55433`。数据持久化在 `devcheck-desktop-data` 卷。请保留当前用户目录下的 `.devcheck/desktop-db.key` 随机口令文件，勿共享或提交到 Git。该库与下面开发 Compose 的 55432 数据库独立。
3. 如果已设置 `DEV_CHECK_DB_*` 环境变量，启动器改用已有 PostgreSQL。设置 `DEV_CHECK_DB_URL`（如 `jdbc:postgresql://127.0.0.1:55432/devcheck`）、`DEV_CHECK_DB_USER` 和 `DEV_CHECK_DB_PASSWORD`，在同一环境运行脚本。若仅设置密码，默认使用本机 55432、库和用户 devcheck。连接失败不会重置密码或清除数据。要改回自动管理的数据库，使用未设置这些变量的终端。
4. Windows 优先用原生 Docker CLI。若不可用，再尝试默认 WSL 发行版的 Docker，先使用普通账户，必要时使用 WSL 的 root 账户调用 Docker。macOS 和 Linux 使用本机 Docker CLI。已有真实服务或外部数据库时跳过 Docker 检查。
5. JDBC 就绪后再启动 WildFly（HTTP 8080、管理端口 19990），最后打开 JavaFX 并自动查询项目。请从客户端正常退出，等终端清理完成。启动器只停止自己启动的服务，保留数据卷；同一用户重复启动不会打开第二个工作台。手动运行的开发服务仍由原启动者管理。

### 如何核对一次验收

查看前一版界面实测的[输入需求](evidence/M5/workflow/criteria.png)、[多选与审核](evidence/M5/workflow/batch-review.png)、[逐项结果](evidence/M5/workflow/batch-report.png)和[旧版 Git 审查](evidence/M5/workflow/git-review.png)。旧截图中的需求选择已移除。截图来自临时测试项目。模型回复使用本机替身，特意安排了一次无效草稿和一项失败断言。

1. **输入需求**。打开项目，在「输入需求」写一句可验证的预期，例如“价格为负数时应拒绝，零和正数应接受”。选择相关源码，只有一个 Java 文件时已预选。编号可以留空。点「保存并生成测试」，按提示核对源码、快照与模型授权。
2. **审核测试**。多条需求可先分别「只保存需求」，在「批量生成与审核」多选并生成，每次最多两项并发。单击已完成的任务检查代码，核对预选的测试方法，按需调整勾选或补充已有测试，再点「确认并写入测试」。同名文件可预览独立类名。拒绝后可从历史测试代码重新打开。确认写入不执行 Maven。
3. **运行与结果**。核对测试套件，批准本机运行，再预览并确认上传这一次 XML。查看每条需求的状态和原因，失败时核对测试方法、预期和实际值或异常位置。详细编号与证据收在「查看本次证据」。运行判定无需模型密钥。

- 仅当本次运行完整、版本与摘要匹配、所有必需测试各有唯一通过记录时，条件才是 `VERIFIED`。其他条件的测试失败不会把它改成失败。
- 唯一命中的必需测试出现断言失败或错误时，该条件是 `FAILED`。跳过、缺测试、重复键、没有映射或运行不完整时，若没有可信的明确失败，则为 `NEEDS_EVIDENCE`。
- 上传时收到 `409 SNAPSHOT_CONFLICT`，请刷新需求、快照及映射，确认后重新运行。历史报告会保留原始结论。请勿用新快照编号重新标记旧 XML。

### 手动构建与开发检查

开发时可单独使用下列入口。安装 JDK 21 或更高版本，并让 `JAVA_HOME` 指向它。Maven Wrapper 会准备项目使用的 Maven 版本。

~~~powershell
.\mvnw.cmd -B -ntp clean verify
~~~

macOS 和 Linux 使用 `./mvnw -B -ntp clean verify`。默认构建覆盖契约、HTTP 替身、桌面客户端、本地运行器、服务端与运行环境单元测试，并打包 WAR。本地模块会在临时目录真实运行独立 demo，不需要启动数据库或图形界面。

### 启动 JavaFX 工作台

以下是固定样例回归流程，日常启动请使用上方的一键入口。在仓库根目录使用两个终端，终端 A 启动固定样例并保持运行。

~~~powershell
.\mvnw.cmd -pl devcheck-contracts test-compile exec:java
curl.exe -i http://127.0.0.1:18080/api/health/live
curl.exe -H "X-DevCheck-Fixture: failed" http://127.0.0.1:18080/api/projects/project-demo/acceptance-reports
~~~

终端 B 在同一 Maven reactor 编译并运行桌面端。Linux 和 macOS 将 `.\mvnw.cmd` 换成 `./mvnw`。

~~~powershell
.\mvnw.cmd -pl devcheck-desktop -am package -Pdesktop -DskipTests
~~~

1. 在「连接项目」选择 [demo](demo) 的副本，切换为「固定样例」，连接并恢复 DevCheck Demo。复制时保留 LF 换行，避免快照失配。
2. 「输入需求」选择 `src/main/java/demo/Price.java`，展开「编号与快照选项」，预览并确认上传。固定样例的 AC 为 `AC-DEMO-01`。本机后端可自行创建项目和条件。
3. 「审核测试」选择正常样例，生成并检查 `PriceTest.java`。拒绝不会写文件。批准写入只作用于测试目录，覆盖已有文件还要单独确认。
4. 在同一页核对勾选的 `rejectsNegative` 方法，确认并写入。在「运行与结果」审批后执行 Maven test，成功时 demo 有两份 XML。上传前可预览当次运行数据。
5. 「验收结果」可切换通过、失败、缺少证据三种固定响应。**FIXTURE 不代表模型输出或真实判定**，也不会保存编辑。草稿服务按请求授权。REAL 默认接入 DEV-005 确定性判定。仅在显式关闭此处理器的隔离环境中，提交运行才返回 `503 NOT_IMPLEMENTED`。

只运行受信任的单模块项目。项目的构建插件和测试拥有本机进程权限。执行器使用启动工作台的 Maven，默认上限 120 秒。旧报告移到所选项目的 `target/devcheck-previous-<runId>`，新 XML 限 10 MiB。源码上传前、XML 上传前均应检查敏感内容。桌面端只连接本机。

图形回归需可用的桌面会话。第一条命令按需启动并回收固定样例，已有样例会先检查模式。第二条需按 DEV-003 的隔离配置准备真实后端，跳过两项仅面向测试替身的场景。真实检查会创建项目，请使用独立测试库。命令、截图、XML 和验证结果见 [DEV-003 验证记录](evidence/M1/DEV-003/verification.md)。

~~~powershell
.\mvnw.cmd -pl devcheck-desktop -am test "-Dtest=WorkbenchIT" "-Dsurefire.failIfNoSpecifiedTests=false"
.\mvnw.cmd -pl devcheck-desktop -am test "-Dtest=WorkbenchIT" "-Dsurefire.failIfNoSpecifiedTests=false" "-Ddc.real=true"
~~~

### 真实后端

按 [运行环境说明](devcheck-it/README.md) 配置开发数据库，在 Git Bash 运行 `./devcheck-it/scripts/dev-env.sh start`。桌面端选择「REAL · 本机或容器后端」，连接后可创建项目、保存需求和快照、勾选测试方法并重新加载。联调完成后用 `./devcheck-it/scripts/dev-env.sh stop` 停止。请求格式、正常数据和错误场景见 [OpenAPI](devcheck-contracts/src/main/resources/openapi.json) 与 [HTTP 样例](devcheck-contracts/src/test/resources/http-fixtures.json)。维护后端时按契约用真实 REST/PostgreSQL 复验。

后端开发可使用既有的 PostgreSQL 16，或使用 Docker Compose 启动独立数据库。从 PowerShell 将本地开发密码读入进程环境，再运行 Compose：

~~~powershell
$env:DEV_CHECK_DB_PASSWORD = Read-Host '本地开发数据库密码' -MaskInput
docker compose -f deploy/compose.dev.yaml up -d --wait
docker compose -f deploy/compose.dev.yaml exec -T postgres pg_isready -U devcheck -d devcheck
~~~

连接地址是 `jdbc:postgresql://127.0.0.1:55432/devcheck`，用户名为 `devcheck`。开发 Compose 提供数据库。按 [集成套件说明](devcheck-it/README.md) 启动 WildFly 或运行 `./mvnw -pl devcheck-it -am verify -Pintegration`。完整容器化请使用[独立 Compose 栈](#在独立-compose-项目中部署)。

## 三个工程亮点

SE4AI、全面软件测试和容器化的实测结果见 [M4 验收记录](evidence/M4/acceptance.md)。已执行的基座检查见 [发布前验证](evidence/pre-release/verification.md)。
