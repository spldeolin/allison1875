package com.spldeolin.allison1875.cli.it.persistencegenerator;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

/**
 * persistence-generator enum-column 集成测试。
 *
 * <p>验证列注释中通过 {@code @enum <全限定名>} 声明枚举后：
 * 1. Entity 字段映射到现成的枚举类
 * 2. entity.typehandler 子包生成专属 TypeHandler
 * 3. Mapper XML 的 resultMap 与参数占位符显式引用该 TypeHandler
 * 4. Mapper 接口签名使用枚举类型并添加 import
 *
 * @author Deolin 2026-12-09
 */
public class EnumColumnItTest extends PersistenceGeneratorItBaseTest {

    @Test
    void test() throws IOException {
        runPersistenceGenerator("enum-column");

        String typeHandlerQualifier = "com.example.entity.typehandler.OrderStatusEnumTypeHandler";

        // ========== 1. Entity 映射到现成枚举 ==========
        File entityFile = new File(basedir, "src/main/java/com/example/entity/TOrderEntity.java");
        assertTrue(entityFile.exists(), "TOrderEntity.java should be generated");
        String entityContent = Files.readString(entityFile.toPath(), StandardCharsets.UTF_8);
        assertTrue(entityContent.contains("import com.example.enums.OrderStatusEnum;"),
                "Entity should import the existing enum");
        assertTrue(entityContent.contains("OrderStatusEnum status;"),
                "Entity should declare status as the existing enum");
        assertFalse(entityContent.contains("@enum"),
                "Entity javadoc should not contain the @enum directive");

        // ========== 2. 专属 TypeHandler 生成 ==========
        File typeHandlerFile = new File(basedir,
                "src/main/java/com/example/entity/typehandler/OrderStatusEnumTypeHandler.java");
        assertTrue(typeHandlerFile.exists(), "OrderStatusEnumTypeHandler.java should be generated");
        String typeHandlerContent = Files.readString(typeHandlerFile.toPath(), StandardCharsets.UTF_8);
        assertTrue(typeHandlerContent.contains("package com.example.entity.typehandler;"),
                "TypeHandler should be in the entity.typehandler package");
        assertTrue(typeHandlerContent.contains("class OrderStatusEnumTypeHandler extends BaseTypeHandler<OrderStatusEnum>"),
                "TypeHandler should bind to the existing enum");
        assertTrue(typeHandlerContent.contains("import com.example.enums.OrderStatusEnum;"),
                "TypeHandler should import the existing enum");
        assertTrue(typeHandlerContent.contains("parameter.getCode()"),
                "TypeHandler should persist the enum code");
        assertTrue(typeHandlerContent.contains("OrderStatusEnum.values()"),
                "TypeHandler should read back by enum values");

        // ========== 3. Mapper XML 显式 typeHandler ==========
        File mapperXmlFile = new File(basedir, "src/main/resources/mapper/TOrderMapper.xml");
        assertTrue(mapperXmlFile.exists(), "TOrderMapper.xml should be generated");
        String xmlContent = Files.readString(mapperXmlFile.toPath(), StandardCharsets.UTF_8);
        assertTrue(xmlContent.contains(
                        "<result column=\"status\" property=\"status\" typeHandler=\"" + typeHandlerQualifier + "\"/>"),
                "resultMap should reference the typeHandler explicitly");
        assertTrue(xmlContent.contains("#{status,typeHandler=" + typeHandlerQualifier + "}"),
                "insert/update/query placeholders should reference the typeHandler explicitly");
        assertTrue(xmlContent.contains("#{one.status,typeHandler=" + typeHandlerQualifier + "}"),
                "batch insert placeholders should reference the typeHandler explicitly");

        // ========== 4. Mapper 接口签名使用枚举 ==========
        File mapperFile = new File(basedir, "src/main/java/com/example/mapper/TOrderMapper.java");
        assertTrue(mapperFile.exists(), "TOrderMapper.java should be generated");
        String mapperContent = Files.readString(mapperFile.toPath(), StandardCharsets.UTF_8);
        assertTrue(mapperContent.contains("@Mapper"),
                "Mapper interface should be annotated for annotation-based scanning");
        assertTrue(mapperContent.contains("import com.example.enums.OrderStatusEnum;"),
                "Mapper should import the existing enum");
        assertTrue(mapperContent.contains("OrderStatusEnum status"),
                "Mapper index method should use the existing enum as parameter type");
    }

}
