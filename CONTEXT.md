# Allison 1875

从 DSL 生成 Java 全栈 CRUD 代码的 AST 转换工具集。本文件是全仓库共享的域词汇表：写代码、issue、文档时使用这里的正名，不漂移到避用词。

## Language

### 工具

**Tool**:
注册于 `ToolEnum` 的代码生成器，共 7 个；CLI 一次调用一个。
_Avoid_: 插件、命令

**Composite tool**:
链式驱动其他 tool 完成整体生成的 tool。目前只有 form-generator。
_Avoid_: 聚合工具

**Domain（域）**:
目标项目中的一个业务领域（如 user、order），由 `.allison1875.yml` 的 `domains` 段定义，绑定各层代码所在的 Maven 模块与包名。
_Avoid_: 项目、工程（指整个目标 codebase 时）

### 持久层

**持久层生成**:
根据 DDL 或 MySQL `information_schema` 生成 Entity、Mapper 和 Mapper XML 的过程。Design 属于查询 DSL 的编译期桩，不属于独立持久层入口的输出。
_Avoid_: 数据库脚手架

### DSL

**Form**:
`forms.yml` / `app.yml` 中一个业务对象的完整定义，是 DDL、Entity 到前端页面整条 CRUD 栈的生成源头。
_Avoid_: 实体、表

**Item**:
Form 中的一个字段定义，携带类型、校验、输入时机等语义。
_Avoid_: 列（列专指 DB 形态）

**Item type**:
Item 的类型，共八种：`text` / `number` / `select` / `multiSelect` / `time` / `onOff` / `secret` / `file`。决定校验注解、DB 列类型与前端控件。

**Builtin item（内置字段）**:
所有 Form 自动追加的三个 item：`bizId`、`createdAt`、`updatedAt`；DSL 中不书写，生成时注入。
_Avoid_: common item、公共字段、审计字段（「审计」专指审计日志）

**Builtin form（内置表单）**:
骨架预置的 User / Role / AuditLog 三个 Form，生成时自动并入菜单。与「内置字段」是两个概念。
_Avoid_: 系统表单

**Design**:
编译期查询桩语言：业务源码中书写、可编译，转换时落地为 MyBatis Mapper + XML。
_Avoid_: QueryBuilder、查询构造器

### 生成应用

**骨架（skeleton）**:
backend-skeleton 与 frontend-skeleton 两个模板工程，app-generator 复制它们作为生成项目的起点。

**权限点（permission point）**:
生成应用的最小功能权限粒度，`PermissionEnum` 的一项；每个 Form 对应 LIST / CREATE / UPDATE / DELETE 四个，Role 表单另有 GRANT_*。
_Avoid_: 权限（不带「点」时泛指 RBAC 体系整体）

**审计日志（audit log）**:
对 create / update / delete 的操作留痕，成败均记录、独立事务写入。

**Secret 三态**:
secret 类字段编辑提交协议：`null` = 不修改、`""` = 清空、非空串 = 覆盖。

**File 合并单列**:
file 类字段在业务表的存储形态：单个 VARCHAR 列，值为 `fileKey/originFileName`。
