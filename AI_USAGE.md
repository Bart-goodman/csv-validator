# AI 使用记录（AI_USAGE）

## 1. 使用工具与推进方式

- **AI 编程工具**：Google Antigravity（Gemini 4），用于需求边界梳理、代码实现、终端自动化测试执行与内置浏览器验收。
- **推进节奏**：先结合 Java 岗位要求敲定“单命令可复现”技术栈（Spring Boot 3.5.3 + SQLite + Apache Commons CSV + 内置原生前端，编译目标 Java 17 兼容 JDK 17/21/24），再按 **工程骨架 → 核心校验与单测 → SQLite 持久化与 REST API → 前端联调 → 端到端与重启验收 → 样例与文档** 分阶段开发并提交，确保每一步都有测试或运行结果印证。

---

## 2. 真实关键交互与问题修复记录

### 交互 1：需求输入与技术架构决策（对应提交 `1c4557d`）
- **交互概要**：
  > **我**：提供《AI Coding 面试作业》完整需求文档，明确采用 Java 技术栈完成；对比“Spring Boot 一体化单命令启动 + 真实 REST API 交互”与“独立前后端双进程”两种部署形态后，确定采用前者以降低本地复现门槛，并要求按模块分步提交 Git 历史。
- **检查与落地**：确认本地环境（JDK 24.0.1 / Maven 3.10.0）后，将 `maven.compiler.release` 固定为 `17` 以兼顾不同 JDK 版本环境；前后端仍严格通过 `/api/uploads` REST 接口通信，并通过 `schema.sql` 实现 SQLite 自动建表。

### 交互 2：单元测试暴露引号字段前导空格解析 Bug 并修复（对应提交 `03b0e6a`）
- **暴露的真实报错**（首次运行 `mvn test`）：
  ```text
  [ERROR] CsvValidationServiceTest.shouldSupportUtf8BomBlankLinesQuotedCommasAndReorderedHeaders
  CsvValidationException: CSV 第 1 条数据列数与表头不一致（表头 3 列，实际 4 列）
  [ERROR] CsvExportServiceTest.shouldExportValidAndInvalidCsvWithHeadersAndProperQuoting
  expected: ",bad-email,财务,2,姓名不能为空；邮箱格式不正确"
   but was: "\"\",bad-email,财务,2,姓名不能为空；邮箱格式不正确"
  ```
- **原因核查与修正**：
  1. `CsvValidationService` 初版使用 `CSVFormat.RFC4180` 且关闭了 `ignoreSurroundingSpaces`，遇到 `, "张,三" `（逗号后带空格再接双引号）时未能将 `"` 识别为引号定界符，导致字段内逗号裂列；改为 `.setIgnoreSurroundingSpaces(true)` 后正常解析，且保留对未闭合引号的报错能力。
  2. 核实 Apache Commons CSV 在 RFC-4180 下对空首列输出 `""` 属于标准转义（可被 Excel/CSV 解析器无损回读），同步更新断言后 10 项核心单测全部通过。

### 交互 3：集成测试排查 Windows SQLite 文件锁与测试库隔离（对应提交 `4e58bca`）
- **暴露的真实报错**（首次运行 `UploadApiIntegrationTest` 与 `PersistenceRestartTest`）：
  ```text
  FileSystemException: ...\api-test.db: 另一个程序正在使用此文件，进程无法访问。
  Tomcat initialized with port 8080 (http)
  ```
- **原因核查与修正**：
  1. Windows 下 Spring TestContext 缓存 `HikariDataSource` 持有临时库句柄，导致 JUnit `@TempDir` 删除失败 → 为 `UploadApiIntegrationTest` 补充 `@DirtiesContext(classMode = AFTER_CLASS)` 及时释放连接池。
  2. `PersistenceRestartTest` 初版通过 `.properties(...)` 传参优先级低于 `application.yml`，导致误连默认端口与默认库 → 改为命令行参数 `--server.port=0 --spring.datasource.url=<tempDb>`，实现完全隔离。

---

## 3. 最终验收与实测证据

1. **自动化测试（`mvn test`）**：4 个测试类共 **15 项测试全部通过**（核心规则与样例 9 项 + 导出 2 项 + MockMvc 接口 3 项 + 上下文重启持久化 1 项）：
   ```text
   [INFO] Tests run: 15, Failures: 0, Errors: 0, Skipped: 0
   [INFO] BUILD SUCCESS
   ```
2. **真实页面全流程与重启持久化验收**：执行 `mvn clean package` 启动 `csv-validator-1.0.0.jar`，在浏览器访问 `http://localhost:8080` 上传 `sample.csv`，确认统计为 `6 / 3 / 3`、筛选与 `valid.csv`/`invalid.csv` 下载内容准确、上传 `missing_column.csv` 返回明确错误且不入库；随后停止并重启 JVM 进程，刷新页面确认历史列表、6 条明细与重新下载仍完整可用。

![CSV 数据校验台验收结果](docs/images/ui-verification.png)
