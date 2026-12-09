package com.spldeolin.allison1875.persistencegenerator.cli;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.slf4j.LoggerFactory;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.ConsoleAppender;
import com.alibaba.druid.sql.SQLUtils;
import com.alibaba.druid.sql.ast.SQLName;
import com.alibaba.druid.sql.ast.statement.SQLCreateTableStatement;
import com.alibaba.druid.util.JdbcConstants;
import com.spldeolin.allison1875.common.Allison1875;
import com.spldeolin.allison1875.common.config.Config;
import com.spldeolin.allison1875.common.config.DomainConfig;
import com.spldeolin.allison1875.common.config.DomainContext;
import com.spldeolin.allison1875.common.enums.ToolEnum;
import com.spldeolin.allison1875.common.util.JsonUtils;
import com.spldeolin.allison1875.persistencegenerator.PersistenceGeneratorModule;
import com.spldeolin.allison1875.persistencegenerator.cli.PersistenceTypeValidator.PreflightResult;
import com.spldeolin.allison1875.persistencegenerator.exception.IgnoredRequiredColumnException;
import lombok.extern.slf4j.Slf4j;

/**
 * Agent-friendly standalone entrypoint for persistence generation.
 *
 * <p>The entrypoint constructs the small in-memory configuration required by the existing
 * persistence-generator kernel. It does not read {@code .allison1875.yml} and always disables
 * Design generation.
 *
 * @author Deolin 2026-11-10
 */
@Slf4j
public class PersistenceGeneratorEntrypoint {

    private static final String DEFAULT_DOMAIN_NAME = "persistence";

    private static final String PLACEHOLDER_PACKAGE = "com.spldeolin.allison1875.generated";

    private static final Pattern FORMAT_JSON = Pattern.compile("--format=json(?:$|\\s)", Pattern.CASE_INSENSITIVE);

