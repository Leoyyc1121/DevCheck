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

## 阶段待验收

- DEV-005 交付后验证真实运行报告、解释回退及跨模块行为。当前仅在固定 Facts 验证解释，允许的文案限于与判定一致的中英文句子。
- part4 人工复核及 M2 集成验收均待完成。
