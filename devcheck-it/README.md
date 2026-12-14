# devcheck-it · 真实 WildFly 35 + PostgreSQL 16 集成套件与运行时入口

`devcheck-it` 提供 `DEV-002` 的真实 Jakarta EE 10（WildFly 35.0.1.Final）+ PostgreSQL 16 部署、健康检查、启动/重启/清理入口与端到端 REST/数据库集成测试，供本工作包验证及后续 M2（`DEV-004`、`DEV-005`）、M3（`DEV-007`）、M4（`DEV-009`）直接复用。

## 前置条件

1. **JDK**：JDK 21 或更高版本（例如 macOS 本机 `export JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home`）。
   - `DevCheckRuntimeHarness` 直接通过模块参数启动 WildFly `jboss-modules.jar`，自动剔除 JDK 24/25 不支持的 `-Djava.security.manager=allow`，并安全处理含空格的工作区路径。
2. **PostgreSQL 16**：默认连接 `jdbc:postgresql://127.0.0.1:55432/devcheck`（用户 `devcheck`），可通过仓库自带的 `deploy/compose.dev.yaml` 启动。
3. **数据库密码环境**：通过进程环境变量 `DEV_CHECK_DB_PASSWORD` 传入本地临时开发密码；切勿在代码、配置文件或 Git 记录中硬编码密码。WildFly `standalone.xml` 仅写入 `${env.DEV_CHECK_DB_PASSWORD}` 占位符，且彻底移除内置 H2 `ExampleDS`。

如需连接已启动的独立 PostgreSQL，可以同时配置 `DEV_CHECK_DB_URL`、`DEV_CHECK_DB_USER` 和对应的 `DEV_CHECK_DB_PASSWORD`。认证失败时启动会报错，请使用该实例已有的密码。仅当仓库的 Compose 数据库端点无法连接时，启动入口才会尝试启动本地 Compose 服务。

## 一键执行集成与重启持久化测试

~~~bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home
export DEV_CHECK_DB_PASSWORD="<ephemeral-local-dev-password>"

# 可选：手动预启动开发数据库（若未启动，DevCheckRuntimeHarness 也会自动调用 compose.dev.yaml 拉起）
docker compose -f deploy/compose.dev.yaml up -d --wait

# 自动编译打包 devcheck-server WAR、解包配置 WildFly 35 + PostgreSQL 驱动、部署 ROOT.war、运行全部 *IT.java 并清理进程
./mvnw -B -ntp -pl devcheck-it -am verify -Pintegration
~~~

说明：
- 默认 `./mvnw -B -ntp clean test`（不带 `-Pintegration`）运行无需 WildFly 或 PostgreSQL 的单元测试。
- WildFly 发行包、PostgreSQL 驱动与运行时临时目录均位于被 `.gitignore` 忽略的 `devcheck-it/target/` 下，保持 Git 工作树干净。

## 可独立运行的环境启动、健康检查与清理入口

开发联调、桌面端对接或后续工作包独立验证时，可通过 `devcheck-it/scripts/dev-env.sh`（底层调用 `edu.devcheck.it.env.DevCheckRuntimeHarness`）独立管理真实后端与数据库环境：

~~~bash
# 1. 启动 PostgreSQL 16 + WildFly 35（默认生产模式，部署 ROOT.war 到 http://127.0.0.1:8080 并等待 /api/health/ready 返回 200 UP）
./devcheck-it/scripts/dev-env.sh start

# （仅测试通用作业框架时可选）启用受控脚本测试处理器模式启动
./devcheck-it/scripts/dev-env.sh start --test-handlers

# 2. 查看 PostgreSQL 与 WildFly 存活/就绪状态
./devcheck-it/scripts/dev-env.sh status

# 3. 重启 WildFly 进程（保留同一 PostgreSQL 数据，验证跨重启持久化）
./devcheck-it/scripts/dev-env.sh restart

# 4. 停止 WildFly 进程（保留开发数据库容器继续复用）
./devcheck-it/scripts/dev-env.sh stop

