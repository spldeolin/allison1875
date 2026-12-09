---
name: generate-persistence
description: Generate or update a Java/MyBatis persistence layer from DDL or a MySQL schema with the standalone persistence-generator CLI. Use when an agent needs Entity, Mapper, or Mapper XML files generated or refreshed from database structure.
---

# Generate persistence layer

Use the standalone `persistence-generator` entrypoint. It accepts direct arguments, writes Entity, Mapper, and Mapper XML files, and returns a text or JSON result with changed files.

## Steps

1. Inspect the target project's `pom.xml`, `src/main/java`, and resource tree. Resolve the Maven module directory, Entity package, Mapper package, and Mapper XML directory from existing code. The four paths are explicit inputs to the generator.
2. Select one data source. Use `--ddl=<sql>` for short SQL or `--ddl=@<utf8-file>` for a schema file. Use JDBC with `--jdbc-url`, `--user`, `--password`, and `--schema` when the database is the source of truth. Add `--tables=<table1,table2>` when the run is scoped to selected tables. Add `--ignore-columns=<wildcard1,wildcard2>` when some columns must not appear in generated code; wildcards are globs (`*`, `?`, `{a,b}`) matched case-insensitively against column names, for example `--ignore-columns=bak_*`. Commas inside `{}` are part of the glob, not pattern separators.

   To map a column onto an existing enum class, put `@enum <fully.qualified.EnumClass>` in the column comment, for example `COMMENT '订单状态 @enum com.example.enums.OrderStatusEnum'`. The directive is removed from the generated javadoc. The generated Entity and Mapper signatures use that enum, the CLI creates `<entity-package>.typehandler.<EnumSimpleName>TypeHandler` under the persistence source root, and the generated Mapper XML references it explicitly on the `resultMap` entries and every `#{}` placeholder that binds the column. The TypeHandler stores the enum's code in the database; the code accessor is `getCode` by default and follows `getEnumCodeMethodName` when configured. An existing TypeHandler file is never overwritten. The enum source is not required to compile the CLI, but it should exist in the target project (a missing class is logged as a warning).
3. Check that the executable is available:

   ```bash
   persistence-generator --help
   ```

   When it is not installed, build the repository entrypoint and use the resulting jar:

   ```bash
   mvn -pl persistence-generator-cli -am package -DskipTests -ntp
   java -jar persistence-generator-cli/target/persistence-generator.jar --help
   ```

4. Run the generator from the target project directory:

   ```bash
   persistence-generator \
     --module=<module-dir> \
     --entity-package=<entity-package> \
     --mapper-package=<mapper-package> \
     --mapper-xml-dir=<xml-dir> \
     --ddl=@<schema-file> \
     --format=json
   ```

   Add `--deleted-sql` and `--not-deleted-sql` for logical deletion. Add `--jakarta` for a Jakarta namespace target.
5. Treat exit code `0` as success, `1` as generation failure, and `2` as invalid arguments, an unsupported database column type, or an ignored required column. In JSON mode, parse stdout as one JSON object and inspect `status`, `code`, `tables`, `ignoredColumns`, `generatedFiles`, and `updatedFiles`. Logs are written to stderr. A type constraint failure uses `code=unsupported-column-type`, lists every affected `table.column`, and stops before writing files; ignored columns are excluded from that check. When `--ignore-columns` matches a primary key or the logical-delete column, the run stops before writing files with `code=ignored-required-column` and lists the offending `table.column` with the reason.
6. Inspect every reported file and run the target Maven module's compile or test command. Confirm that the generated Mapper XML is in the configured directory and that the generated Entity, Mapper, and XML files are included in the intended module.

The entrypoint reads the author from the target Git repository's `user.name`. Its input is the command line, and its output set is Entity, Mapper, and Mapper XML. It always uses Lombok, adds the Entity suffix, and writes the no-modify-announce. Use `persistence-generator --help` as the command-line source of truth when options change.
