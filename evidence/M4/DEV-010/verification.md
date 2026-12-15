# DEV-010 · 独立部署与技术复核

2026-12-15，代码 [11a7fa7](11a7fa7.patch)。宿主 Windows、Temurin 25、Maven 3.9.11、JavaFX 21.0.11，容器环境为 WSL Ubuntu 22.04、Docker Engine 29、Compose 2.40.3。由 M3 的真实 WAR、迁移器和健康端点构建，未替换 REST 或数据库。应用未配置模型，也没有使用模型替身。见 [构建、API、窗口和镜像日志摘录](deployment.txt)。

## 复现

按 [README](../../../README.md#在独立-compose-项目中部署) 在新目录仅配置数据库随机密码。验证用源码白名单包含模块 POM、构建所需的 main、部署脚本和 SQL。没有预建应用镜像、网络和卷，基础镜像可预拉。以下命令在部署端运行，均退出 0。开发库与测试栈的名称及端口独立。另在宿主机运行启动脚本。

~~~sh
docker compose -p devcheck-m4-ci49 -f deploy/compose.yaml config --quiet
docker compose -p devcheck-m4-ci49 -f deploy/compose.yaml up --build -d --wait --wait-timeout 170
docker compose -p devcheck-m4-ci49 -f deploy/compose.yaml ps
python3 deploy/smoke.py -p devcheck-m4-ci49
~~~

~~~powershell
$env:DEV_CHECK_BACKEND_URL='http://127.0.0.1:18081'
.\Start-DevCheck.cmd
# 关闭窗口后用本次 smoke 最后一行的 proj-... 运行独立 UI 核对
$env:DEV_CHECK_AUTO_CONNECT='true'
$p=Get-Content -Encoding utf8 devcheck-desktop/target/desktop-launch.txt
java "-Ddc.maven.home=$($p[0])" -cp $p[1] deploy/DesktopSmoke.java 'proj-3f475608-fd5c-4602-a676-798b113ac8b0'
~~~

## 结果

- AC-24 通过。构建阶段复用数据源补丁和 ROOT.war，运行阶段为非 root、JDK 21、WildFly 35.0.1，PostgreSQL 16 仅容器可达。应用和数据库均 healthy。实际脚本日志包含 External target 和 REAL /api/projects。独立 JavaFX 检查在 8080 另有五个项目时，从 18081 的列表读到 `Compose-54f50ee34e` 对应的 `proj-3f475608-fd5c-4602-a676-798b113ac8b0`，8080 查无该 ID。改到不可用的本机端口后显示未连接且可重试。退出后 18081 仍为 UP REAL。
- AC-25 通过。项目、AC-PRICE-01 和真实空差异报告 `change-9c49fbaa-79a0-415f-b3ff-7856ff959da5` 在写入、强制重建 app、重启 db、停库后恢复四次读取一致。对比 AC 全文、作业内完整报告与历史列表。原数据库容器和 `devcheck-m4-ci49_pgdata` 未替换，重建后重复迁移无错误。停库时 readiness 明确返回 503 DOWN。
- AC-20 部署范围通过。只用 config --quiet。检查脱敏摘录、构建输入、镜像配置与 history，解开 docker save 中 21 个 gzip 层，检索本次随机口令及有词边界的常见令牌格式，未命中。初次宽松子串规则在基础层触发候选，按独立令牌复核无命中。该检查不保证识别任意自定义格式。环境文件未进 Git，生产凭据未参与部署。真实模型评测在 DEV-011 独立进行。
- 自审检查默认网络按项目隔离、环回端口、无 db 映射、外部连接不会启动或关闭本机服务、配置与脚本可替换部署端口。确认补丁可重放。负责人授权 Codex 自审和合并，未代签 part3。其他宿主系统、容器接入真实模型和统一候选全量复测仍留给 M4。
