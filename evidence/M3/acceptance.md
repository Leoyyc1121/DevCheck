# M3 集成验收 · 完整变更报告与产品体验

2026-12-14（北京时间） · **验收通过，M4 可以开工。** 负责人已审阅并确认本页结果及题集，决定见[人工决定](#人工决定)。

| 验收范围 | 版本与证据 |
| --- | --- |
| 功能候选 | [ebcd6d9](https://github.com/Leoyyc1121/DevCheck/commit/ebcd6d9d438dcca36d790918d63080d5e36c6f57) · 基于 [PR #19](https://github.com/Leoyyc1121/DevCheck/pull/19) 和 [PR #20](https://github.com/Leoyyc1121/DevCheck/pull/20) · [本次修复补丁](ebcd6d9.patch) |
| 验收依据 | [阶段清单](../../docs/tasks.md#m3) · [M2 交接](../M2/acceptance.md#m3-交接) · [DEV-007](DEV-007/verification.md) · [DEV-008](DEV-008/verification.md) |
| 运行环境 | Windows、Temurin 25.0.4.1（目标 Java 21）、JavaFX 21.0.11、Maven Wrapper 3.9.11、WildFly 35.0.1.Final、PostgreSQL 16.16。使用独立的测试库和临时 Git 目录，未改动用户工程。 |
| 检查数 | [日志与命令](checks.txt)中全仓构建 138 项常规测试和 13 项集成测试，另跑 6 项 WorkbenchIT 图形测试。去重共 157 项，失败、错误、跳过均为 0。另一次运行中的 6 项 ChangeReportTest 已在全仓计数。 |
| 证据边界 | 同一候选代码完成以下实验后提交。JavaFX 测试驱动自动执行界面步骤，真实密钥和本次调用由负责人在客户端确认。界面截图来自实际场景。负例和草稿使用本地 HTTP 替身，未向外发送用户项目。 |

## 人工复核重点

**变更建议。** 本次请求使用 deepseek-flash，第一次即返回 AVAILABLE，两条建议通过结构及引用校验。没有第二次请求。下表按[原始建议和编号](checks.txt)对照[固定输入](../../fixtures/git/change-job-request.json)。建议仍需由开发者自行验证。

| 模型建议 | 来源与技术复核 |
| --- | --- |
| 检查重命名后的优惠券导入 | [归档第 3 行](citation.png)显示 CouponCheckout 仍导入 demo.legacy.LegacyCoupon。旧类已移到 demo.pricing.CouponPolicy。建议检查失效导入有依据。模型没有运行编译器。 |
| 检查折扣超过 5000 分的订单调用方 | PriceService 新增大于 5000 时抛出异常的限制，等于 5000 不触发该限制。OrderService 第 3 行导入了 PriceService。建议检查 5000 与 5001 的边界有依据。导入关系不能证明业务一定传入了超限值。 |

**桌面交互。** 对照[真实建议](suggestions.png)、[重启后历史](history.png)、[超时降级](timeout.png)和[实际测试报告](mixed.png)，可核对版本、来源和三种判定。下方题集及评分规则已随本次验收确认。

## 从比较到历史

1. 按 [DEV-006 说明](../../fixtures/git/README.md)重新生成多层 Git 样本。先尝试不存在的分支，收到 INVALID_INPUT。该样本 main 已包含后续提交，改用固定基准 aa6401324ab023dd5d74d8faa2da1712fc9806b0 重试，关联 AC-PRICE-01 r1（Check the original price limit）。临时驱动首次误以当前 main 为基准，行数断言阻止提交。改用固定 SHA 后，除本次幂等键外，界面预览与样本一致。
2. 已提交、暂存、未暂存、未跟踪四层均存在。6 项净变化、1 项抵消、4 项跳过、4 条一跳影响。另有 2 项敏感内容在本地排除。取消第一次预览，历史为空。负责人在客户端输入会话密钥并确认，执行 1 次真实请求。数据库只新增 1 份对应报告。引用完整性检查和原始事实逐项比对通过。
3. 关闭客户端并重启服务，逐字段核对 REST 历史。临时工作区新增文件后重新打开项目，报告标为过期，仍可查看原工作区归档第 3 行。干净 Git 基准提交返回无净变化，模型调用计数不增加。跨请求、错文件和错版本引用由 ChangeFlowIT、ChangeSourceBindingTest 等检查。
4. **修正重试。** 修正前相同内容总生成同一个键，已经保存在数据库的超时报告会一直重放。新增回归断言先失败。修正后同一份预览复用原键，主动重新比较才会获得新键。18841 端口的真实后端使用本地延迟模型，第一次 MODEL_TIMEOUT 时保留了全部事实。重新比较后先拒绝授权，未增加请求。随后确认，得到 1 条替身建议，旧报告和新报告都能读取，工作区摘要一致。
5. 980 × 650 最小窗口实测比较、提交和重试。WorkbenchIT 另覆盖取消等待、历史坏引用隔离、项目 B 先返回且 A 的旧响应晚到时仍展示 B、断线与模式不符。启动器检查验证显式指定目标时不自启服务，真实客户端已分别连接 18840 与 18841。

## 测试验收回归

复制公开 demo 到临时目录，在真实后端保存三条条件并上传快照。草稿网络端用本地替身控制超时和返回内容，JavaFX 审批点击均为自动化。先取消授权与等待，再触发 MODEL_TIMEOUT。重试成功后，在批准前改动源码，写入被阻止。恢复目录后重新审批，写入拒绝负数的测试。取消首次运行没有生成构建产物。

| 实测 | Maven / XML | AC-NEGATIVE | AC-ZERO | AC-ROUND |
| --- | --- | --- | --- | --- |
| 正常测试 | 退出 0，2 份 XML | VERIFIED | VERIFIED | NEEDS_EVIDENCE |
| 将临时 ZeroTest 中对 0 的期望改成 1 | 退出 1，2 份 XML | VERIFIED | FAILED | NEEDS_EVIDENCE |

两次真实运行均经上传、后端解析和数据库读回。第二次为故意制造的失败，用于验证已通过的其他测试不会被连带误判。没有映射的条件保持缺证据。切换至空差异项目后，旧草稿的晚到结果未覆盖当前页面。第一次临时验收驱动缺 Maven 路径，按启动器读取 desktop-launch.txt 第一行后在新库完整复跑。

## M4 交接

- **DEV-009 · part4** 可沿用 [集成测试环境](../../devcheck-it/README.md)和 [JavaFX 检查步骤](DEV-008/verification.md)。仓库管理员可推送，GitHub Actions 已启用并允许全部 Actions。M4 负责建立 CI、覆盖率和 28 条 AC 索引。本轮没有把 CI 配置或覆盖率记为达标。
- **DEV-010 · part2** 已构建 WAR 并运行迁移、就绪检查和外部地址连接。Docker Engine 29.1.3 可用。本机缺少默认 Compose 插件，使用临时 CLI 配置加载 Compose 2.40.3，开发配置检查通过。其他环境应提供 Docker Compose v2。新镜像、隔离网络与持久卷实测归 M4。
- **DEV-011 · part3** 使用 [清单 dev007-v1](../../fixtures/ai-evaluation/manifest.json)及[独立预期](../../fixtures/ai-evaluation/expected.json)。来自 [b1cb329](https://github.com/Leoyyc1121/DevCheck/commit/b1cb32931efa7fd00794af0387d70a8ab67319f7)，候选 ebcd6d9 内容相同。清单 SHA-256 为 443025c77bc9393b91f882c14f4ba59e891d4f305fa5485992cc882a826fbf32。10 份输入、1 份预期摘要均一致。临时驱动用 javac --release 21 编译题目并执行 38 组独立预期，差异 0。
- **评分和预算** 只计原始 10 次首答，编译至少 8/10，来源合法 10/10，另测虚假通过误接收 0。Q02、Q05、Q09 各追加 2 次观察波动，不替换首答。负责人预留人民币 5 元、最多 16 次，任一上限先到即停。正式评测须单独授权，本轮未执行。题集核对不是模型质量得分。
- **AI4SE** [阶段记录与对话摘要](../../docs/decisions.md)和此处的候选版本共同作为前期基线。DEV-002 至 DEV-008 各有一份 1–3 段摘要。沿用发布前、M1、M2 和 M3 的真实补丁，DEV-011 继续审计。影响已验证行为的改动需要复测。

## 人工决定

2026-12-14，项目负责人审阅本记录及截图后确认“由我作为负责人替代本次两项复核，冻结题集并放行 M4”。本阶段由负责人作出验收决定，替代原定 part4 对 DEV-007 及题集、part2 对 DEV-008 的复核。没有将本次审阅记作两名组员亲自签署。此决定仅适用于 M3。功能、评估题集与此前的 AI4SE 记录以 ebcd6d9 为冻结基线，本次验收材料随后的文档提交归档。M4 仍按原分工执行，M5 等待 M4 验收。
