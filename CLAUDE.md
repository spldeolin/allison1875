# Allison 1875 — AI Coding 规约

## 项目概览

Java AST 源码分析与转换工具集，以 CLI fat jar (`allison1875-cli`) 分发，面向 Spring Boot + MyBatis 目标项目。
从 Java DSL、数据库 Schema 或 YAML DSL 生成 Controller / Service / DTO / Mapper / XML 样板代码。

域术语的正名与避用词见 [CONTEXT.md](CONTEXT.md)；难逆转的架构决策及理由见 [docs/adr/](docs/adr/)。

## 技术栈

Java 21 · Maven 多模块 · DI 用 Guice 而非 Spring（ADR-0001）· AST 用 JavaParser · DTO 校验用编程式 `validate()`（ADR-0002）· SLF4J + Logback · JUnit 5 + JaCoCo。版本号以 pom 为准。

## 模块地图

```
allison1875/                            parent POM
├── common/                             核心：AST forest、Config、DI、工具类、基础服务
├── allison1875-support/                目标项目的运行时依赖（@L, @P 注解）
├── allison1875-cli/                    CLI 入口 (Entrypoint.main) + 全部 JUnit 5 IT
├── handler-transformer/                Java DSL → Controller + Service + DTO
├── persistence-generator/              DB DDL → Entity + Mapper + Mapper XML + Design
├── persistence-generator-cli/          独立持久层入口（命令行参数 → Entity + Mapper + XML）
├── query-transformer/                  QueryChain DSL → MyBatis CRUD + SQL
├── star-transformer/                   StarChain DSL → join 查询 + 数据组装
├── doc-analyzer/                       Controller → API 文档
├── form-generator/                     YAML form DSL → 完整 CRUD 栈（composite tool）
└── app-generator/                      app.yml DSL → fullstack jar（前后端一体）
```

## 构建与测试

```bash
mvn verify                                      # 全部测试（含 IT）+ JaCoCo 聚合报告
                                                # → allison1875-cli/target/site/jacoco-aggregate/index.html
mvn test -pl allison1875-cli -am -Dtest=BasicMarkdownItTest   # 定向单个测试类
mvn test -pl persistence-generator-cli -am                    # 独立持久层入口测试
```

## 关键规则（AI 高频犯错点）

1. DI 是 Guice（ADR-0001）：绑定走 Module + `@Inject`；Spring 只属于目标项目
2. DTO 校验用编程式 `validate()` 方法（ADR-0002），工具源码零 `javax/jakarta.validation` 注解
3. Java 源文件只经 `CompilationUnitUtils.writeJava(cu)` 落盘；写盘前先 `importExprService.extractQualifiedTypeToImport(cu)` 整理 import，最后 log REFORMAT
4. 所有 tool 依赖 `DomainContext.get()` 非 null——改动 `Allison1875.java` / `Allison1875Module.java` / `Entrypoint.java` 前，先完整理解 Guice + DomainContext 生命周期
5. 迭代 `AstForestContext.get()` 前检查其非空；迭代是热路径，循环内避免冗余解析，定向查找用 `tryFindCu(qualifiedName)` 而非遍历全部 CU
6. 日志用 `log.info/debug/warn/error`；异常抛 `Allison1875Exception`，IO 包装为 `UncheckedIOException` 或 `Allison1875Exception`
7. 新 tool 同时注册 `ToolEnum` 和 `Config.<tool>Module`（wiring 步骤见下）
8. `FileSnapshotUtils.createSnapshot()` 每次 `process()` 最多调一次——整树拷贝，仅在确需回滚时用
9. 引用 API、类、注解、配置项前确认其真实存在，不发明

## 核心模式

模板与代码示例的单一真源在 [common/CLAUDE.md](common/CLAUDE.md)：

- **DI**：接口 `@ImplementedBy`、实现 `@Singleton` + `@Inject` 字段注入、Module 带单参 `Config` 构造函数（反射实例化）
- **Config 不可变**：`Config.fromYaml(File)` 唯一构造入口（默认值 + 校验在其内部完成）；运行时覆盖用 `config.toBuilder().field(x).build()` 派生副本 + 构建新 Injector
- **AST 管道**：detect → analyze → generate → modify CU → 按关键规则 3 的顺序写盘
- **ExpansionService**：跨工具扩展点——接口声明无操作默认实现，扩展方用 `Allison1875.prepareDomain()` + `Modules.override()` 注入实现；现有 4 个扩展点与用法见 common/CLAUDE.md

## 新增 Tool 模块的 Wiring

1. `Config` 新增字段（如 `String xxxModule`），在 `applyDefaults()` 设默认全限定名
2. `ToolEnum` 新增条目：`XXX("xxx", Config::getXxxModule)`
3. `allison1875-cli/pom.xml` 添加模块依赖
4. （可选）`allison1875-cli/src/test/java/.../it/xxx/` 下新增 `XxxItBaseTest`