    public static void main(String[] args) {
        int exitCode = run(args, System.out, System.err);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    /**
     * Run the CLI without terminating the current JVM.
     *
     * @return 0 for success, 1 for generation failure, and 2 for invalid arguments
     */
    public static int run(String[] args, PrintStream out, PrintStream err) {
        boolean json = hasJsonFormat(args);
        if (json) {
            configureJsonLogging();
        }

        try {
            CliOptions options = CliOptions.parse(args);
            if (options.help) {
                out.print(usage());
                return 0;
            }

            Path module = options.module;
            Map<Path, byte[]> before = snapshot(module, options.mapperXmlDir);
            List<String> tables = discoverTables(options);
            if (tables.isEmpty()) {
                throw new CliException("数据源中未发现任何表");
            }
            PreflightResult preflight = preflight(options);

            String gitUser = readGitUser(module);
            Config config = buildConfig(options, gitUser);
            try {
                Allison1875.letsGo(ToolEnum.PERSISTENCE_GENERATOR, config, DEFAULT_DOMAIN_NAME);
            } finally {
                DomainContext.remove();
            }

            Map<Path, byte[]> after = snapshot(module, options.mapperXmlDir);
            GenerationReport report = GenerationReport.from(tables, preflight.getIgnoredColumns(), before, after);
            printReport(report, options.format, out);
            return 0;
        } catch (CliException e) {
            printFailure(e, json, out, err);
            return 2;
        } catch (Throwable e) {
            IgnoredRequiredColumnException ignored = findCause(e, IgnoredRequiredColumnException.class);
            if (ignored != null) {
                printFailure(CliException.constraint("ignored-required-column", ignored.getMessage()), json, out,
                        err);
                return 2;
            }
            String message = rootMessage(e);
            err.println("persistence-generator 执行失败: " + message);
            if (json) {
                printFailure(new CliException(message), true, out, err);
            }
            return 1;
        }
    }

    private static Config buildConfig(CliOptions options, String gitUser) {
        DomainConfig domain = DomainConfig.builder()
                .name(DEFAULT_DOMAIN_NAME)
                .controllerModule(options.module.toString())
                .controllerPackage(PLACEHOLDER_PACKAGE + ".controller")
                .dtoModule(options.module.toString())
                .reqDTOPackage(PLACEHOLDER_PACKAGE + ".dto.req")
                .respDTOPackage(PLACEHOLDER_PACKAGE + ".dto.resp")
                .enumModule(options.module.toString())
                .enumPackage(PLACEHOLDER_PACKAGE + ".enums")
                .serviceModule(options.module.toString())
                .servicePackage(PLACEHOLDER_PACKAGE + ".service")
                .serviceImplModule(options.module.toString())
                .serviceImplPackage(PLACEHOLDER_PACKAGE + ".service.impl")
                .persistenceModule(options.module.toString())
                .mapperPackage(options.mapperPackage)
                .entityPackage(options.entityPackage)
                .designPackage(PLACEHOLDER_PACKAGE + ".design")
                .paramDTOPackage(PLACEHOLDER_PACKAGE + ".dto.param")
                .recordDTOPackage(PLACEHOLDER_PACKAGE + ".dto.record")
                .wholeDTOPackage(PLACEHOLDER_PACKAGE + ".dto.whole")
                .mapperXmlDirs(List.of(options.mapperXmlDir.toFile()))
                .build();

        return Config.builder()
                .domains(List.of(domain))
                .author(gitUser)
                .isDataModelWithoutLombok(false)
                .enableNoModifyAnnounce(true)
                .enableJavaxMoveToJakarta(options.jakarta)
                .persistenceGeneratorModule(PersistenceGeneratorModule.class.getName())
                .jdbcUrl(options.jdbcUrl)
                .userName(options.user)
                .password(options.password)
                .schema(options.schema)
                .ddl(options.ddl)
                .tables(options.tables)
                .ignoreColumns(options.ignoreColumns)
                .enableGenerateDesign(false)
                .isEntityEndWithEntity(true)
                .getEnumCodeMethodName("getCode")
                .deletedSql(options.deletedSql)
                .notDeletedSql(options.notDeletedSql)
                .build();
    }

    private static List<String> discoverTables(CliOptions options) {
        if (!options.tables.isEmpty()) {
            return options.tables;
        }
        if (options.ddl != null) {
            try {
                Set<String> names = new LinkedHashSet<>();
                SQLUtils.parseStatements(options.ddl, JdbcConstants.MYSQL).stream()
                        .filter(SQLCreateTableStatement.class::isInstance)
                        .map(SQLCreateTableStatement.class::cast)
                        .map(SQLCreateTableStatement::getTableSource)
                        .map(source -> source.getExpr())
                        .filter(SQLName.class::isInstance)
                        .map(SQLName.class::cast)
                        .map(SQLName::getSimpleName)
                        .map(one -> one.replace("`", ""))
                        .forEach(names::add);
                return List.copyOf(names);
            } catch (RuntimeException e) {
                throw new CliException("无法解析 --ddl: " + rootMessage(e), e);
            }
        }

        try (Connection connection = DriverManager.getConnection(options.jdbcUrl, options.user, options.password);
                ResultSet resultSet = connection.getMetaData().getTables(options.schema, null, null,
                        new String[] {"TABLE"})) {
            Set<String> names = new TreeSet<>();
            while (resultSet.next()) {
                names.add(resultSet.getString("TABLE_NAME"));
            }
            return List.copyOf(names);
        } catch (SQLException e) {
            throw new CliException("无法读取 JDBC 表结构: " + e.getMessage(), e);
        }
    }

    private static PreflightResult preflight(CliOptions options) {
        PreflightResult result;
        try {
            if (options.ddl != null) {
                result = PersistenceTypeValidator.scan(options.ddl, options.tables, options.ignoreColumns);
            } else {
                result = PersistenceTypeValidator.scan(options.jdbcUrl, options.user, options.password,
                        options.schema, options.tables, options.ignoreColumns);
            }
        } catch (RuntimeException e) {
            throw new CliException("无法校验数据库列类型: " + rootMessage(e), e);
        }
        for (String pattern : result.getUnmatchedIgnorePatterns()) {
            log.warn("忽略模式未命中任何列, pattern={}", pattern);
        }
        if (!result.getUnsupportedColumns().isEmpty()) {
            throw CliException.constraint("unsupported-column-type",
                    PersistenceTypeValidator.unsupportedMessage(result.getUnsupportedColumns()));
        }
        return result;
    }

    private static String readGitUser(Path module) {
        Process process;
        try {
            process = new ProcessBuilder("git", "-C", module.toString(), "config", "--get", "user.name")
                    .redirectErrorStream(true)
                    .start();
        } catch (IOException e) {
            throw new CliException("无法执行 git config 读取 user.name", e);
        }
        try {
            String value = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            int exitCode = process.waitFor();
            if (exitCode != 0 || value.isEmpty()) {
                throw new CliException("目标项目未配置 git user.name");
            }
            return value;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CliException("读取 git user.name 被中断", e);
        } catch (IOException e) {
            throw new CliException("读取 git user.name 失败", e);
        }
    }

    private static Map<Path, byte[]> snapshot(Path module, Path mapperXmlDir) {
        Map<Path, byte[]> result = new LinkedHashMap<>();
        snapshotDirectory(module.resolve("src/main/java"), result);
        snapshotDirectory(mapperXmlDir, result);
        return result;
    }

    private static void snapshotDirectory(Path directory, Map<Path, byte[]> result) {
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (var paths = Files.walk(directory)) {
            paths.filter(Files::isRegularFile)
                    .filter(PersistenceGeneratorEntrypoint::isGeneratedSource)
                    .forEach(path -> {
                        try {
                            result.put(path.toAbsolutePath().normalize(), Files.readAllBytes(path));
                        } catch (IOException e) {
                            throw new UncheckedCliException(e);
                        }
                    });
        } catch (IOException e) {
            throw new CliException("扫描生成文件失败: " + directory, e);
        } catch (UncheckedCliException e) {
            throw new CliException("读取生成文件失败", e.getCause());
        }
    }

    private static boolean isGeneratedSource(Path path) {
        String name = path.getFileName().toString();
        return name.endsWith(".java") || name.endsWith(".xml");
    }

    private static void printReport(GenerationReport report, OutputFormat format, PrintStream out) {
        if (format == OutputFormat.JSON) {
            out.println(JsonUtils.toJson(report.toMap()));
            return;
        }
        out.println("status=success");
        out.println("tables=" + String.join(",", report.tables));
        out.println("ignoredColumns=" + String.join(",", report.ignoredColumns));
        out.println("generatedFiles=" + String.join(",", report.generatedFiles));
        out.println("updatedFiles=" + String.join(",", report.updatedFiles));
    }

    private static void printFailure(CliException exception, boolean json, PrintStream out, PrintStream err) {
        if (json) {
            Map<String, Object> failure = new LinkedHashMap<>();
            failure.put("status", "failed");
            if (exception.code != null) {
                failure.put("code", exception.code);
            }
            failure.put("error", exception.getMessage());
            out.println(JsonUtils.toJson(failure));
            return;
        }
        err.println("persistence-generator 参数错误: " + exception.getMessage());
    }

    private static boolean hasJsonFormat(String[] args) {
        return Arrays.stream(args).anyMatch(arg -> FORMAT_JSON.matcher(arg).find());
    }

    private static void configureJsonLogging() {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        context.reset();

        PatternLayoutEncoder encoder = new PatternLayoutEncoder();
        encoder.setContext(context);
        encoder.setPattern("%d{HH:mm:ss.SSS} [%level] [%thread] %logger{0}:%line - %msg%n");
        encoder.start();

        ConsoleAppender<ILoggingEvent> appender = new ConsoleAppender<>();
        appender.setContext(context);
        appender.setTarget("System.err");
        appender.setEncoder(encoder);
        appender.start();

        Logger root = context.getLogger(Logger.ROOT_LOGGER_NAME);
        root.setLevel(Level.INFO);
        root.addAppender(appender);
        Logger project = context.getLogger("com.spldeolin.allison1875");
        project.setLevel(Level.DEBUG);
        project.setAdditive(false);
        project.addAppender(appender);
    }

    private static <T extends Throwable> T findCause(Throwable throwable, Class<T> causeType) {
        Throwable current = throwable;
        while (current != null) {
            if (causeType.isInstance(current)) {
                return causeType.cast(current);
            }
            current = current.getCause() == current ? null : current.getCause();
        }
        return null;
    }

    private static String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return Objects.toString(current.getMessage(), current.getClass().getSimpleName());
    }

