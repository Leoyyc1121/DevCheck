# DEV-012 · 订单结算演示实录复核

2026-12-15，上海时间。此次仅准备 AC-28 的功能演示材料。录制使用本地 `f2beb0a` 及其后的工作区修改。JavaFX 窗口由录制工具操作，连接环回地址上的 WildFly 和临时 PostgreSQL 16。模型为 DeepSeek 官方 `deepseek-flash`。未启用回放端口。前两次录制在生成前中止，完整一遍使用 2 次草稿、3 次解释和 1 次变更建议，未重试。

## 作业与实测

下表从临时数据库的 `analysis_jobs` 读取。两份草稿的执行时间重叠。解释在首次提交测试报告后执行，单独核对了三条 `acceptance_reports` 的判定及解释校验状态。

| 作业 | 开始 | 完成 | 状态 |
| --- | --- | --- | --- |
| DRAFT | 12:01:15.451291 | 12:01:18.625541 | SUCCEEDED |
| DRAFT | 12:01:15.451410 | 12:01:17.709120 | SUCCEEDED |
| CHANGE | 12:03:48.344588 | 12:03:50.600528 | SUCCEEDED |

负责人审阅两份草稿后同意原样写入临时项目并运行。核对两份文件均与原答逐字节一致。桌面端通过 Maven Launcher 执行 `-B -ntp -Dstyle.color=never test`，退出码 1。两个 Surefire XML 共 7 项，6 项通过、1 项断言失败，无报错和跳过。下列摘要来自本次窗口和数据库。

### AC-1 · 订单金额达到 5000 分（含）免运费，低于 5000 分收 600 分。

`FAILED` · `VALIDATED_PROVIDER`。eval.ShippingTest#feeIsFreeAtExactThresholdOf5000 预期为 0，实际为 600，测试位置 ShippingTest.java:11。

> AI 分析　达到5000分时预期运费为0却实际收取600分，导致用户在门槛订单上多付运费，边界比较条件可能未包含等于情形。
>
> 下一步　复测恰好5000分订单的运费计算，并核查门槛判断是否把等于5000分纳入免运费范围。

### AC-2 · 价格不能为负数，允许零和正数。

`VERIFIED` · `VALIDATED_PROVIDER`。关联的 3 项必需测试均已通过。结论仅覆盖这些测试。

> AI 分析　现有样本仅支持零、负一和正一这几个价格点的判定，不能代表所有边界或整体覆盖情况。
>
> 下一步　建议补充最小正数、极小负数和零附近边界的检查，并观察判定是否一致。

### AC-3 · 购买数量必须大于零，且不能超过库存。

`NEEDS_EVIDENCE` · `VALIDATED_PROVIDER`。这条条件还没有关联必需测试。请在「审核测试」勾选测试方法并确认，再运行。

> AI 分析　现有记录缺少将该购买数量约束与具体审核用例关联的映射，因而无法判断零数量、负数量或超库存场景是否被覆盖。
>
> 下一步　建议补充零数量、负数量、等于库存和超过库存四类代表用例的关联记录，并在审核测试中重新执行以观察结果。

## Git 建议的人工核对要点

示例仓库中执行 `git diff release -- src/main/java/eval/Shipping.java`，退出码 0。基准是 `total >= 5000`，工作区是 `total > 5000`。少掉等号后，恰好达到门槛的订单被收取 600 分。模型建议如下。

> Check that a checkout total of 5000 results in no shipping fee while 4999 results in a 600 fee, including when shipping is resolved through eval.Shipping.
>
> The threshold comparison changed from exclusive to inclusive; because Checkout imports eval.Shipping, exact-boundary behavior could affect checkout totals.

保留 4999 和 5000 分的复测建议。拒绝理由中对变更方向的表述，实际由包含等号改为不包含等号。来源引用可定位，仍需人工核对语义。演示保留原回复和两侧源码。

本次录制沿用已构建的镜像并使用临时库，未重验清洁部署、数据卷重启、完整交付包或四人英文彩排。录屏文件保留在本地，密钥输入和等待人工复核的过程未录入。JavaFX 窗口录制及 FFmpeg 全片解码均返回 0。原速版 6109 帧，答辩版 4656 帧，均为 1920 × 1080、30 fps，无音轨或字幕。答辩版从 01:26 起展示 AI 分析，02:16 起核对两侧源码。

## 录制后修正 Git 边界方向

