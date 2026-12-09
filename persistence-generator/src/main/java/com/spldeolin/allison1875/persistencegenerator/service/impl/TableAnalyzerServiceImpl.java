package com.spldeolin.allison1875.persistencegenerator.service.impl;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.Result;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import com.alibaba.druid.sql.SQLUtils;
import com.alibaba.druid.sql.ast.SQLExpr;
import com.alibaba.druid.sql.ast.SQLName;
import com.alibaba.druid.sql.ast.expr.SQLIntegerExpr;
import com.alibaba.druid.sql.ast.expr.SQLTextLiteralExpr;
import com.alibaba.druid.sql.ast.statement.SQLColumnDefinition;
import com.alibaba.druid.sql.ast.statement.SQLCreateTableStatement;
import com.alibaba.druid.sql.ast.statement.SQLTableElement;
import com.alibaba.druid.sql.dialect.mysql.ast.MySqlKey;
import com.alibaba.druid.sql.dialect.mysql.ast.MySqlPrimaryKey;
import com.alibaba.druid.sql.dialect.mysql.ast.MySqlUnique;
import com.alibaba.druid.util.JdbcConstants;
import com.google.common.base.Joiner;
import com.google.common.collect.HashBasedTable;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Table;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.spldeolin.allison1875.common.config.Config;
import com.spldeolin.allison1875.common.config.DomainContext;
import com.spldeolin.allison1875.common.exception.Allison1875Exception;
import com.spldeolin.allison1875.common.util.CollectionUtils;
import com.spldeolin.allison1875.common.util.CompilationUnitUtils;
import com.spldeolin.allison1875.common.util.MoreStringUtils;
import com.spldeolin.allison1875.common.util.WildcardUtils;
import com.spldeolin.allison1875.persistencegenerator.dto.IndexDTO;
import com.spldeolin.allison1875.persistencegenerator.dto.TableAnalysisDTO;
import com.spldeolin.allison1875.persistencegenerator.exception.IgnoredRequiredColumnException;
import com.spldeolin.allison1875.persistencegenerator.facade.dto.JavaTypeDTO;
import com.spldeolin.allison1875.persistencegenerator.facade.dto.PropertyDTO;
import com.spldeolin.allison1875.persistencegenerator.service.TableAnalyzerService;
import com.spldeolin.allison1875.persistencegenerator.util.EnumCommentUtils;
import lombok.extern.slf4j.Slf4j;

/**
 * @author Deolin 2020-07-12
 */
@Singleton
@Slf4j
public class TableAnalyzerServiceImpl implements TableAnalyzerService {

    static {
        System.setProperty("org.jooq.no-logo", "true");
    }

    @Inject
    private Config config;

    @Override
    public List<TableAnalysisDTO> analyzeTable() {
        List<TableAnalysisDTO> tableAnalyses = Lists.newArrayList();

        // 数据源为jdbcUrl
        if (StringUtils.isNotEmpty(config.getJdbcUrl())) {
            log.info("analyze tables from jdbc, url={}", config.getJdbcUrl());
            tableAnalyses = analyzeFromInformationSchema();
        }

        // 数据源为ddl
        if (StringUtils.isEmpty(config.getJdbcUrl()) && StringUtils.isNotEmpty(config.getDdl())) {
            log.info("analyze tables from ddl");
            tableAnalyses = analyzeFromDdl();
        }

        // 统一处理
        for (TableAnalysisDTO tableAnalysis : tableAnalyses) {

            removeIgnoredProperties(tableAnalysis);

            // 忽略列剔除后，再解析注释中的枚举声明，让枚举列通过后续的不支持类型检查
            for (PropertyDTO property : tableAnalysis.getProperties()) {
                applyEnumColumn(property);
            }

            removeUnsupportedProperties(tableAnalysis);

            // 将索引进行平铺（防止idx_1(col_1, col_2)和idx_2(col_1)重复生成queryByCol1方法；提前进行subList处理，简化生成的逻辑）
            List<IndexDTO> flattenIndices = Lists.newArrayList();
            for (IndexDTO index : tableAnalysis.getIndices()) {
                for (int i = 0; i < index.getProperties().size(); i++) {
                    List<PropertyDTO> indexProperties = index.getProperties().subList(0, i + 1);
                    boolean isUnique = i == index.getProperties().size() - 1 ? index.getIsUnique() : false;
                    IndexDTO flattenIndex = new IndexDTO().setProperties(indexProperties).setIsUnique(isUnique);

                    if (flattenIndices.contains(flattenIndex)) {
                        // 如果已经平铺，并且发现该联合关系是唯一联合索引，则把已平铺的索引设置为唯一
                        if (isUnique) {
                            flattenIndices.get(flattenIndices.indexOf(flattenIndex)).setIsUnique(true);
                        }
                    } else {
                        flattenIndices.add(flattenIndex);
                    }
                }
            }
            tableAnalysis.setIndices(flattenIndices);

        }
        return tableAnalyses;
    }