    private static String usage() {
        return """
                Usage:
                  persistence-generator --module=<dir> --entity-package=<package>
                    --mapper-package=<package> --mapper-xml-dir=<dir>
                    (--ddl=<sql|@file> | --jdbc-url=<url> --user=<name> --password=<value> --schema=<name>)
                    [--tables=<table1,table2>] [--ignore-columns=<wildcard1,wildcard2>]
                    [--deleted-sql=<sql>] [--not-deleted-sql=<sql>]
                    [--jakarta] [--format=text|json]

                Fixed behavior:
                  - Generates Entity, Mapper, and Mapper XML only.
                  - Rejects unsupported database column types before writing files.
                  - Uses Lombok, Entity suffix, and no-modify-announce.
                  - Reads author from git user.name.
                  - Maps a column to an existing enum when its comment contains
                    '@enum <fully.qualified.EnumClass>'; generates entity.typehandler.<Enum>TypeHandler
                    and references it explicitly in the Mapper XML.
                  - Relative module paths resolve from the current working directory.
                  - Relative mapper XML paths resolve from --module.
                """;
    }

    private enum OutputFormat {
        TEXT,
        JSON
    }

    private static final class CliOptions {

        private Path module;

        private String entityPackage;

        private String mapperPackage;

        private Path mapperXmlDir;

