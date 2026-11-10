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
import com.alibaba.druid.sql.ast.statement.SQLColumnDefinition;
import com.alibaba.druid.sql.ast.statement.SQLCreateTableStatement;
import com.alibaba.druid.util.JdbcConstants;

/**
 * Validates database column types before the standalone entrypoint writes files.
 *
 * @author Deolin 2026-11-10
 */
final class PersistenceTypeValidator {

    private static final String SUPPORTED_TYPE_HINT = "支持的映射为 tinyint(1)->Boolean、tinyint->Byte、int->Integer、"
            + "bigint->Long、varchar/char/text/mediumtext/longtext->String、date->LocalDate、"
            + "time->LocalTime、datetime/timestamp->LocalDateTime、decimal->BigDecimal、double->Double";

    private PersistenceTypeValidator() {
        throw new UnsupportedOperationException("Never instantiate me.");
    }

    static List<String> findUnsupportedColumns(String ddl, List<String> tables) {
        List<String> unsupported = new ArrayList<>();
        Set<String> tableFilter = new HashSet<>(tables);
        SQLUtils.parseStatements(ddl, JdbcConstants.MYSQL).stream()
                .filter(SQLCreateTableStatement.class::isInstance)
                .map(SQLCreateTableStatement.class::cast)
                .forEach(createTable -> {
                    String tableName = tableName(createTable);
                    if (tableFilter.isEmpty() || tableFilter.contains(tableName)) {
                        for (SQLColumnDefinition column : createTable.getColumnDefinitions()) {
                            String columnType = column.getDataType().toString();
                            String dataType = column.getDataType().getName();
                            if (!isSupported(columnType, dataType)) {
                                unsupported.add(tableName + "." + column.getName().getSimpleName()
                                        + " (" + columnType + ")");
                            }
                        }
                    }
                });
        return unsupported;
    }

    static List<String> findUnsupportedColumns(String jdbcUrl, String user, String password, String schema,
            List<String> tables) {
        List<String> unsupported = new ArrayList<>();
        Set<String> tableFilter = new HashSet<>(tables);
        String sql = "SELECT TABLE_NAME, COLUMN_NAME, DATA_TYPE, COLUMN_TYPE "
                + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? "
                + "ORDER BY TABLE_NAME, ORDINAL_POSITION";
        try (Connection connection = DriverManager.getConnection(jdbcUrl, user, password);
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, schema);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    String tableName = resultSet.getString("TABLE_NAME");
                    if (tableFilter.isEmpty() || tableFilter.contains(tableName)) {
                        String dataType = resultSet.getString("DATA_TYPE");
                        String columnType = resultSet.getString("COLUMN_TYPE");
                        if (!isSupported(columnType, dataType)) {
                            unsupported.add(tableName + "." + resultSet.getString("COLUMN_NAME")
                                    + " (" + columnType + ")");
                        }
                    }
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取 JDBC 列类型失败: " + e.getMessage(), e);
        }
        return unsupported;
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

    private static boolean isSupported(String columnType, String dataType) {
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

}
