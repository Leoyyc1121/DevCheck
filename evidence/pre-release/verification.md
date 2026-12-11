# 发布前基座验证

日期为 2026-12-11。工作范围是发布前基座和组员可领取的实施任务。

| 检查 | 实际结果 |
| --- | --- |
| `.\mvnw.cmd -B -ntp clean verify` | Temurin 21.0.13.1 + Maven 3.9.11，退出码 0。3 个测试通过，0 失败、0 错误、0 跳过。 |
| HTTP 替身及契约 | 已通过启动真实 loopback HTTP 服务的契约测试。OpenAPI 中 17 个操作均有对应样例，测试包括声明的错误场景、三个验收状态和未知路由。 |
| 独立启动 | 通过 `exec:java` 启动替身。实测健康接口返回 HTTP 200 和 `FIXTURE` 标识，验收报告的 `failed` 场景返回 `FAILED`。 |
| 发布清单 | 11 个实施 Issue、5 个 Milestone、28 条 AC 和 11 个 AI 摘要小节一致。核对 162 处文档链接或标题锚点。 |
| 开发数据库 | 已准备 PostgreSQL 16 的开发配置和启动说明。当前主机找不到 Docker 入口，真实 PostgreSQL 启动及 Jakarta EE 联调未运行，留在 DEV-002。 |

组员实施入口见 [任务与领取说明](../../docs/tasks.md#发布与领取)。`FIXTURE` 响应属于开发替身，产品验收由各 Milestone 在实现后执行。远程发布待操作。
