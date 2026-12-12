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

macOS 和 Linux 使用 `./mvnw -B -ntp clean verify`。默认构建覆盖公共契约、HTTP 测试替身、服务端与运行环境单元测试，并打包 WAR。

桌面端可先启动只监听本机的 HTTP 替身，另开终端访问健康接口。返回带有 `X-DevCheck-Mode: FIXTURE` 的固定样例，方便在后端实现前开发界面和错误反馈。

~~~powershell
.\mvnw.cmd -pl devcheck-contracts test-compile exec:java
curl.exe -i http://127.0.0.1:18080/api/health/live
curl.exe -H "X-DevCheck-Fixture: failed" http://127.0.0.1:18080/api/projects/project-demo/acceptance-reports
~~~

替身仅供开发，不持久化状态。请求格式、正常数据和错误场景见 [OpenAPI](devcheck-contracts/src/main/resources/openapi.json) 与 [HTTP 样例](devcheck-contracts/src/test/resources/http-fixtures.json)。维护后端时按契约用真实 REST/PostgreSQL 复验。

后端开发可使用既有的 PostgreSQL 16，或使用 Docker Compose 启动独立数据库。从 PowerShell 将本地开发密码读入进程环境，再运行 Compose：

~~~powershell
$env:DEV_CHECK_DB_PASSWORD = Read-Host '本地开发数据库密码' -MaskInput
docker compose -f deploy/compose.dev.yaml up -d --wait
docker compose -f deploy/compose.dev.yaml exec -T postgres pg_isready -U devcheck -d devcheck
~~~

连接地址是 `jdbc:postgresql://127.0.0.1:55432/devcheck`，用户名为 `devcheck`。开发 Compose 提供数据库。按 [集成套件说明](devcheck-it/README.md) 启动 WildFly 或运行 `./mvnw -pl devcheck-it -am verify -Pintegration`。M4 验收后端与数据库的完整容器化。

## 三个工程亮点

SE4AI、全面软件测试和容器化的具体实测条件见 [M4](docs/tasks.md#m4)。已执行的基座检查见 [发布前验证](evidence/pre-release/verification.md)。
