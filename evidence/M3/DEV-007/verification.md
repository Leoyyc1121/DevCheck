# DEV-007 变更报告独立验证

2026-12-14，北京时间。基线 `1519282` 已通过 [M2 验收](../../M2/acceptance.md)。[实现 b1cb329](b1cb329.patch) · [脱敏输出](checks.txt) · [评估题集](../../../fixtures/ai-evaluation/manifest.json)

## 复现

使用 macOS arm64、OpenJDK 21.0.12.1、Maven 3.9.11、WildFly 35.0.1.Final 和独立 PostgreSQL 16.16。按 [集成环境说明](../../../devcheck-it/README.md) 设置测试数据库的 DEV_CHECK_DB_URL、DEV_CHECK_DB_USER、DEV_CHECK_DB_PASSWORD。以下命令从仓库根目录执行，不需要供应商密钥。

```sh
./mvnw -B -ntp -pl devcheck-ai,devcheck-server -am test
./mvnw -B -ntp -pl devcheck-it -am verify -Pintegration
shasum -a 256 fixtures/ai-evaluation/manifest.json
```

三条命令退出码均为 0。第一条通过 86 项。第二条包含前述模块，共通过 114 项常规测试和 13 项集成测试，失败、错误、跳过均为 0。集成测试分布为 ChangeFlowIT 1 项、DevCheckPlatformIT 8 项、DraftFlowIT 1 项、EvidenceFlowIT 3 项。

## 实测边界

| 条件 | 方法与观察 |
|---|---|
| AC-04、14、17 | ChangeFlowIT 用 [多层 Git 请求](../../../fixtures/git/change-job-request.json) 发起 REST 作业。按 AC-PRICE-01 rev1 解析正文，升级 rev2 后显式请求 rev1 仍取得原文。更换工作区快照后，旧键冲突返回 409。重启 WildFly，按原 SHA 和快照过滤历史，原作业报告逐字段相等，含来源侧别、AC 引用、建议和状态。V3 迁移只登记一次。 |
| AC-05、06、16 | 原 11 条变化保留，发送 6 条净改动和 4 条可能影响。未知触发改动、未知源返回 400。在请求里追加未关联片段，确认模型未收到该片段。替身引用它时整组建议丢弃，状态为 UNAVAILABLE，原因 INVALID_SUGGESTION，原始来源仍可回读。合法直接建议允许空影响列表。 |
| AC-13 | ChangeAdviceTest 检查常见假通过声明、额外执行字段、重复字段及无效 JSON。建议只保存为文本，不参与验收判定。格式与引用检查无法证明自然语言语义正确，仍需结合引文人工复核。 |
| AC-18 | 替身延迟 2.6 秒，作业时限 2 秒，模型提前结束等待。报告保留影响，建议为空且原因 MODEL_TIMEOUT。另在数据库测试中过期后两次尝试提交结果，作业保持 TIMEOUT，历史为空。保留有界队列和回滚回归。 |
| AC-20 | 本地 HTTP 替身覆盖后端配置与合成会话两条授权路径。改动请求体后旧授权失效，保留事实，未追加调用。空变化、未授权、同键重放、重启后读取同样不增加模型调用。显式禁用处理器时，重启前后均保持 503。 |

## 评估集交接

清单 SHA-256 为 `443025c77bc9393b91f882c14f4ba59e891d4f305fa5485992cc882a826fbf32`。EvaluationManifestTest 检查 10 个输入文件与独立预期文件的摘要、来源 ID 和重复计划。本地另将每题 sources 中的源码写到临时目录，按 [expected.json](../../../fixtures/ai-evaluation/expected.json) 中的参数和预期生成断言，使用 `javac --release 21 -proc:none` 编译并运行。10 个类的 38 组预期均吻合，包含异常分支。

本次未向真实供应商发请求。真实变更建议冒烟待单独授权，桌面联调待 DEV-008。part4 复核后由 M3 记录冻结提交和摘要。DEV-011 的首答 10 次与 Q02、Q05、Q09 各追加 2 次均未执行，当前无模型质量分数。
