# AI 使用记录（AI_USAGE）

## 1. 使用的 AI 工具与整体推进方式

- **AI 工具**：Google Antigravity（Gemini 4），使用其代码编辑、终端命令执行（Maven 构建与 JUnit 测试）及内置浏览器自动化验收能力。
- **任务推进方式**：
  1. **需求拆解与技术选型**：先对照题目全部 3 页需求梳理易错边界（校验顺序、不合格不占邮箱、`,,` 行与空白行区分、BOM/引号逗号、重启持久化），结合 Java 岗位定位选择 **Spring Boot 3 + SQLite + Apache Commons CSV + 内置原生静态页**（前后端严格通过 REST API 通信，克隆后仅需一条 `mvn spring-boot:run` 即可复现）。
  2. **分阶段迭代与清晰 Git 历史**：按“工程骨架 → 核心解析校验与单测 → SQLite 持久化与 REST API → 前端页面联调 → 端到端与重启验收 → 样例与文档”分步推进、每阶段通过测试后单独提交。
  3. **多层次结果验证**：单元测试验证全部业务规则与边界条件 → MockMvc 验证接口与异常拦截 → 独立上下文启停验证 SQLite 重启持久化 → 启动真实 JAR 包并在浏览器中完整走通上传、筛选、下载、报错拦截及 JVM 重启后历史回溯。

---

## 2. 关键交互与验证印证

### 交互 1：岗位对齐与最小可复现架构决策
- **我的指令**：明确本次面试岗位为 Java 岗，选择“Spring Boot 单命令启动 + 真实 REST API 交互的轻量前端（方案 A）”并指定本地工程路径 `E:\workproject\csv-validator`。
- **AI 推进与落地**：先探测本地环境（JDK 24.0.1 / Maven 3.10.0），主动将 `maven.compiler.release` 设为 `17` 以兼顾本地运行与面试官环境（JDK 17/21/24）兼容性；随后搭建工程骨架与 SQLite 自动建表 `schema.sql`，完成 `mvn test-compile` 验证并提交 `1c4557d`。

### 交互 2：单元测试暴露引号字段前导空格解析 Bug 并修复
- **问题发现**：编写 `CsvValidationServiceTest` 覆盖乱序表头、UTF-8 BOM 及含空格包裹的引号字段（如 ` 研发 , "alice@example.com" , "张,三" `）后，执行 `mvn test` 出现 2 处失败：
  1. `CsvValidationService` 中 `CSVFormat.RFC4180` 配置了 `setIgnoreSurroundingSpaces(false)`，导致逗号后带空格再出现双引号时，`"` 未被识别为引号定界符，字段内逗号被误拆为 4 列；
  2. `CsvExportService` 使用 Apache Commons CSV 导出首列为空的记录时，按 RFC-4180 输出 `""` 而非裸空字符。
- **检查与修正**：检查 Apache Commons CSV 解析行为后，将 `CsvValidationService` 改为 `.setIgnoreSurroundingSpaces(true)`（保留引号内逗号解析与未闭合引号报错能力），确认导出首列 `""` 符合 RFC-4180 且可无损回读，修正断言后重跑 `mvn test` 实现 10/10 绿灯（对应提交 `03b0e6a`）。

### 交互 3：集成测试排查 Windows SQLite 文件锁与测试库隔离问题
- **问题发现**：实现持久化与 REST 接口并首次运行 `UploadApiIntegrationTest` 与 `PersistenceRestartTest` 时，终端测试暴露出两个典型工程问题：
  1. Windows 下 Spring TestContext 缓存 `HikariDataSource` 持有 `api-test.db` 句柄，导致 JUnit `@TempDir` 清理临时目录报 `FileSystemException`；
  2. `PersistenceRestartTest` 使用 `SpringApplicationBuilder.properties(...)` 传参优先级低于 `application.yml`，导致测试实际连接了默认 `./data/csv-validator.db` 和 8080 端口。
- **检查与修正**：为 `UploadApiIntegrationTest` 增加 `@DirtiesContext(classMode = AFTER_CLASS)` 及时关闭测试连接池，并将 `PersistenceRestartTest` 改为通过命令行参数 `--server.port=0 --spring.datasource.url=...` 注入临时 SQLite 路径。重跑 `mvn test` 全绿（对应提交 `4e58bca`）。

---

## 3. 最终验收检查清单

1. **自动化测试**：执行 `mvn test`，15 项测试（核心校验 9 + 导出 2 + MockMvc 接口 3 + 上下文重启持久化 1）全部通过。
2. **真实浏览器手工流程与重启验收**：执行 `mvn clean package` 启动 `csv-validator-1.0.0.jar`，访问 `http://localhost:8080` 上传 `sample.csv`，确认统计为 `6 / 3 / 3`、第 3 行保留 `ZHANGSAN@example.com` 并报 `邮箱重复`、第 6 行保留 `孙七,实习` 且合格；验证筛选按钮、下载 `valid.csv`/`invalid.csv` 内容及上传 `missing_column.csv` 仅提示错误不写入历史；随后彻底停止并重启 JVM 进程，刷新页面确认历史记录、6 条明细与重新下载依然正常可用。