        private String ddl;

        private String jdbcUrl;

        private String user;

        private String password;

        private String schema;

        private List<String> tables = List.of();

        private List<String> ignoreColumns = List.of();

        private String deletedSql;

        private String notDeletedSql;

        private boolean jakarta;

        private OutputFormat format = OutputFormat.TEXT;

        private boolean help;

        static CliOptions parse(String[] args) {
            CliOptions options = new CliOptions();
            Map<String, String> values = new LinkedHashMap<>();
            for (String arg : args) {
                if ("--help".equals(arg) || "-h".equals(arg)) {
                    options.help = true;
                    continue;
                }
                if ("--jakarta".equals(arg)) {
                    options.jakarta = true;
                    continue;
                }
                if (!arg.startsWith("--") || !arg.contains("=")) {
                    throw new CliException("参数必须使用 --key=value 形式: " + arg);
                }
                int separator = arg.indexOf('=');
                String key = arg.substring(2, separator);
                String value = arg.substring(separator + 1);
                if (key.isEmpty() || value.isEmpty()) {
                    throw new CliException("参数值不能为空: " + arg);
                }
                if (values.put(key, value) != null) {
                    throw new CliException("参数重复: --" + key);
                }
            }
            if (options.help) {
                return options;
            }

            Set<String> known = Set.of("module", "entity-package", "mapper-package", "mapper-xml-dir", "ddl",
                    "jdbc-url", "user", "password", "schema", "tables", "ignore-columns", "deleted-sql",
                    "not-deleted-sql", "format");
            for (String key : values.keySet()) {
                if (!known.contains(key)) {
                    throw new CliException("未知参数: --" + key);
                }
            }
            options.module = requiredPath(values, "module");
            options.entityPackage = required(values, "entity-package");
            options.mapperPackage = required(values, "mapper-package");
            Path xmlDir = Path.of(required(values, "mapper-xml-dir"));
            options.mapperXmlDir = xmlDir.isAbsolute() ? xmlDir.normalize() : options.module.resolve(xmlDir).normalize();
            if (!Files.isDirectory(options.module)) {
                throw new CliException("--module 不是目录: " + options.module);
            }
            if (!Files.isDirectory(options.module.resolve("src/main/java"))) {
                throw new CliException("--module 缺少 src/main/java: " + options.module);
            }

            options.ddl = values.get("ddl");
            if (options.ddl != null && options.ddl.startsWith("@")) {
                Path ddlFile = Path.of(options.ddl.substring(1));
                if (!ddlFile.isAbsolute()) {
                    ddlFile = Path.of(".").toAbsolutePath().resolve(ddlFile).normalize();
                }
                try {
                    options.ddl = Files.readString(ddlFile, StandardCharsets.UTF_8);
                } catch (IOException e) {
                    throw new CliException("无法读取 --ddl 文件: " + ddlFile, e);
                }
            }

            options.jdbcUrl = values.get("jdbc-url");
            options.user = values.get("user");
            options.password = values.get("password");
            options.schema = values.get("schema");
            boolean anyJdbc = options.jdbcUrl != null || options.user != null || options.password != null
                    || options.schema != null;
            boolean completeJdbc = options.jdbcUrl != null && options.user != null && options.password != null
                    && options.schema != null;
            if ((options.ddl == null) == !anyJdbc) {
                throw new CliException("必须在 --ddl 或完整 JDBC 参数之间选择一种数据源");
            }
            if (anyJdbc && !completeJdbc) {
                throw new CliException("JDBC 数据源必须同时提供 --jdbc-url、--user、--password、--schema");
            }

            String tables = values.get("tables");
            if (tables != null) {
                options.tables = Arrays.stream(tables.split(","))
                        .map(String::trim)
                        .filter(one -> !one.isEmpty())
                        .distinct()
                        .toList();
                if (options.tables.isEmpty()) {
                    throw new CliException("--tables 至少需要一个表名");
                }
            }
            String ignoreColumns = values.get("ignore-columns");
            if (ignoreColumns != null) {
                options.ignoreColumns = splitIgnorePatterns(ignoreColumns);
                if (options.ignoreColumns.isEmpty()) {
                    throw new CliException("--ignore-columns 至少需要一个列名通配符");
                }
            }
            options.deletedSql = values.get("deleted-sql");
            options.notDeletedSql = values.get("not-deleted-sql");
            String format = values.get("format");
            if (format != null) {
                try {
                    options.format = OutputFormat.valueOf(format.toUpperCase());
                } catch (IllegalArgumentException e) {
                    throw new CliException("--format 只支持 text 或 json");
                }
            }
            return options;
        }