2026-12-15，基于 [`7ca3100`](https://github.com/Leoyyc1121/DevCheck/commit/7ca3100ebc5c7beea8afb697ab7eb3041ed7e1ba) 复核。以上录屏保留修复前的实际回复。以下验证没有新增外部模型请求，也没有修改旧报告或替换视频。复核涉及 AC-14 至 AC-17 的变更、来源和历史查询，以及 AC-28 的演示案例。

### 实录回放

在原订单仓库上重新比较 `release` 和工作区，使用录制时留存的建议、理由和全部引用。客户端只使用本次比较中保存的两侧片段检查历史建议。模型适配器使用本地回放输入。临时校验程序退出码 0。

| 检查 | 实际结果 |
| --- | --- |
| 基准和工作区 | 基准为 `total >= 5000`，工作区为 `total > 5000`。金额等于 5000 时，条件由成立变为不成立。 |
| 同一份错误原答 | 来源仍能定位。服务返回 `UNVERIFIED_DIRECTION`，采纳 0 条。客户端回看旧报告时隐藏该建议，仍展示两侧代码。 |
| 对照输入 | 保留 4999 和 5000 分的检查内容与所有引用，只将理由改为 “Orders at the threshold may be charged incorrectly.”，采纳 1 条。这是本地对照样本。 |
| 需求审查 | 在关联该文件的需求下提示复测 4999、5000 和 5001 分。实际是否收费仍由运行结果证明。 |

### 可复现回归

- [BoundaryChangeTest](../../../devcheck-contracts/src/test/java/edu/devcheck/contracts/BoundaryChangeTest.java) 覆盖上下限、等号增删、侧别乱序、重命名、缺失和截断片段。只解释能从两侧来源确认的简单 Java 比较。复杂条件保留原始差异。
- [ChangeAdviceTest](../../../devcheck-ai/src/test/java/edu/devcheck/ai/ChangeAdviceTest.java) 覆盖录屏中的错误原句、单侧引用、合规的复测建议及发送的结构化事实。措辞规则可能拦截正确的方向复述，也可能漏掉其他改写，业务影响仍需人核对。
- [ChangeReportTest](../../../devcheck-desktop/src/test/java/edu/devcheck/desktop/ChangeReportTest.java) 创建真实临时 Git 仓库，比对基础分支与工作区，核对本地提示、旧报告及后续磁盘变更。
- [ChangeFlowIT](../../../devcheck-it/src/test/java/edu/devcheck/it/ChangeFlowIT.java) 通过 HTTP 向 WildFly 提交带双侧来源的比较，模型替身返回反向理由。服务保留事实与来源，建议状态为 `UNAVAILABLE`。重启后重新查询得到同一份结果。

### 当次检查结果

在隔离副本中使用 Windows、Temurin 25（编译目标 Java 21）、Maven 3.9.11、PostgreSQL 16 和 WildFly 35。首次运行 `mvn -o -B -ntp clean verify -Pcoverage,integration` 时，前六个模块的 131 项常规检查通过。临时数据库随后退出，集成测试无法连接，Maven 返回 1。重建临时库并保持 WSL 运行后，在同一份源码上分组完成复测。

| 命令或检查 | 结果 | 退出码 |
| --- | --- | --- |
| `mvn -o -B -ntp verify -Pcoverage,integration -Dtest=NO_UNIT -Dsurefire.failIfNoSpecifiedTests=false` | 13 项后端集成、7 项桌面集成通过。此时首次构建未运行的桌面常规套件仍缺失，第一次单独运行质量检查被拒绝。 | Maven 0，检查 1 |
| `mvn -o -B -ntp -pl devcheck-desktop -am test -Pcoverage,integration -Dtest=ApiTest,ChangeReportTest,ModelProbeTest -Dsurefire.failIfNoSpecifiedTests=false` | 补齐 23 项桌面常规检查，其中 10 项为 Git 报告测试。 | 0 |
| `python ci/gate.py` | [174 项全部通过](reports.json)，0 失败、0 错误、0 跳过。core 分支覆盖率 86.11%，ai 83.84%。缺报告、空套件、跳过、覆盖率不足的负例均被拒绝。 | 0 |
| `mvn -o -B -ntp -pl devcheck-desktop,devcheck-server -am package -DskipTests` | 当前工作区的桌面端和服务端构建成功。 | 0 |

如需独立复现，可按 [README](../../../README.md) 准备测试库，执行完整的 `./mvnw -B -ntp clean verify -Pcoverage,integration` 和 `python ci/gate.py`。只提交了脱敏统计，保留前一次交互验证的 [168 项报告](../workflow/reports.json) 供对照。本次不代表 M5 已完成。

## Git 功能与架构分析

负责人要求移除 Git 页的需求选择和按需求审查。保留左侧改动与依赖证据，右侧合并展示功能变化、架构变化、潜在影响和验证建议。Git 比较对象为选定基准与当前工作区，含未提交的改动。新客户端明确传空需求列表，避免隐式发送项目需求。旧报告中的关联版本仍保留。

### 工程验证

- [模型适配器测试](../../../devcheck-ai/src/test/java/edu/devcheck/ai/ChangeAdviceTest.java) 核对多文件顺序、遗漏或重复编号、来源绑定、代码和虚假执行结论。针对免运费示例的等号增删，两种方向分别复核，模型只解释两个分支各自的业务含义，由程序排列前后次序。
- [后端集成测试](../../../devcheck-it/src/test/java/edu/devcheck/it/ChangeFlowIT.java) 经 WildFly 和 PostgreSQL 写入四部分报告，检查两侧来源及重启读回。旧格式的建议继续可读。
- [桌面端检查](../../../devcheck-desktop/src/test/java/edu/devcheck/desktop/WorkbenchIT.java) 验证需求菜单和审查面板已移除。修改验收需求不阻塞提交，文件在本地比较后发生变化则须重新比较。先取消授权，再核对模型不可用时的事实保留，最后检查完整报告四个标题、内容和引用。

2026-12-15，隔离目录执行 `mvn -o -B -ntp clean verify -Pcoverage,integration` 和 `python ci/gate.py`，退出码均为 0。首轮 177 项全部通过，无失败、错误或跳过。core 分支覆盖率 86.11%，ai 83.19%。工程检查中的模型替身仅用于回归，实际录屏效果需另外核对。

### V4 真实模型录屏及复核

2026-12-15，使用独立订单工程、JavaFX、WildFly、PostgreSQL 16 与 DeepSeek 官方 `deepseek-flash`。界面由录制工具操作，所有模型输出都来自真实请求。第一次启动的录屏工具漏传了临时会话凭据，客户端在发送前终止，数据库中模型作业数为零。修正录屏启动方式，验证本机服务身份后由负责人再次输入密钥。没有将密钥、原始连接日志或录屏工具提交到仓库。

| 环节 | 核对结果（上海时间） |
| --- | --- |
| 草稿 | 两次请求均于 16:54:35.339 开始，分别于 16:54:38.004 和 16:54:38.013 完成。经负责人复核，同意按原样写入和运行。运费、价格两个文件逐字节比对一致。 |
| 真实运行 | Maven 退出码 1，两份 Surefire 报告共 8 项，7 项通过，1 项按示例设计失败，0 报错、0 跳过。`freeShippingAtExactThreshold` 在 5000 分时预期运费 0 分，实际 600 分。5 个价格断言通过。数量条件未关联必需测试。 |
| 验收分析 | 三条结论分别为 `FAILED`、`VERIFIED` 和 `NEEDS_EVIDENCE`。数据库三条解释均为 `VALIDATED_PROVIDER`。价格接口接收整数分，模型提出的小数精度检查只适合上游金额转换环节。 |
| 首次 Git 分析 | [`0c27ef2`](https://github.com/Leoyyc1121/DevCheck/commit/0c27ef21bcfbf3d489273b58cc4039e6177a2cc7) 于 16:56:57 至 16:57:02 请求。服务因 `UNVERIFIED_DIRECTION` 保留事实、隐藏建议。未保存被拒原文，不能确认触发的具体词语。未自动重试。 |
| 单独授权的 Git 补录 | [`b7dfc85`](https://github.com/Leoyyc1121/DevCheck/commit/b7dfc85550b833830e763a3615073db60242ec02) 将综合报告的比较词检查与旧版建议分开。后端与客户端增加回归检查。保留原临时库与订单项目，更新应用和客户端。负责人确认额外一次请求，17:01:39 至 17:01:44 返回 `AVAILABLE`。没有再生成测试或请求验收解释。 |

两次 Git 作业的 `release` 基准提交、工作区快照、改动清单一致。核对[实际界面](git-overview.png)和两侧源码，5 项有来源的改动分别是金额明细记录、结算汇总、运费条件和两份新增测试。另跳过构建目录 `target`。架构说明指出先构造明细再汇总，运费逻辑保持独立。恰好 5000 分的结果按基准 0 分、当前 600 分展示，与运行结果一致。复测建议列出 4999、5000、5001 分。本轮总计 7 次调用，原授权 6 次，加一次单独授权的 Git 补录。

方向规则修正后重跑 `BoundaryChangeTest`、`ChangeAdviceTest` 和 `ChangeReportTest` 共 23 项，Maven 与质量检查均返回 0。[合并前次未受影响的套件统计](git-overview-reports.json) 共 177 项全部通过，core 和 ai 的分支覆盖率分别为 86.11% 和 83.09%。录屏使用首轮的生成、审核、真实运行与验收结果，加上修正后的 Git 段。密钥输入及人工复核期间暂停，缩短等待，局部放大以便阅读。成片 2 分 38 秒，1920 × 1080、30 fps，4739 帧，无旁白和字幕。FFmpeg 完整解码退出码 0。约 01:44 进入 Git，02:07 起显示报告，02:25 起查看新旧源码。保留此前的失败与复核记录，本段不代表 M5 全部完成。
