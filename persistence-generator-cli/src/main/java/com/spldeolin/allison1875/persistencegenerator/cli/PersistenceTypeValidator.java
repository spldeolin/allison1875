package com.spldeolin.allison1875.persistencegenerator.cli;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import com.alibaba.druid.sql.SQLUtils;
import com.alibaba.druid.sql.ast.SQLName;
import com.alibaba.druid.sql.ast.expr.SQLTextLiteralExpr;
import com.alibaba.druid.sql.ast.statement.SQLColumnDefinition;
import com.alibaba.druid.sql.ast.statement.SQLCreateTableStatement;
import com.alibaba.druid.util.JdbcConstants;
import com.spldeolin.allison1875.common.util.WildcardUtils;
import com.spldeolin.allison1875.persistencegenerator.util.EnumCommentUtils;

/**
 * Scans database columns before the standalone entrypoint writes files.
 *
 * <p>Collects unsupported column types, ignored columns matched by glob patterns, and ignore
 * patterns matching nothing.
 *
 * @author Deolin 2026-11-10
 */
final class PersistenceTypeValidator {

    private static final String SUPPORTED_TYPE_HINT = "支持的映射为 tinyint(1)->Boolean、tinyint->Byte、int->Integer、"
            + "bigint->Long、varchar/char/text/mediumtext/longtext->String、date->LocalDate、"
            + "time->LocalTime、datetime/timestamp->LocalDateTime、decimal->BigDecimal、double->Double；"
            + "列注释声明 @enum <枚举类全限定名> 时，该列映射为声明的枚举类";

    private PersistenceTypeValidator() {
        throw new UnsupportedOperationException("Never instantiate me.");
    }

    static PreflightResult scan(String ddl, List<String> tables, List<String> ignoreColumns) {
        PreflightResult result = new PreflightResult(ignoreColumns);
        Set<String> tableFilter = new HashSet<>(tables);
        SQLUtils.parseStatements(ddl, JdbcConstants.MYSQL).stream()
                .filter(SQLCreateTableStatement.class::isInstance)
                .map(SQLCreateTableStatement.class::cast)
                .forEach(createTable -> {
                    String tableName = tableName(createTable);
                    if (tableFilter.isEmpty() || tableFilter.contains(tableName)) {
                        for (SQLColumnDefinition column : createTable.getColumnDefinitions()) {
                            String columnName = column.getName().getSimpleName().replace("`", "");
                            if (result.accept(tableName, columnName)) {
                                String columnType = column.getDataType().toString();
                                String dataType = column.getDataType().getName();
                                String comment = column.getComment() instanceof SQLTextLiteralExpr literal
                                        ? literal.getText() : null;
                                result.checkType(tableName, columnName, columnType, dataType, comment);
                            }
                        }
                    }
                });
        return result;
    }

    static PreflightResult scan(String jdbcUrl, String user, String password, String schema,
            List<String> tables, List<String> ignoreColumns) {
        PreflightResult result = new PreflightResult(ignoreColumns);
        Set<String> tableFilter = new HashSet<>(tables);
        String sql = "SELECT TABLE_NAME, COLUMN_NAME, DATA_TYPE, COLUMN_TYPE, COLUMN_COMMENT "
                + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? "
                + "ORDER BY TABLE_NAME, ORDINAL_POSITION";
        try (Connection connection = DriverManager.getConnection(jdbcUrl, user, password);
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, schema);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    String tableName = resultSet.getString("TABLE_NAME");
                    if (tableFilter.isEmpty() || tableFilter.contains(tableName)) {
                        String columnName = resultSet.getString("COLUMN_NAME");
                        if (result.accept(tableName, columnName)) {
                            result.checkType(tableName, columnName, resultSet.getString("COLUMN_TYPE"),
                                    resultSet.getString("DATA_TYPE"), resultSet.getString("COLUMN_COMMENT"));
                        }
                    }
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取 JDBC 列类型失败: " + e.getMessage(), e);
        }
        return result;
    }

    static String unsupportedMessage(List<String> columns) {
        return "检测到当前持久层生成器不支持的数据库列类型，已在写盘前停止生成。\n"
                + String.join("\n", columns.stream().map(column -> "- " + column).toList()) + "\n"
                + SUPPORTED_TYPE_HINT + "。请调整数据库类型或提供项目级类型映射后重试。";
    }

    private static String tableName(SQLCreateTableStatement createTable) {
        if (!(createTable.getTableSource().getExpr() instanceof SQLName sqlName)) {
            throw new IllegalArgumentException("无法读取 DDL 表名");
        }
        return sqlName.getSimpleName().replace("`", "");
    }

    private static boolean isSupported(String columnType, String dataType, String comment) {
        if (EnumCommentUtils.extractEnumQualifier(comment).isPresent()) {
            return true;
        }
        String normalizedColumnType = columnType.toLowerCase(Locale.ROOT);
        String normalizedDataType = dataType.toLowerCase(Locale.ROOT);
        if (normalizedColumnType.contains("tinyint(1)")) {
            return true;
        }
        return switch (normalizedDataType) {
            case "varchar", "char", "text", "mediumtext", "longtext", "tinyint", "int", "bigint", "date",
                    "time", "datetime", "timestamp", "decimal", "double" -> true;
            default -> false;
        };
    }

    static final class PreflightResult {

        private final List<String> ignoreColumns;

        private final List<String> unsupportedColumns = new ArrayList<>();

        private final List<String> ignoredColumns = new ArrayList<>();

        private final Set<String> matchedIgnorePatterns = new HashSet<>();

        private PreflightResult(List<String> ignoreColumns) {
            this.ignoreColumns = ignoreColumns;
        }

        /**
         * @return true when the column participates in the type check
         */
        private boolean accept(String tableName, String columnName) {
            List<String> hitPatterns = ignoreColumns.stream()
                    .filter(wildcard -> WildcardUtils.matchesIgnoreCase(wildcard, columnName))
                    .toList();
            if (hitPatterns.isEmpty()) {
                return true;
            }
            matchedIgnorePatterns.addAll(hitPatterns);
            ignoredColumns.add(tableName + "." + columnName);
            return false;
        }

        private void checkType(String tableName, String columnName, String columnType, String dataType,
                String comment) {
            if (!isSupported(columnType, dataType, comment)) {
                unsupportedColumns.add(tableName + "." + columnName + " (" + columnType + ")");
            }
        }

        List<String> getUnsupportedColumns() {
            return unsupportedColumns;
        }

        List<String> getIgnoredColumns() {
            return ignoredColumns;
        }

        List<String> getUnmatchedIgnorePatterns() {
            return ignoreColumns.stream().filter(pattern -> !matchedIgnorePatterns.contains(pattern)).toList();
        }
    }

}
