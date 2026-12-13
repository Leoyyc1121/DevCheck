# DEV-004 验证记录

2026-12-13 · [已合并 PR #15](https://github.com/Leoyyc1121/DevCheck/pull/15) · [实现 05998b6](05998b6.patch) · [输出摘要](checks.txt)

在 macOS arm64、OpenJDK 21.0.12.1、WildFly 35.0.1.Final、独立 PostgreSQL 16.16 上验证。使用专用测试数据库。本节自动化测试的模型请求仅到本机 HTTP 替身，测试标记由测试代码生成。下方单独记录真实模型验证。

## 后端、契约和桌面单测

按仓库说明设置 DEV_CHECK_DB_URL、DEV_CHECK_DB_USER、DEV_CHECK_DB_PASSWORD 后，在仓库根目录执行以下命令。使用空闲的测试端口和独立数据库。

```sh
./mvnw -B -ntp verify -Pintegration
```

退出码 0。常规测试 50 项，集成测试 9 项，失败、错误和跳过各 0 项。DraftFlowIT 仅替换模型 HTTP 服务，真实启动 WildFly，使用 PostgreSQL 持久化并重启。DevCheckPlatformIT 单独关闭草稿处理器，保留首次访问及重启后的 503 断言。

| 条件 | 本轮结果 |
|---|---|
| AC-05、06 | 拒绝多余字段、缺字段、非 JSON、错误路径和未发送的引用。两个快照片段中只有当前 AC 绑定的一个片段传给替身。 |
| AC-07 | 成功草稿为 REVIEW_REQUIRED。JavaFX 取消请求、拒绝写入后测试目标文件均未创建。 |
| AC-13 | 对固定 FAILED 事实接受一致的受限文案。错误 AC、非法状态、假通过、错误证据和超时均返回空解释，由原有提交后处理逻辑保留确定性说明。 |
| AC-18 | 并发替身分别正常返回和超时。作业队列回归通过。真实供应商负载待测。 |
| AC-20 | 测试会话校验服务证明，拒绝请求体不符和重启后的旧授权。抽查 analysis_jobs、test_drafts、audit_events、作业响应和 server.log，未发现合成会话标记。两个不同授权的作业共调用两次替身，同键重放和重启后读取未增加次数。 |

## 桌面回归

在有图形桌面的机器上，分别准备 FIXTURE 服务和 REAL 后端。命令均从仓库根目录运行。下列参数按场景追加，不要对生产服务运行此套件。

```sh
./mvnw -B -ntp -pl devcheck-desktop -am test -Dtest=WorkbenchIT -Dsurefire.failIfNoSpecifiedTests=false
```

| 输出标签 | 启动条件和追加参数 | 结果 |
|---|---|---|
| gui-fix | 18080 固定样例，默认参数 | 3 项通过 |
| gui-off | WildFly 设置 devcheck.draft.disabled=true，追加 -Ddc.real=true | 3 项通过 |
| gui | 本地 HTTP 替身，追加 -Ddc.real=true -Ddc.draft.registered=true | 3 项通过 |
| session-gui | 同上，启动器两端共享临时会话配置，另加 -Ddc.draft.session=true，使用合成标记 | 3 项通过 |

四轮均 BUILD SUCCESS。图形测试复用了同一组用例，单独计数。后两轮用临时测试启动程序连接本机模型替身，WildFly 的 devcheck.test.modelPort 指向替身端口，响应根据请求中的 acId、snapshotId、sourceId 构造。模型替身不接收个人密钥。自动化的后端复现入口为 DraftFlowIT。

## 真实 DeepSeek 验证

2026-12-13 21:51（北京时间），在 PR #15 合并时的版本 `39e54a9` 上运行一次性本机测试，使用 JavaFX 工作台、DevCheckRuntimeHarness 拉起的 WildFly 及独立 PostgreSQL 16。正式运行关闭测试处理器和 HTTP 替身，使用官方 `api.deepseek.com` 的 `deepseek-flash`。一次性测试命令 `bash "$T/run.sh" live` 返回 `LIVE_PASS`，退出码为 0。临时脚本已清理。复验时可按照 [README 的模型设置](../../../README.md#模型设置) 分别选择两种授权方式，在 demo 副本上使用下述条件。

两次草稿使用示例 `demo/src/main/java/demo/Price.java`，验收条件为 AC-PRICE-01 第 1 版，检查负价格抛出 IllegalArgumentException。快照为 `snap-ad6dba95-02bb-4726-a5aa-ad50bb52f88c`。

| 授权方式 | 作业 | 状态 | 草稿 SHA-256 |
|---|---|---|---|
| JavaFX 桌面会话 | job-draft-99eb6f24-8d9d-4b91-a4e9-1c6e8fda8e3e | REVIEW_REQUIRED | 65c0e91e60bd6fd3466d099d2a571efbe92432e62c64abe5d33c1b08af2cc925 |
| 临时后端环境配置 | job-draft-9a3791a5-24c8-4d66-bbcd-960e9b85f0bc | REVIEW_REQUIRED | 1909fd0eb627e16287dbc93cfc7707d695e04142a842a1e91a80ed4b4fbeca73 |

两次均核对单一来源引用、草稿摘要及代码中是否包含 `Price`、`assertThrows` 和 `IllegalArgumentException`。桌面先取消授权，再确认生成并拒绝写入。示例目录文件清单和摘要未变，未编译或执行模型草稿。第三次真实调用使用固定 FAILED 判定和 ev1 证据，解释通过一致性验证。另以本地构造的矛盾回答验证回退。

检查两次运行的作业、草稿、审计表及 WildFly server.log、console.log，未发现本次密钥。临时数据库、服务进程、表单和测试目录均已清理。未向 Maven 传递真实密钥。GitHub Issue #3 已于 21:51:56 关闭。

## 合并后修正复核

2026-12-13，北京时间。基于合并 [PR #16](https://github.com/Leoyyc1121/DevCheck/pull/16) 后的 `462dbbf`，修正提交 [506d215](506d215.patch)。本轮为负责人委托的技术复核。组员在 `39e54a9` 的两种真实授权、作业编号和摘要保留在上节。本轮没有发送付费请求。供应商响应使用 HTTP 替身，真实运行判定仍等 DEV-005。

### 复现与结论

| 对应条件 | 复核操作和结果 |
|---|---|
| AC-05、06、07 | 旧版接受注释、字符串中的 `@Test` 和文件名不符的公开类。现用 JDK 语法树检查 Java 21 测试单元，拒绝这三种输入、语法错误、错误包名、错误注解导入和不可用的方法。显式导入、通配导入及完整 Jupiter 注解通过。只解析，不执行处理器或生成字节码。真实 WildFly 上的无效作业返回 `FAILED / INVALID_DRAFT`，前两份合法草稿仍为 `REVIEW_REQUIRED`，列表数量未增加。 |
| AC-07、20 | JavaFX 先取消授权再确认。替身共收到一次生成请求，拒绝后临时项目未写入测试。修改地址、清除密钥、错误服务证明、重启后旧授权和同键重放均有单独检查。 |
| AC-13、18 | 在真实仓储代码与 H2 上用可控时钟模拟 10 个条件，每次解释推进 5 秒。全部判定先提交，前 4 个补充说明，第 5 个在边界返回被舍弃，后 5 个不再调用。10 份报告仍可读，重放未增加调用。另验 5 秒单次上限及更短剩余时间。 |
| AC-18 | 桌面连接本地 HTTP 服务，缩短测试用上传时限。两次独立上传各只发一条 POST 和一条无模型授权的 GET。第一次恢复原运行，第二次返回其他 runId 被拒绝。生产值为上传 45 秒、整批解释 25 秒。 |
| AC-20 | 使用临时 POM，以是否收到合成环境标记激活检查。旧脚本触发了该检查，修正后相同输入在 Maven 中不可见，独立启动进程仍取得预期标记。另用合成值检查桌面与 Docker 环境过滤。 |
| AC-20 | 临时离线探针用同一启动会话中的两份独立客户端标记和一份后端标记并发调用 `ModelAccess.resolve`。15 轮共 45 个请求上下文匹配，30 次错误请求绑定被拒绝。只比对合成值，不打印内容，不检验供应商计费。 |

### 测试环境和命令

Windows、Temurin 25.0.4.1、Maven Wrapper 3.9.11、WildFly 35.0.1.Final、独立 PostgreSQL 16。项目按 Java 21 编译。设置测试数据库环境，使用空闲的测试端口和临时运行目录。以下命令从仓库根目录执行，`$runtime` 指向本次独立 WildFly 目录。

~~~powershell
.\mvnw.cmd -B -ntp -pl devcheck-it -am verify -Pintegration "-Ddevcheck.it.http.port=18715" "-Ddevcheck.it.mgmt.port=19715" "-Ddevcheck.it.runtime.dir=$runtime"
.\mvnw.cmd -B -ntp -pl devcheck-desktop -am verify
.\mvnw.cmd -B -ntp -pl devcheck-it -am test "-Dtest=DevCheckLauncherTest" "-Dsurefire.failIfNoSpecifiedTests=false"
.\Start-DevCheck.cmd
~~~

以上命令退出码均为 0。最后一轮启动器测试包含新增的入口隔离用例，按测试类去重后统计。JavaFX 另用临时启动程序运行仓库 `WorkbenchIT`，使用 JUnit Platform 1.13.4、独立数据库、REAL 服务和本地 HTTP 模型替身。参数为 `dc.real=true`、`dc.draft.registered=true`、`dc.draft.session=true`，服务与客户端共享本轮生成的会话配置。复验步骤见上方桌面回归。测试输出摘要见 [checks.txt](checks.txt)。

- 常规测试 72 项。contracts 11、ai 8、server 15、it 10、local 17、desktop 11。后端集成 9 项，JavaFX 3 项。合计 84 项通过，失败、错误、跳过均为 0。
- Windows 一键入口另验，看到 `DevCheck desktop connected: REAL /api/projects` 后关闭测试窗口，正常退出。三个临时数据库容器均已清理。WSL 下对 POSIX 一键脚本和开发服务的 start、status 做了语法和环境传递检查，使用模拟 JDK 与 Maven，未在 macOS 和 Linux 原生桌面复跑。
- 以上复核只证明分项行为。语法树检查不能保证类型解析、编译或断言质量。M2 须在同一候选版本上复验真实草稿、人工审批、实际运行报告和解释。

## 阶段待验收

- DEV-005 交付后验证真实运行报告、解释回退及跨模块行为。当前仅在固定 Facts 验证解释，允许的文案限于与判定一致的中英文句子。
- part4 人工复核及 M2 集成验收均待完成。