IT 完整规范（base class 行为、资源目录约定、断言模式）见 [allison1875-cli/CLAUDE.md](allison1875-cli/CLAUDE.md)。

## 代码风格

### 命名

| 元素  | 规则                     | 示例                    |
|-----|------------------------|-----------------------|
| 接口  | + `Service` 后缀         | `DTOService`          |
| 实现  | + `Impl` 后缀            | `DTOServiceImpl`      |
| 枚举  | + `Enum` 后缀            | `FlushToEnum`         |
| DTO | + `Arg`/`Retval`/`DTO` | `DataModelArg`        |
| 工具类 | 复数名词 + `Utils`         | `JsonUtils`           |
| 测试  | + `Test` / `ItTest`    | `BasicMarkdownItTest` |

方法命名动词前缀：`detect*`, `generate*`, `analyze*`, `validate*`

### Lombok 用法

- DTO: `@Data`, `@Accessors(chain = true)`, `@FieldDefaults(level = AccessLevel.PRIVATE)`
- Config: `@Value`, `@Jacksonized`, `@Builder(toBuilder = true)`
- Enum: `@Getter`, `@AllArgsConstructor`
- Service impl / main class: `@Slf4j`
- Module: `@Slf4j`, `@ToString`

### Import 顺序

`java.*` → `javax.*` → `jakarta.*` → 第三方 (`org.*`, `com.*`) → 项目内 (`com.spldeolin.allison1875.*`) → `lombok.*`，无通配符导入。

### 其他

- Javadoc：`/** @author Deolin yyyy-MM-dd */`
- 工具类：私有构造抛 `UnsupportedOperationException("Never instantiate me.")`，仅含静态方法

## 维护文档

| 改动涉及 | 必须同步 |
|---|---|
| 新增/删除/重命名模块或 tool | 根 CLAUDE.md 模块地图、构建命令 |
| 变更 DSL 字段、类型、枚举 | `form-generator/CLAUDE.md` |
| 变更 IT 基础设施（base class 行为、资源目录约定） | `allison1875-cli/CLAUDE.md` |
| 变更构建流程、测试命令、依赖版本 | 根 CLAUDE.md 对应段落 |
| 发现新的「AI 易犯的错」 | 根 CLAUDE.md 关键规则 |
| 变更 `Config` / `DomainConfig` / `ConfigValidator` 字段 | `skills/integrate-allison1875/SKILL.md` |
| 新增或正名域术语 | `CONTEXT.md` |
| 做出难逆转的架构决策 | `docs/adr/` 新增 ADR |

无需更新：不影响约定的单个 bug fix、不改行为的内部重构。

## 提交约定

- 一个 commit 只做一件事；提交信息全英文；不提交绝对路径、IDE 配置、.DS_Store
- 标题 `<type>: <subject>` ≤50 字符，与正文间空一行；正文用 `1.` `2.` 列功能层面变化；一句话能概括则省略正文；不兼容变更在 type 后加 `!`
- 类型取值：`feat` 新功能 · `fix` Bug 修复 · `refactor` 重构 · `perf` 性能 · `test` 测试 · `build` 构建/依赖 · `docs` 文档 · `chore` 杂项

```
feat: support dynamic sorting in list API

1. Add sortBy and isAsc fields to list request DTO
2. Generate sort enum from sortable items in DSL
```

## 渐进式参考

以下文件在对应目录工作时自动加载：

- `common/CLAUDE.md` — 写 Service/Module/tool 主类、Config 覆盖、ExpansionService 扩展点、文件快照回滚时的模板
- `form-generator/CLAUDE.md` — forms.yml 每个 item type 的 DSL 语义与生成行为契约
- `query-transformer/CLAUDE.md` — Design chain 赋值规则（编译时 vs 转换时类型）
- `app-generator/CLAUDE.md` — app.yml DSL、处理流程、内置表单联动、权限注解映射
- `allison1875-cli/CLAUDE.md` — IT 测试开发规范

次级参考（经上级文档指向）：

- `app-generator/PERMISSION.md` — 功能权限体系完整参考
- `app-generator/src/main/resources/backend-skeleton/CLAUDE.md` — 生成后端项目的二次开发规则
- `app-generator/src/main/resources/frontend-skeleton/CLAUDE.md` — 生成前端项目的二次开发规则（secret/file 交互协议、core/ 组件契约）
- `skills/integrate-allison1875/SKILL.md` — 接入配置指南（Config 字段参考、校验规则）

## Agent 工作流文档

- Issue tracker（`.scratch/<feature>/` 本地 markdown）— `docs/agents/issue-tracker.md`
- Triage 五角色 — `docs/agents/triage-labels.md`
- CONTEXT.md / docs/adr/ 的使用方式 — `docs/agents/domain.md`
