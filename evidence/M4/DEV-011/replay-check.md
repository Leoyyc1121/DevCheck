# DEV-011 在 M5 代码上回放冻结评测

2026-12-15，macOS arm64、OpenJDK 21、Maven Wrapper 3.9.11。基线 `f39d3ac`，测试修正 [0ba62af](0ba62af.patch)。本次只检查离线回放。未请求模型，未执行模型生成的草稿。

`7ca3100` 更新了生产草稿提示，要求针对门槛前后分别生成测试方法。[题集清单](../../../fixtures/ai-evaluation/manifest.json) 仍指定 M3 的 `ModelTasks.draft`。在 `f39d3ac` 上，首份历史回答的模板摘要与新模板不一致，`DraftEvaluationTest.replayPublicAnswersWithoutNetwork` 失败。常规 `./mvnw -B -ntp test` 退出 0，157 项通过，该命令未启用本评测。

## 检查方法

从仓库根目录执行，不设置任何模型凭据。

```sh
./mvnw -B -ntp -pl devcheck-it -am verify -Pai-evaluation -Ddc.eval.mode=offline
```

- 从 `aa75ae1` 导出的独立目录首次运行时，`WorkspaceTest.processTreeAndSourceChanges` 读到空 PID。单独重跑上述命令退出 0，62 项通过。此处未改工作区测试。
- 修正后在 `0ba62af` 上执行，退出 0。contracts 14、ai 23、local 20、it 16，共 73 项，失败、错误和跳过均为 0。16 份原始回答均通过绑定检查，10 份首答来源全部匹配。保留[原始评分与范围](verification.md)，这些结果仅用于复核历史。
- 归档原文从 `ebcd6d9` 提取，与 `aa75ae1` 相同。每份记录仍需匹配原模板、请求、回答、顺序和用量。另按 `7ca3100` 的模板摘要核对当前生产代码。后续修改生产提示时须单独复核，历史回答不能用作新提示效果的证据。

## 两个反例

以下仅在临时副本中逐项修改，每次恢复后再进行下一项。定向运行时在上述命令追加 `-Dtest=DraftEvaluationTest#replayPublicAnswersWithoutNetwork -Dsurefire.failIfNoSpecifiedTests=false`。

| 操作 | 退出码 | 输出摘要 |
|---|---|---|
| 将第 1 条历史记录的 templateHash 换成 M5 模板摘要 | 1 | Wrong template for dev007-v1 |
| 保留全部原始回答，将当前模板中的 Generate 改为 Write | 1 | Unreviewed live draft template |
| 恢复两处 | 0 | 16 bound answers, 10/10 first refs, micro-CNY 63644 |