    private List<TableAnalysisDTO> analyzeFromInformationSchema() {
        try (Connection conn = DriverManager.getConnection(config.getJdbcUrl(), config.getUserName(),
                config.getPassword())) {
            DSLContext dsl = DSL.using(conn, SQLDialect.MYSQL);
            String tableNameCond = "IS NOT NULL";
            List<String> tables = config.getTables();
            if (CollectionUtils.isNotEmpty(tables)) {
                tables = tables.stream().map(one -> "'" + one + "'").collect(Collectors.toList());
                tableNameCond = Joiner.on(',').appendTo(new StringBuilder("IN ("), tables).append(")").toString();
            }

            // 查询字段
            Result<Record> columns = queryColumns(dsl, config.getSchema(), tableNameCond);

            // 查询索引
            Result<Record> indices = queryIndices(dsl, config.getSchema(), tableNameCond);

            // 聚合结果
            return aggregateResults(columns, indices);
        } catch (Exception e) {
            log.error("QueryInformationSchemaProc.process", e);
            return Lists.newArrayList();
        }
    }

    private List<TableAnalysisDTO> aggregateResults(Result<Record> columnRecords, Result<Record> indexRecords) {
        Map<String/*tableName*/, TableAnalysisDTO> tableMap = new LinkedHashMap<>();
        Table<String/*tableName*/, String/*columnName*/, PropertyDTO> propertyMap = HashBasedTable.create();
        Table<String/*tableName*/, String/*indexName*/, IndexDTO> indexMap = HashBasedTable.create();

        for (Record record : columnRecords) {
            String tableName = record.getValue("TABLE_NAME", String.class);
            String columnName = record.getValue("COLUMN_NAME", String.class);

            TableAnalysisDTO tableAnalysis = tableMap.get(tableName);
            if (tableAnalysis == null) {
                tableAnalysis = new TableAnalysisDTO();
                tableAnalysis.setTableName(tableName);
                tableAnalysis.setEntityName(MoreStringUtils.toUpperCamel(tableName) + endWith());
                tableAnalysis.setMapperName(MoreStringUtils.toUpperCamel(tableName) + "Mapper");
                tableAnalysis.setDescrption(record.getValue("TABLE_COMMENT", String.class));
                tableAnalysis.setIsAllPropertiesNotNull(true);
                tableMap.put(tableName, tableAnalysis);
            }

            PropertyDTO property = new PropertyDTO();
            property.setColumnName(columnName);
            property.setPropertyName(MoreStringUtils.toLowerCamel(columnName));
            property.setDescription(record.getValue("COLUMN_COMMENT", String.class));
            property.setLength(record.getValue("CHARACTER_MAXIMUM_LENGTH", Long.class));
            property.setNotnull("NO".equals(record.getValue("IS_NULLABLE", String.class)));
            property.setDefaultValue(record.getValue("COLUMN_DEFAULT", String.class));
            property.setIsAutoIncrement(record.getValue("EXTRA") != null && record.getValue("EXTRA", String.class)
                    .contains("auto_increment"));
            property.setJavaType(jdbcType2javaType(record.getValue("COLUMN_TYPE", String.class),
                    record.getValue("DATA_TYPE", String.class), property, tableAnalysis));
            if ("PRI".equalsIgnoreCase(record.getValue("COLUMN_KEY", String.class))) {
                tableAnalysis.getIdProperties().add(property);
            } else {
                tableAnalysis.getNonIdProperties().add(property);
            }
            tableAnalysis.getProperties().add(property);
            if (columnName.equals(getDeleteFlagName())) {
                tableAnalysis.setIsDeleteFlagExist(true);
            }
            propertyMap.put(tableName, columnName, property);
            if (!property.getNotnull()) {
                tableAnalysis.setIsAllPropertiesNotNull(false);
            }
        }

        for (Record record : indexRecords) {
            String tableName = record.getValue("TABLE_NAME", String.class);
            String indexName = record.getValue("INDEX_NAME", String.class);

            IndexDTO index = indexMap.get(tableName, indexName);
            if (index == null) {
                index = new IndexDTO();
                index.setIsUnique(record.getValue("NON_UNIQUE", Integer.class) == 0);
                tableMap.get(tableName).getIndices().add(index);
                indexMap.put(tableName, indexName, index);
            }

            PropertyDTO property = propertyMap.get(tableName, record.get("COLUMN_NAME", String.class));
            index.getProperties().add(property);
        }
        return Lists.newArrayList(tableMap.values());
    }

