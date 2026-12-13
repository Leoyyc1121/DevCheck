# DevCheck | 软件交付前验收与变更助手

DevCheck 面向交付 Java/Maven 项目的开发者。用户录入验收条件并选取源码，AI 起草 JUnit 5 测试，用户审核后在本机运行。软件根据真实测试报告判定通过、失败或缺少证据。用户也能比较 Git 基准分支和当前工作区，查看改动、可能影响及验证建议。

需求分析和设计由项目负责人完成。[DEV-002 后端](https://github.com/Leoyyc1121/DevCheck/issues/1) 已合入主分支。[DEV-003 桌面](https://github.com/Leoyyc1121/DevCheck/issues/2) 和后续工作包请使用 [跨模块契约 0.2](docs/design.md#跨模块契约-02)。其余 Issue 按 [Milestone](https://github.com/Leoyyc1121/DevCheck/milestones) 验收结果开工。

| 文档 | 内容 |
| --- | --- |
| [spec.md](docs/spec.md) | 项目范围、28 条验收条件和期末提交要求 |
| [design.md](docs/design.md) | 架构、数据模型和接口职责 |
| [tasks.md](docs/tasks.md) | 11 个实施 Issue、5 个 Milestone 与发布/领取规则 |
| [decisions.md](docs/decisions.md) | 五阶段 AI4SE 以及发布前工作和各 Issue 的对话摘要 |

## 本地启动

安装 JDK 21，并让 `JAVA_HOME` 指向它。Maven Wrapper 会准备项目使用的 Maven 版本。

~~~powershell
.\mvnw.cmd -B -ntp clean verify
~~~

macOS 和 Linux 使用 `./mvnw -B -ntp clean verify`。默认构建覆盖契约、HTTP 替身、桌面客户端、本地运行器、服务端与运行环境单元测试，并打包 WAR。本地模块会在临时目录真实运行独立 demo，不需要启动数据库或图形界面。

### 启动 JavaFX 工作台

在仓库根目录操作。首次体验用两个终端。终端 A 启动固定样例，保持运行。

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
2. 「需求与快照」选择 `src/main/java/demo/Price.java`，预览并确认上传。固定样例的 AC 为 `AC-DEMO-01`。本机后端可自行创建项目和条件。
3. 「审核草稿」选择正常样例，生成并检查 `PriceTest.java`。拒绝不会写文件。批准写入只作用于测试目录，覆盖已有文件还要单独确认。
4. 「测试映射」核对 `demo.PriceTest#rejectsNegative`，填写确认人并确认。「本地运行」审批后执行 Maven test，成功时 demo 有两份 XML。上传前可预览当次运行数据。
5. 「验收报告」可切换通过、失败、缺少证据三种固定响应。**FIXTURE 不代表模型输出或真实判定**，也不会保存编辑。真实服务的草稿和判定处理器由 M2 接入，当前明确返回 `503 NOT_IMPLEMENTED`。

只运行受信任的单模块项目。项目的构建插件和测试拥有本机进程权限。执行器使用启动工作台的 Maven，默认上限 120 秒。旧报告移到所选项目的 `target/devcheck-previous-<runId>`，新 XML 限 10 MiB。源码上传前、XML 上传前均应检查敏感内容。桌面端只连接本机。

图形回归需可用的桌面会话。下面两条命令分别需要运行中的固定样例和默认模式真实后端。真实检查会创建项目，请使用独立测试库。命令、截图、XML 和验证结果见 [DEV-003 验证记录](evidence/M1/DEV-003/verification.md)。

~~~powershell
.\mvnw.cmd -pl devcheck-desktop -am test "-Dtest=WorkbenchIT" "-Dsurefire.failIfNoSpecifiedTests=false"
.\mvnw.cmd -pl devcheck-desktop -am test "-Dtest=WorkbenchIT" "-Dsurefire.failIfNoSpecifiedTests=false" "-Ddc.real=true"
~~~

### 真实后端

按 [运行环境说明](devcheck-it/README.md) 配置开发数据库，在 Git Bash 运行 `./devcheck-it/scripts/dev-env.sh start`。桌面端选择「本机后端」，连接后可创建项目、保存需求和快照、更新映射并重新加载。联调完成后用 `./devcheck-it/scripts/dev-env.sh stop` 停止。请求格式、正常数据和错误场景见 [OpenAPI](devcheck-contracts/src/main/resources/openapi.json) 与 [HTTP 样例](devcheck-contracts/src/test/resources/http-fixtures.json)。维护后端时按契约用真实 REST/PostgreSQL 复验。

后端开发可使用既有的 PostgreSQL 16，或使用 Docker Compose 启动独立数据库。从 PowerShell 将本地开发密码读入进程环境，再运行 Compose：

~~~powershell
$env:DEV_CHECK_DB_PASSWORD = Read-Host '本地开发数据库密码' -MaskInput
docker compose -f deploy/compose.dev.yaml up -d --wait
docker compose -f deploy/compose.dev.yaml exec -T postgres pg_isready -U devcheck -d devcheck
~~~

连接地址是 `jdbc:postgresql://127.0.0.1:55432/devcheck`，用户名为 `devcheck`。开发 Compose 提供数据库。按 [集成套件说明](devcheck-it/README.md) 启动 WildFly 或运行 `./mvnw -pl devcheck-it -am verify -Pintegration`。M4 验收后端与数据库的完整容器化。

## 三个工程亮点

SE4AI、全面软件测试和容器化的具体实测条件见 [M4](docs/tasks.md#m4)。已执行的基座检查见 [发布前验证](evidence/pre-release/verification.md)。
