# Allison 1875

> 「 *Dedicated to allison, I cannot say anymore.* 」

A toolkit for ultra-low-code-intrusive analysis and transformation of Java source code based on AST (Abstract Syntax
Tree). It targets Spring Boot + MyBatis projects, generating boilerplate code from lightweight DSLs and database
schemas.

## Tools

| Tool                    | Description                                                |
|-------------------------|------------------------------------------------------------|
| `doc-analyzer`          | Generate API documentation from Spring Web MVC controllers |
| `handler-transformer`   | Transform DSL init blocks into Spring MVC request handlers |
| `persistence-generator` | Generate MyBatis persistence layer from MySQL DDL          |
| `query-transformer`     | Transform QueryChain DSL into MyBatis CRUD + SQL           |
| `star-transformer`      | Transform StarChain DSL into join queries + data assembly  |
| `form-generator`        | Generate full CRUD stack from YAML form DSL (composite)    |
| `app-generator`         | Generate a full-stack application from app.yml DSL         |

## Quick Start

### Prerequisites

- JDK 21+
- Maven 3.6+
- Git

### Install

```bash
curl -fsSL https://raw.githubusercontent.com/spldeolin/allison1875/master/install.sh | bash
```

To install a specific branch or tag:

```bash
curl -fsSL https://raw.githubusercontent.com/spldeolin/allison1875/master/install.sh | bash -s -- --branch 13.0
```

安装脚本同时提供 `persistence-generator` 独立入口。它直接根据命令行参数生成 Entity、Mapper 和 Mapper XML，不读取 `.allison1875.yml`，也不生成 Design。

```bash
persistence-generator --module=dao \
  --entity-package=com.example.entity \
  --mapper-package=com.example.mapper \
  --mapper-xml-dir=src/main/resources/mapper \
  --ddl=@sql/schema.sql --format=json
```

运行 `persistence-generator --help` 查看完整参数。相对 `--mapper-xml-dir` 路径以 `--module` 为基准，`--ddl=@path` 从 UTF-8 文件读取 DDL。

入口会在写盘前检查数据库列类型。遇到当前映射范围之外的类型时返回 `unsupported-column-type`，并列出受影响的 `table.column`。

### Usage

```bash
allison1875 --tool=<toolName> --config=/path/to/allison1875.yml [--domain=<name>]
```

### Uninstall

```bash
allison1875-uninstall
```

## Contributing

```bash
git clone https://github.com/spldeolin/allison1875.git
cd allison1875
mvn install -DskipTests
```

Run tests:

```bash
mvn test -pl allison1875-cli -am
```

See [`CLAUDE.md`](CLAUDE.md) for coding conventions, architecture overview, and development workflows.