    protected JavaTypeDTO jdbcType2javaType(String columnType, String dataType, PropertyDTO property,
            TableAnalysisDTO tableAnalysis) {
        if (columnType == null || dataType == null) {
            throw new IllegalArgumentException("illegal argument.");
        }
        if (StringUtils.containsIgnoreCase(columnType, "tinyint(1)")) {
            return new JavaTypeDTO().setClass(Boolean.class);
        }
        if (StringUtils.equalsAnyIgnoreCase(dataType, "varchar", "char", "text", "mediumtext", "longtext")) {
            return new JavaTypeDTO().setClass(String.class);
        }
        if ("tinyint".equalsIgnoreCase(dataType)) {
            return new JavaTypeDTO().setClass(Byte.class);
        }
        if ("int".equalsIgnoreCase(dataType)) {
            return new JavaTypeDTO().setClass(Integer.class);
        }
        if ("bigint".equalsIgnoreCase(dataType)) {
            return new JavaTypeDTO().setClass(Long.class);
        }
        if ("date".equalsIgnoreCase(dataType)) {
            return new JavaTypeDTO().setClass(LocalDate.class);
        }
        if ("time".equalsIgnoreCase(dataType)) {
            return new JavaTypeDTO().setClass(LocalTime.class);
        }
        if ("datetime".equalsIgnoreCase(dataType)) {
            return new JavaTypeDTO().setClass(LocalDateTime.class);
        }
        if ("timestamp".equalsIgnoreCase(dataType)) {
            return new JavaTypeDTO().setClass(LocalDateTime.class);
        }
        if ("decimal".equalsIgnoreCase(dataType)) {
            return new JavaTypeDTO().setClass(BigDecimal.class);
        }
        if ("double".equalsIgnoreCase(dataType)) {
            return new JavaTypeDTO().setClass(Double.class);
        }
        return null;
    }

    /**
     * 列注释中声明了 {@code @enum <枚举类全限定名>} 时，将该列映射到声明的现成枚举类，并登记专属TypeHandler
     */
    private void applyEnumColumn(PropertyDTO property) {
        EnumCommentUtils.extractEnumQualifier(property.getDescription()).ifPresent(qualifier -> {
            if (!qualifier.contains(".")) {
                throw new Allison1875Exception("@enum 之后需要枚举类的全限定名，column="
                        + property.getColumnName() + ", qualifier=" + qualifier);
            }
            String simpleName = MoreStringUtils.splitAndGetLastPart(qualifier, ".");
            property.setJavaType(new JavaTypeDTO().setSimpleName(simpleName).setQualifier(qualifier));
            property.setTypeHandler(
                    DomainContext.get().getEntityPackage() + ".typehandler." + simpleName + "TypeHandler");
            if (CompilationUnitUtils.tryFindCu(DomainContext.get().getEnumSourceRoot(), qualifier).isEmpty()) {
                log.warn("enum type not found in enum source root, qualifier={}", qualifier);
            }
            property.setDescription(EnumCommentUtils.stripEnumDirective(property.getDescription()));
        });
    }

    private String endWith() {
        return config.getIsEntityEndWithEntity() ? "Entity" : "";
    }

    private Result<Record> queryColumns(DSLContext dsl, String tableSchema, String tableNameCond) {
        String sql = "SELECT " + "t1.TABLE_NAME, " + "t2.TABLE_COMMENT, " + "t1.COLUMN_NAME, " + "t1.DATA_TYPE, "
                + "t1.COLUMN_TYPE, " + "t1.COLUMN_COMMENT, " + "t1.COLUMN_KEY, " + "t1.CHARACTER_MAXIMUM_LENGTH, "
                + "t1.IS_NULLABLE, " + "t1.COLUMN_DEFAULT, " + "t1.EXTRA, " + "t1.ORDINAL_POSITION "
                + "FROM information_schema.COLUMNS t1 " + "JOIN information_schema.TABLES t2 "
                + "  ON t1.TABLE_SCHEMA = t2.TABLE_SCHEMA " + " AND t1.TABLE_NAME = t2.TABLE_NAME "
                + "WHERE t1.TABLE_SCHEMA = ? " + "  AND t1.TABLE_NAME " + tableNameCond + " "
                + "ORDER BY t1.TABLE_NAME, t1.ORDINAL_POSITION";
        return dsl.fetch(sql, tableSchema);
    }

