# DevCheck 的 Issue 执行说明

AI 接手时先读 [项目 README](README.md)、[规格](docs/spec.md)、[设计](docs/design.md)，再按 DEV 编号定位 [Issue 与 Milestone](docs/tasks.md) 的对应工作包。AI4SE 的阶段记录和对话摘要统一在 [decisions.md](docs/decisions.md)。

- Issue 的「接手清单」给出输入、负责的边界、交付物和验收证据。规格定义 AC，设计提供待落实的技术契约。前一阶段完成后优先使用它实际提交的契约和版本。
- 开工时核对 Issue 的 entryGate 和所列输入。DEV-002 和 DEV-003 从已发布的基础工程开始，其余阶段以对应前一阶段的真实验收记录和实际产物为依据。同阶段的包可使用已有契约、样例和测试替身独立实现。
- 实施当前 Issue 的完整范围，实际运行检查，保存结果、退出码和证据，记录仍未验证的部分。各包独立检查后，在 Milestone 集成时接上真实组件并复测。产品验收包含真实数据库、Maven/Git 和对应阶段的真实模型或容器。
- 在 `docs/decisions.md` 的对应 Issue 节维护一份 1–3 段的对话摘要，同阶段各包只更新自己的节。阶段验收时汇总对应 Issue 及真实证据、Git commit 和补丁路径。
