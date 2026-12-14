# M2 集成验收 · 真实验收闭环与 Git 事实

2026-12-14（上海时间） · [候选版本 62a0f40](https://github.com/Leoyyc1121/DevCheck/commit/62a0f40) · [M2 清单](../../docs/tasks.md#m2)

**结论　M2 通过，开放 M3。** 负责人亲自确认草稿、映射、运行、上传和第二轮解释授权，审阅技术复测、Git 和模型结果后明确同意放行。按负责人决定，本次由本人替代原定的 part3 Git 复核与 part4 模型复核，不代记组员已操作。此安排仅适用于 M2。DEV-007 与 DEV-008 可以并行开工。

| 工作包 | 本轮核验 | 原提交与独立验证 |
|---|---|---|
| DEV-004 · AC-05–07、13、18、20 | 真实会话授权、草稿恢复与审批、拒绝副作用、授权隔离、解释校验 | [模型与草稿](DEV-004/verification.md) |
| DEV-005 · AC-04、10–13、17、19、22 验收部分 | 真实 Maven XML、确定性三态、回滚、重放、历史重启 | [验收引擎](DEV-005/verification.md) |
| DEV-006 · AC-02、14–16 的本地部分 | 重建 Git、核对四层来源与净变化、静态一跳影响、前后端共用样本 | [Git 事实](DEV-006/verification.md) |

## 本轮修正

1. 基线 `7a0253e` 在 `EvidenceFlowIT` 上重放顺序不稳定。人为把三条报告的创建时间设为相同，原版把 PASS、NONE、FAIL 排成 FAIL、NONE、PASS。修复后，同键重放与并发提交的第二次命中都按原请求的条件 ID 和修订号恢复顺序，不重新判定。保留逐项断言。见 [c74f1be](c74f1be.patch)。
2. 原 HTTP 演示数据和实际 Git 样本的 SHA、路径不同。保留原有场景，给作业和历史端点增加四个直接读取冻结请求的场景。契约检查逐项比较事实与来源，并拒绝越界引用。见 [1b9a8a2](1b9a8a2.patch)。
3. 首次尝试误用了跟踪标识，草稿失败，未落库草稿。旧版仅记录 ANALYSIS_FAILED，随后模型列表返回 401。改用正确凭据后列表恢复。新版作业只传递供应商 HTTP 状态码，桌面用本地文案说明，不回显响应正文。用带私有标记的 HTTP 401 替身验证作业失败、无额外草稿和无标记泄露。见 [62a0f40](62a0f40.patch)。

## 真实桌面验收

使用未改动的 [demo](../../demo) 的 pom.xml 和 src 副本，另加下方故障对照。临时 Java 驱动按 WorkbenchIT 的方式打开正式 JavaFX 工作台，连接真实 WildFly 与隔离 PostgreSQL。驱动准备条件与公开的 Price.java 快照，选中 AC-NEGATIVE。负责人在「模型设置」输入官方凭据，确认一次草稿生成。没有用固定草稿、固定判定或脚本处理器替代此次业务请求。

DeepSeek `deepseek-flash` 返回作业 `job-draft-3d3b280b-06a6-40ee-87a8-6975966cc0cf`，草稿 `draft-728981dc-0b21-4ba4-b916-d870c5222011` 为 REVIEW_REQUIRED。自动拒绝前后全目录的文件路径与 SHA-256 相同，未产生 target。清除密钥后刷新项目，恢复的草稿正文与原稿相同。负责人审阅后批准写入、确认两条精确映射、批准 Maven 运行并预览上传。文件 SHA-256 与数据库草稿摘要一致。

**首轮**　`90f0633b-1a6c-4eaf-92e1-7a1a33a63173`，快照 `snap-3ddabddc-1b58-4c25-a8dd-418a0296ffbd`。运行完整，Maven 因预设断言失败退出 1。未授权解释时保留确定性说明。表内均为修订 1。

| 条件 | 映射与 XML 用例 | 实际结果 | 证据 |
|---|---|---|---|
| AC-NEGATIVE | v1 · [demo.PriceTest#rejectsNegative](reports/TEST-demo.PriceTest.xml) | VERIFIED，负价触发预期异常 | `evidence-ec34ccaa-0c40-4e88-becb-5c0377a57b50` |
| AC-LIMIT | v1 · [demo.LimitTest#rejectsAboveLimit](reports/TEST-demo.LimitTest.xml) | FAILED，未拒绝 10001 分，TEST_FAILED | `evidence-db921049-5fc6-416e-9901-a9925be79d33` |
| AC-ROUND | v0 · 无必需测试 | NEEDS_EVIDENCE，NO_MAPPING | 无。未用 [ZeroTest](reports/TEST-demo.ZeroTest.xml) 的通过替代证据 |

三份磁盘 XML 与上传正文、数据库文件行及 SHA-256 一致。另有三条用例行和三条判定。核对版本、原因码、映射与证据 ID 后重启 WildFly，项目、映射、草稿、作业和运行报告五个 GET 的 JSON 都与重启前一致，桌面再次查询得到相同三态。见[真实界面](three-states.png)和[脱敏检查记录](checks.txt)。公开 XML 去除了环境属性和标准输出。原始摘要对应本地原件。

**授权解释复跑**　恢复同一项目后，负责人确认本地运行及解释授权。第二轮 `8c365ebe-8f6e-4fc1-9387-d1465fe76b11` 使用相同快照、测试套件和映射。数据库三条说明均为 `VALIDATED_PROVIDER`。模型仅收到确定性事实。两轮的判定和原因逐项相同，证据 ID 分属各自的运行。两次运行累计 12 条证据、6 条判定，旧结果不变。见[解释界面](explained.png)和[本轮 XML](reports/explained/)。

## 环境与复现

Windows、Temurin 25.0.4.1、Java 21 编译目标、Maven Wrapper 3.9.11、WildFly 35.0.1.Final、PostgreSQL 16。后端与集成套件分别使用独立数据库。通过进程环境提供专用 DEV_CHECK_DB_URL、DEV_CHECK_DB_USER、DEV_CHECK_DB_PASSWORD。构建终端不配置模型凭据。以下命令从仓库根目录执行，`$runtime` 指向本轮单独的 WildFly 运行目录。先关闭占用 launcher-lib 的启动器。

~~~powershell
.\mvnw.cmd -B -ntp verify "-Pintegration,launcher" "-Ddevcheck.it.runtime.dir=$runtime" "-Ddevcheck.it.http.port=18818" "-Ddevcheck.it.mgmt.port=19818"
.\Start-DevCheck.cmd
~~~

最终完整构建退出 0，120 项常规测试和 12 项集成测试通过，失败、错误、跳过均为 0。手动引导的两次真实桌面运行另计。曾在运行验收窗口时并行打包，Windows 占用 launcher-lib 导致复制失败。关闭对应进程后原命令全量复跑通过。

- 桌面复现时按 [README](../../README.md#模型设置) 打开 demo 副本，选择 `src/main/java/demo/Price.java`，录入上述三条条件并上传快照。负价需求为「Price 的构造函数收到 -1 分必须抛出 IllegalArgumentException。用 demo.PriceTest 类的 rejectsNegative 方法验证这个条件，使用 JUnit 5 assertThrows。」拒绝后刷新项目，选择历史草稿，再审阅写入。模型结果可能不同，写入前核对精确键。
- 上限故障对照为 `src/test/java/demo/LimitTest.java`。舍入条件不配置映射。用一键启动入口重启时，选回同一目录并恢复项目再查历史。
- 真实故障与修复、跳过和异常另由 EvidenceFlowIT 验证。WorkspaceTest 复测编译失败、超时、取消和运行中改动。核心与仓储测试复测空映射、失败加缺项、重复键、过期或损坏 XML、解释超时和虚假通过。DevCheckPlatformIT 重启为两个处理器均显式关闭的部署，验证 503 和旧历史。DraftFlowIT 在真实容器和数据库上使用本地 HTTP 替身覆盖拒绝与错误响应。
- 离线探针只用合成标记，并发核对两个会话来源与环境配置共 45 个请求上下文，30 个错误绑定被拒绝。临时 demo 的 Maven 子进程测试确认模型密钥和会话秘密变量均为空。11 张业务表、客户端和服务日志以及本地运行包未检出凭据特征。未公开原始环境、供应商响应和个人配置。

~~~java
package demo;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertThrows;
class LimitTest {
    @Test void rejectsAboveLimit() {
        assertThrows(IllegalArgumentException.class, () -> new Price(10001));
    }
}
~~~

## M3 交接

DEV-006 重建的 main 基准为 `aa6401324ab023dd5d74d8faa2da1712fc9806b0`，推进后 HEAD 为 `d42d8de21746226404ee269c177e781fa8b66810`。已提交、暂存、未暂存、未跟踪四层共同形成 11 条记录。6 项净变化，TaxRounding 抵消，超限、二进制、链接和排除目录各跳过一项。ObsoleteAudit 删除，LegacyCoupon 重命名为 CouponPolicy。14 个来源形成 4 条静态一跳影响，敏感文件只在本地计数。空样本净变化为 0。重建 JSON 与冻结请求按结构比较一致。摘要按 Git 中 LF 字节计算，详见 [checks.txt](checks.txt)。

- **DEV-007 · part3** 使用 [Git 请求](../../fixtures/git/change-job-request.json)、[空请求](../../fixtures/git/empty-change-job-request.json)、[独立预期](../../fixtures/git/expected-oracle.json) 和 [OpenAPI 0.3](../../devcheck-contracts/src/main/resources/openapi.json)。先创建 AC-PRICE-01 修订 1。复用 `devcheck-ai` 的 ChatClient、`devcheck-server` 的 ModelAccess、ChangeJobHandler、AnalysisJobRepository 和 ChangeReportRepository。M3 实现建议生成、来源校验与真实变更历史，当前未注册变更处理器仍返回 503。
- **DEV-008 · part1** 使用 `devcheck-local` 的 GitAnalyzer 和 DiffFacts。按[样本说明](../../fixtures/git/README.md)运行 FixtureServer。对 `GET /api/projects/project-demo/change-reports` 与 `GET /api/jobs/job-{场景}` 使用相同的 `X-DevCheck-Fixture` 场景名。gitSuccess 返回带引用的合成建议，gitEmpty 不请求模型，gitDegraded 保留事实并说明降级，gitLegacy 无归档来源。二者均为 FIXTURE。旧版缺 side、超时、排队场景仍可用。M3 再以真实变更服务联调。

~~~powershell
.\mvnw.cmd -B -ntp -pl devcheck-local,devcheck-contracts -am test
.\mvnw.cmd -B -ntp -pl devcheck-contracts test-compile exec:java
~~~