    private Result<Record> queryIndices(DSLContext dsl, String tableSchema, String tableNameCond) {
        String sql = "SELECT " + "s.TABLE_NAME, " + "s.COLUMN_NAME, " + "s.INDEX_NAME, " + "s.NON_UNIQUE, "
                + "s.INDEX_TYPE, " + "s.SEQ_IN_INDEX " + "FROM information_schema.STATISTICS s "
                + "WHERE s.TABLE_SCHEMA = ? " + "  AND s.TABLE_NAME " + tableNameCond
                + " AND s.INDEX_NAME != 'PRIMARY' " + "ORDER BY s.TABLE_NAME, s.INDEX_NAME, s.SEQ_IN_INDEX";
        return dsl.fetch(sql, tableSchema);
    }

    private List<TableAnalysisDTO> analyzeFromDdl() {
        List<TableAnalysisDTO> tableAnalyses = Lists.newArrayList();
        SQLUtils.parseStatements(config.getDdl(), JdbcConstants.MYSQL).stream()
                .filter(stmt -> stmt instanceof SQLCreateTableStatement).map(stmt -> ((SQLCreateTableStatement) stmt))
                .forEach(createTable -> {
                    TableAnalysisDTO tableAnalysis = new TableAnalysisDTO();
                    SQLExpr tableSourceExpr = createTable.getTableSource().getExpr();
                    String tableName = ((SQLName) tableSourceExpr).getSimpleName().replace("`", "");
                    if (CollectionUtils.isNotEmpty(config.getTables()) && !config.getTables().contains(tableName)) {
                        log.info("skip ddl table due to tables filter, tableName={}", tableName);
                        return;
                    }
                    tableAnalysis.setTableName(tableName);
                    String upperCamelTableName = MoreStringUtils.toUpperCamel(tableName);
                    tableAnalysis.setEntityName(upperCamelTableName + endWith());
                    tableAnalysis.setMapperName(upperCamelTableName + "Mapper");
                    if (createTable.getComment() != null) {
                        tableAnalysis.setDescrption(((SQLTextLiteralExpr) createTable.getComment()).getText());
                    }
                    tableAnalysis.setIsAllPropertiesNotNull(true);
                    Map<String/*columnName*/, PropertyDTO> properties = Maps.newHashMap();
                    for (SQLColumnDefinition columnDef : createTable.getColumnDefinitions()) {
                        PropertyDTO property = new PropertyDTO();
                        String columnName = columnDef.getName().getSimpleName().replace("`", "");
                        property.setColumnName(columnName);
                        property.setPropertyName(MoreStringUtils.toLowerCamel(columnName));
                        if (columnDef.getComment() != null) {
                            property.setDescription(((SQLTextLiteralExpr) columnDef.getComment()).getText());
                        } else {
                            property.setDescription("");
                        }
                        property.setLength(getLength(columnDef));
                        property.setNotnull(columnDef.containsNotNullConstraint());
                        if (columnDef.getDefaultExpr() != null) {
                            property.setDefaultValue(columnDef.getDefaultExpr().toString());
                        }
                        property.setIsAutoIncrement(columnDef.isAutoIncrement());
                        property.setJavaType(
                                jdbcType2javaType(columnDef.getDataType().toString(), columnDef.getDataType().getName(),
                                        property, tableAnalysis));
                        if ((createTable.getPrimaryKeyNames() != null && createTable.getPrimaryKeyNames()
                                .contains(columnName)) || columnDef.isPrimaryKey()) {
                            tableAnalysis.getIdProperties().add(property);
                        } else {
                            tableAnalysis.getNonIdProperties().add(property);
                        }
                        tableAnalysis.getProperties().add(property);
                        if (columnName.equals(getDeleteFlagName())) {
                            tableAnalysis.setIsDeleteFlagExist(true);
                        }
                        if (!property.getNotnull()) {
                            tableAnalysis.setIsAllPropertiesNotNull(false);
                        }
                        properties.put(columnName, property);
                    }
                    // 索引
                    for (SQLTableElement sqlTableElement : createTable.getTableElementList()) {
                        if (sqlTableElement instanceof MySqlKey && !(sqlTableElement instanceof MySqlPrimaryKey)) {
                            IndexDTO index = new IndexDTO();
                            index.setProperties(((MySqlKey) sqlTableElement).getIndexDefinition().getColumns().stream()
                                    .map(o -> properties.get(o.getExpr().toString().replace("`", "")))
                                    .collect(Collectors.toList()));
                            index.setIsUnique(sqlTableElement instanceof MySqlUnique);
                            tableAnalysis.getIndices().add(index);
                        }
                    }
                    tableAnalyses.add(tableAnalysis);
                });
        return tableAnalyses;
    }

