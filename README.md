# CSV 数据校验台（CSV Validator）

基于 **Java / Spring Boot 3 + SQLite** 开发的本地人员名单 CSV 数据校验 Web 应用。支持上传 CSV、后端规则校验、结果统计与筛选、下载 `valid.csv` / `invalid.csv`，以及持久化历史记录回溯与重新下载。

---

## 1. 环境与技术栈

- **开发验证环境**：
  - JDK：Oracle JDK 24.0.1（`pom.xml` 配置 `maven.compiler.release=17`，兼容 **JDK 17 / 21 / 24**）
  - 构建工具：Apache Maven 3.10.0
  - 操作系统：Windows 11
- **主要依赖**：
  - 后端框架：Spring Boot 3.5.3（`spring-boot-starter-web`、`spring-boot-starter-jdbc`）
  - 本地数据库：SQLite（`org.xerial:sqlite-jdbc:3.49.1.0`）
  - CSV 解析与导出：Apache Commons CSV 1.13.0
  - 自动化测试：JUnit 5 + AssertJ + Spring MockMvc
  - 前端页面：内置在 `src/main/resources/static/` 的原生 HTML / CSS / JavaScript，全部数据均通过真实后端 REST API 获取（零外部 CDN 依赖，克隆即可离线运行）

---

## 2. 安装与启动

### 方式一：Maven 直接启动（推荐）

```bash
mvn spring-boot:run
```

### 方式二：打包为可执行 JAR 启动

```bash
mvn clean package
java -jar target/csv-validator-1.0.0.jar
```

### 访问地址与数据库初始化

- **前端访问地址**：`http://localhost:8080`
- **数据库初始化**：应用启动时会自动创建 `./data` 目录与 `./data/csv-validator.db`，并自动执行 [schema.sql](src/main/resources/schema.sql) 初始化 `upload_history` 与 `upload_record` 两张表，无需任何手动建库操作。
- **自定义数据库路径 / 端口（可选）**：
  ```bash
  java -jar target/csv-validator-1.0.0.jar --server.port=8081 --spring.datasource.url=jdbc:sqlite:./data/custom.db
  ```

---

## 3. 主要接口说明

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `POST` | `/api/uploads` | 上传 CSV 文件（`multipart/form-data`，字段名 `file`），校验通过后入库并返回完整统计与明细 |
| `GET` | `/api/uploads` | 获取历史上传列表（按上传时间倒序） |
| `GET` | `/api/uploads/{id}` | 获取指定历史记录的统计结果与全部明细行 |
| `GET` | `/api/uploads/{id}/download/{type}` | 下载结果文件，`type` 为 `valid`（`valid.csv`）或 `invalid`（`invalid.csv`） |

---

## 4. 样例数据与自动化测试

### 样例目录（`samples/`）

- `samples/sample.csv`：题目给定的统一验收样例（总计 6 条：3 条合格，3 条不合格；含邮箱首尾空格、大小写重复、引号内逗号 `"孙七,实习"`）。
- `samples/edge_cases.csv`：补充边界样例（列乱序 `department,email,name`、空行与纯空白行、`,,` 全空数据行、“第一条无效、后续同邮箱有效”、同记录多错、引号内逗号）。
- `samples/header_only.csv`：仅含表头的样例（预期统计 `0 / 0 / 0`，下载结果为仅含表头的 CSV）。
- `samples/missing_column.csv`：缺少必需列 `department` 的异常样例（预期返回 HTTP 400 提示且不写入历史记录）。

### 执行自动化测试

```bash
mvn test
```

### 测试覆盖与运行结果

测试套包含 4 个测试类，共 **15 项自动化测试**（可重复执行，使用临时隔离 SQLite 数据库，不污染本地运行库）：

1. `CsvValidationServiceTest`（9 项）：统一样例 `sample.csv`、必填/格式/多错并行、`,,` 空数据行、“第一条无效不占用邮箱”、UTF-8 BOM / 空行 / 空白行 / 引号逗号 / 列乱序、仅表头文件、空文件/缺列/大小写表头错误/不可解析 CSV/非 UTF-8 编码，以及全部补充样例文件校验。
2. `CsvExportServiceTest`（2 项）：`valid.csv` / `invalid.csv` 表头与引号转义导出、仅表头导出。
3. `UploadApiIntegrationTest`（3 项）：MockMvc 覆盖上传、统计、明细、下载、异常文件 400 拦截且不入库、倒序历史、404 处理。
4. `PersistenceRestartTest`（1 项）：使用同一 SQLite 文件完成“上传 → 关闭 Spring 上下文 → 重新启动新上下文 → 查询历史、打开详情、重新下载”全链路重启持久化验证。

实际运行结果：`Tests run: 15, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS`。

---

## 5. 完成情况与耗时说明

- **实际耗时**：约 45 分钟（涵盖环境确认、架构设计、核心校验/持久化/前端实现、自动化测试排查修复、真实浏览器全流程与服务重启验收、文档整理）。
- **功能完成情况**：
  - [x] 文件上传、处理中状态提示、异常场景清晰报错且不生成历史记录
  - [x] 后端完整实现第 3 节解析与校验规则（UTF-8/BOM、引号逗号、忽略纯空白物理行但校验 `,,`、字段去空白、表头区分大小写但列顺序不限、先必填再格式最后忽略大小写去重且不合格记录不占用邮箱）
  - [x] 结果统计展示（总记录数 / 合格数 / 不合格数）、明细表与全部/合格/不合格筛选
  - [x] 下载 `valid.csv`（三列含表头）和 `invalid.csv`（三列 + 记录序号 + 全部错误原因，含表头）
  - [x] SQLite 持久化保存历史列表（时间倒序）、详情查看及重启服务后历史与重新下载均可用
  - [x] 核心逻辑单元测试、接口集成测试、重启持久化测试及真实浏览器手工流程验收

---

## 6. 实现约定与已知说明

- **导出表头与格式约定**：
  - `valid.csv` 表头固定为 `name,email,department`（无论上传文件列顺序如何均统一输出此顺序）；
  - `invalid.csv` 表头固定为 `name,email,department,row_number,error_reasons`，同一行存在多个错误时使用中文分号 `；` 拼接；
  - 导出统一采用 UTF-8（无 BOM）和 RFC-4180 规范（含逗号的字段自动双引号包裹；首列为空值时 Apache Commons CSV 按 RFC-4180 输出 `""`，可被标准 CSV 工具无损回读）。
- **结构异常判定**：若数据行列数与表头列数不一致（例如字段中包含逗号但未用双引号包裹），后端将其判定为 CSV 结构异常并返回具体行号提示，避免错列误判。
- **单用户本地运行配置**：SQLite 连接池固定为单连接（`maximum-pool-size: 1`）并启用 `PRAGMA foreign_keys = ON`，避免本地文件锁冲突；单次上传文件大小默认限制为 5MB。
- **已知局限**：明细表格当前一次性渲染全部记录（满足题面 ≤1000 条验收规模，若后续扩展至万级记录可补充服务端分页）；按题面要求未额外实现登录、删除历史等扩展功能。
