package com.spldeolin.allison1875.persistencegenerator.service.impl;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.google.common.collect.Lists;
import com.spldeolin.allison1875.persistencegenerator.dto.TableAnalysisDTO;
import com.spldeolin.allison1875.persistencegenerator.facade.dto.JavaTypeDTO;
import com.spldeolin.allison1875.persistencegenerator.facade.dto.PropertyDTO;

/**
 * 钉住生成XML的信创兼容约束：
 *
 * <ol>
 *   <li>自增列不得显式插入（部分国产库不接受向自增/IDENTITY 列显式写 NULL）；</li>
 *   <li>批量插入的 VALUES 关键字必须是复数形式（VALUE 是 MySQL 方言）；</li>
 *   <li>枚举列参数始终携带专属 typeHandler，值走绑定参数、不进入被方言改写的 SQL 文本。</li>
 * </ol>
 */
class MapperXmlServiceImplTest {

    private final MapperXmlServiceImpl service = new MapperXmlServiceImpl();

    @Test
    @DisplayName("batchInsertEvenNull 不显式插入自增列")
    void batchInsertEvenNullExcludesAutoIncrementColumn() {
        String xml = String.join("\n", service.generateBatchInsertEvenNullMethod(demoTable(), "batchInsertEvenNull"));

        assertFalse(xml.contains("include refid=\"all\""), xml);
        assertFalse(xml.contains("#{one.id}"), xml);
        assertTrue(xml.contains("env_var_key"), xml);
        assertTrue(xml.contains("#{one.envVarKey}"), xml);
    }

    @Test
    @DisplayName("batchInsert 使用 VALUES 关键字而非 VALUE")
    void batchInsertUsesValuesKeyword() {
        String xml = String.join("\n", service.generateBatchInsertMethod(demoTable(), "batchInsert"));

        assertTrue(xml.contains("VALUES ("), xml);
        assertFalse(xml.contains("VALUE ("), xml);
    }

    @Test
    @DisplayName("枚举列参数始终携带 typeHandler")
    void enumColumnParamKeepsTypeHandler() {
        TableAnalysisDTO table = demoTable();
        table.getProperties().stream().filter(p -> "envVarKey".equals(p.getPropertyName())).findFirst()
                .orElseThrow().setTypeHandler("com.example.entity.typehandler.EnvKeyTypeHandler");

        String xml = String.join("\n", service.generateBatchInsertEvenNullMethod(table, "batchInsertEvenNull"));

        assertTrue(xml.contains("#{one.envVarKey,typeHandler=com.example.entity.typehandler.EnvKeyTypeHandler}"),
                xml);
    }

    @Test
    @DisplayName("insert 仅对单自增主键生成 useGeneratedKeys")
    void insertUsesGeneratedKeysOnlyForSingleAutoIncrementId() {
        String xml = String.join("\n", service.generateInsertMethod(demoTable(), "com.example.entity.Demo", "insert"));
        assertTrue(xml.contains("useGeneratedKeys=\"true\" keyProperty=\"id\""), xml);

        TableAnalysisDTO noAutoIncrement = demoTable();
        noAutoIncrement.getProperties().forEach(p -> p.setIsAutoIncrement(false));

        String noKeyXml = String.join("\n",
                service.generateInsertMethod(noAutoIncrement, "com.example.entity.Demo", "insert"));
        assertFalse(noKeyXml.contains("useGeneratedKeys"), noKeyXml);
    }

    private TableAnalysisDTO demoTable() {
        PropertyDTO id = new PropertyDTO().setColumnName("id").setPropertyName("id").setIsAutoIncrement(true)
                .setJavaType(new JavaTypeDTO().setSimpleName("Long"));
        PropertyDTO envVarKey = new PropertyDTO().setColumnName("env_var_key").setPropertyName("envVarKey")
                .setIsAutoIncrement(false).setJavaType(new JavaTypeDTO().setSimpleName("String"));
        PropertyDTO envVarValue = new PropertyDTO().setColumnName("env_var_value").setPropertyName("envVarValue")
                .setIsAutoIncrement(false).setJavaType(new JavaTypeDTO().setSimpleName("String"));
        List<PropertyDTO> properties = Lists.newArrayList(id, envVarKey, envVarValue);
        return new TableAnalysisDTO().setTableName("sandbox_env_var").setProperties(properties)
                .setIdProperties(Lists.newArrayList(id))
                .setNonIdProperties(Lists.newArrayList(envVarKey, envVarValue));
    }

}