    private static Long getLength(SQLColumnDefinition column) {
        List<SQLExpr> arguments = column.getDataType().getArguments();
        if (!arguments.isEmpty()) {
            SQLExpr sqlExpr = arguments.get(0);
            if (sqlExpr instanceof SQLIntegerExpr) {
                return ((SQLIntegerExpr) sqlExpr).getNumber().longValue();
            }
        }
        return null;
    }

    private void removeIgnoredProperties(TableAnalysisDTO tableAnalysis) {
        List<String> ignoreColumns = config.getIgnoreColumns();
        if (CollectionUtils.isEmpty(ignoreColumns)) {
            return;
        }
        Set<String> ignoredColumnNames = tableAnalysis.getProperties().stream()
                .map(PropertyDTO::getColumnName)
                .filter(columnName -> ignoreColumns.stream()
                        .anyMatch(wildcard -> WildcardUtils.matchesIgnoreCase(wildcard, columnName)))
                .collect(Collectors.toSet());
        if (ignoredColumnNames.isEmpty()) {
            return;
        }

        List<String> violatedColumns = Lists.newArrayList();
        for (PropertyDTO idProperty : tableAnalysis.getIdProperties()) {
            if (ignoredColumnNames.contains(idProperty.getColumnName())) {
                violatedColumns.add(tableAnalysis.getTableName() + "." + idProperty.getColumnName() + "（主键）");
            }
        }
        String deleteFlagName = getDeleteFlagName();
        if (deleteFlagName != null && ignoredColumnNames.contains(deleteFlagName)) {
            violatedColumns.add(tableAnalysis.getTableName() + "." + deleteFlagName + "（逻辑删除列）");
        }
        if (!violatedColumns.isEmpty()) {
            throw new IgnoredRequiredColumnException(
                    "不能忽略持久层生成所依赖的列：\n- " + String.join("\n- ", violatedColumns));
        }

        tableAnalysis.getProperties().removeIf(property -> ignoredColumnNames.contains(property.getColumnName()));
        tableAnalysis.getIdProperties().removeIf(property -> ignoredColumnNames.contains(property.getColumnName()));
        tableAnalysis.getNonIdProperties()
                .removeIf(property -> ignoredColumnNames.contains(property.getColumnName()));
        tableAnalysis.getIndices().removeIf(index -> index.getProperties().stream()
                .anyMatch(property -> property == null || ignoredColumnNames.contains(property.getColumnName())));
        tableAnalysis.setIsAllPropertiesNotNull(
                tableAnalysis.getProperties().stream().allMatch(property -> Boolean.TRUE.equals(property.getNotnull())));
        log.info("remove ignored properties, tableName={}, columnNames={}", tableAnalysis.getTableName(),
                ignoredColumnNames);
    }

    private void removeUnsupportedProperties(TableAnalysisDTO tableAnalysis) {
        for (PropertyDTO prop : tableAnalysis.getProperties()) {
            if (prop.getJavaType() == null) {
                log.warn("unsupport jbdcType, column={}.{}", tableAnalysis.getTableName(), prop.getColumnName());
            }
        }
        tableAnalysis.getProperties().removeIf(p -> p.getJavaType() == null);
        tableAnalysis.getIdProperties().removeIf(p -> p.getJavaType() == null);
        tableAnalysis.getNonIdProperties().removeIf(p -> p.getJavaType() == null);
        for (IndexDTO index : tableAnalysis.getIndices()) {
            index.getProperties().removeIf(p -> p == null || p.getJavaType() == null);
        }
        tableAnalysis.getIndices().removeIf(index -> index.getProperties().isEmpty());
    }

    private String getDeleteFlagName() {
        String sql = config.getNotDeletedSql();
        if (StringUtils.isEmpty(sql) || StringUtils.isEmpty(config.getDeletedSql())) {
            return null;
        }
        if (!sql.contains("=")) {
            log.warn("notDeletedSql is not a equation, ignore,  '{}'", sql);
            return null;
        }
        return sql.split("=")[0].trim();
    }

}