# 5. 同时停止开发数据库容器，或清理运行时目录
./devcheck-it/scripts/dev-env.sh stop --with-db
./devcheck-it/scripts/dev-env.sh clean
~~~

脚本在同一次 Maven reactor 构建中准备工件并执行命令，可以从新检出运行。启动 WildFly 后最多等待两分钟，供首次部署和数据库迁移完成。如果旧版脚本启动的 WildFly 仍在运行，请用原来启动它的终端或管理工具停止该实例。新版脚本需要进程启动时间和可执行文件信息来识别自己启动的 WildFly。

后续 M2/M4 Java 集成测试也可直接在 JUnit 5 生命周期中复用 `edu.devcheck.it.env.DevCheckRuntimeHarness`：

~~~java
try (DevCheckRuntimeHarness harness = new DevCheckRuntimeHarness()) {
    harness.ensurePostgresReady();
    harness.startWildFly(Map.of()); // http://127.0.0.1:8080
    // 执行真实 REST 与 PostgreSQL 校验...
    harness.restartWildFly(Map.of());
}
~~~

## 运行证据回归

`EvidenceFlowIT` 使用独立的 WildFly 端口 18280 和管理端口 29991。它复制 demo 到 `target`，从实际文件生成快照，运行 Maven 并核对 REST 结果和 PostgreSQL 中的原始 XML。测试要求使用专用数据库。故障和修复版本分别提交快照，保持测试套件不变。复测命令与样本见 [DEV-005](../evidence/M2/DEV-005/verification.md)。

## 覆盖范围（`DevCheckPlatformIT`）

1. **数据库迁移与健康检查**：校验 `V1__init_schema.sql` 的 11 张业务表、`V2__mapping_history.sql` 的映射版本与 `schema_migrations`；验证 `/api/health/live` 与 `/api/health/ready` 返回 `status: "UP", mode: "REAL"`（绝不返回 `FIXTURE`），以及数据库不可达时 `/api/health/ready` 返回 `503 DOWN`。
2. **项目 CRUD 与严格 OpenAPI 校验**：创建/列表/详情查询、未知项目 `404 NOT_FOUND`、坏 JSON / 空白字段 / 未知额外字段（`additionalProperties: false`）返回 `400 INVALID_INPUT`，所有响应均对照 `/openapi.json` 实时校验 Schema。
3. **AC-03 与 AC-04 版本不可变性**：`expectedRevision=0` 创建 rev 1、重复创建 `409 SNAPSHOT_CONFLICT`、空文本 `400`、`expectedRevision=1` 演进到 rev 2、过期版本更新 `409`、同时读取最新与 `?revision=1` 历史版本；不可变源码快照 `S1`/`S2` 独立保存不覆盖；按 `acId` 与 `revision` 保存和筛选人工确认映射。
4. **按处理器验证部署**。默认生产部署的 `POST /runs` 重算证据并保存判定。测试中显式关闭草稿处理器，重启时另用 `devcheck.run.disabled=true` 验证缺少运行处理器返回 503。历史查询仍从 PostgreSQL 读取。未接入的变更处理器保留 503 保护。
5. **AC-18 与 AC-19 有界异步作业、幂等与短事务原子回滚**：在显式开启 `-Ddevcheck.test.handlers=enabled` 的测试模式下验证异步 `202` 提交与 `/api/jobs/{jobId}` 轮询、并发与超时隔离（慢任务 `TIMEOUT`/`MODEL_TIMEOUT` 不阻塞正常任务 `SUCCEEDED`）、相同 `idempotencyKey` 同参数去重与异参数 `409 SNAPSHOT_CONFLICT`，以及故障注入下作业结果（`TestDraft`/`ChangeReport`）与 `AuditEvent` 在同一短事务内共同回滚（PostgreSQL 零残留记录）。
6. **AC-17 服务重启恢复**：完整停止并重启 WildFly 进程连接同一 PostgreSQL，通过 REST 逐项读回项目、历史与当前 AC 版本、全部源码快照、映射以及历史作业与报告。
