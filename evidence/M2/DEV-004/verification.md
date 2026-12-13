# DEV-004 验证记录

2026-12-13 · [草稿 PR #15](https://github.com/Leoyyc1121/DevCheck/pull/15) · [实现 05998b6](05998b6.patch) · [输出摘要](checks.txt)

在 macOS arm64、OpenJDK 21.0.12.1、WildFly 35.0.1.Final、独立 PostgreSQL 16.16 上验证。使用专用测试数据库。模型请求仅到本机 HTTP 替身，测试标记由测试代码生成。未向外部模型发送数据。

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

## 待验收

- 使用授权的 DeepSeek 额度，在一键启动的桌面端和独立后端配置上分别生成真实草稿。记录脱敏后的作业、修订、快照、来源、摘要和拒绝写入结果，核对异常路径和 Maven 子进程隔离。
- DEV-005 交付后验证真实运行报告、解释回退及跨模块行为。当前仅在固定 Facts 验证解释，允许的文案限于与判定一致的中英文句子。
- part4 人工复核及 M2 集成验收均待完成。