        /**
         * 逗号分隔通配符，但 {} 内的逗号属于 glob 语法，不作为分隔符。
         */
        private static List<String> splitIgnorePatterns(String value) {
            List<String> patterns = new ArrayList<>();
            StringBuilder current = new StringBuilder();
            boolean escaping = false;
            int inCurlies = 0;
            for (char currentChar : value.toCharArray()) {
                if (escaping) {
                    current.append(currentChar);
                    escaping = false;
                } else if (currentChar == '\\') {
                    current.append(currentChar);
                    escaping = true;
                } else if (currentChar == '{') {
                    inCurlies++;
                    current.append(currentChar);
                } else if (currentChar == '}') {
                    inCurlies = inCurlies > 0 ? inCurlies - 1 : 0;
                    current.append(currentChar);
                } else if (currentChar == ',' && inCurlies == 0) {
                    patterns.add(current.toString());
                    current.setLength(0);
                } else {
                    current.append(currentChar);
                }
            }
            patterns.add(current.toString());
            return patterns.stream().map(String::trim).filter(pattern -> !pattern.isEmpty()).distinct().toList();
        }

        private static String required(Map<String, String> values, String key) {
            String value = values.get(key);
            if (value == null || value.isBlank()) {
                throw new CliException("缺少必填参数: --" + key);
            }
            return value;
        }

        private static Path requiredPath(Map<String, String> values, String key) {
            return Path.of(required(values, key)).toAbsolutePath().normalize();
        }
    }

    private static final class GenerationReport {

        private final List<String> tables;

        private final List<String> ignoredColumns;

        private final List<String> generatedFiles;

        private final List<String> updatedFiles;

        private GenerationReport(List<String> tables, List<String> ignoredColumns, List<String> generatedFiles,
                List<String> updatedFiles) {
            this.tables = tables;
            this.ignoredColumns = ignoredColumns;
            this.generatedFiles = generatedFiles;
            this.updatedFiles = updatedFiles;
        }

        static GenerationReport from(List<String> tables, List<String> ignoredColumns, Map<Path, byte[]> before,
                Map<Path, byte[]> after) {
            List<String> generated = new ArrayList<>();
            List<String> updated = new ArrayList<>();
            Set<Path> paths = new TreeSet<>((left, right) -> left.toString().compareTo(right.toString()));
            paths.addAll(after.keySet());
            for (Path path : paths) {
                byte[] oldContent = before.get(path);
                if (oldContent == null) {
                    generated.add(path.toString());
                } else if (!Arrays.equals(oldContent, after.get(path))) {
                    updated.add(path.toString());
                }
            }
            return new GenerationReport(List.copyOf(tables), List.copyOf(ignoredColumns), List.copyOf(generated),
                    List.copyOf(updated));
        }

        Map<String, Object> toMap() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", "success");
            result.put("tables", tables);
            result.put("ignoredColumns", ignoredColumns);
            result.put("generatedFiles", generatedFiles);
            result.put("updatedFiles", updatedFiles);
            return result;
        }
    }

    private static final class CliException extends RuntimeException {

        private final String code;

        private CliException(String message) {
            this(null, message, null);
        }

        private CliException(String message, Throwable cause) {
            this(null, message, cause);
        }

        private CliException(String code, String message, Throwable cause) {
            super(message, cause);
            this.code = code;
        }

        private static CliException constraint(String code, String message) {
            return new CliException(code, message, null);
        }
    }

    private static final class UncheckedCliException extends RuntimeException {

        private UncheckedCliException(Throwable cause) {
            super(cause);
        }
    }

}
