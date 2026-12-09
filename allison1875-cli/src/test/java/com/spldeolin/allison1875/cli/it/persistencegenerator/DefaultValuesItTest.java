package com.spldeolin.allison1875.cli.it.persistencegenerator;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

/**
 * persistence-generator default-values 集成测试。
 *
 * <p>验证 DDL 字段的 DEFAULT 不会生成 Entity 字段的初始值，仅保留在 Javadoc 中。
 *
 * @author Deolin 2026-05-16
 */
public class DefaultValuesItTest extends PersistenceGeneratorItBaseTest {

    @Test
    void test() throws IOException {
        runPersistenceGenerator("default-values");

        File entityFile = new File(basedir, "src/main/java/com/example/entity/TDefaultValueEntity.java");
        assertTrue(entityFile.exists(), "TDefaultValueEntity.java should be generated");
        String entityContent = new String(Files.readAllBytes(entityFile.toPath()), StandardCharsets.UTF_8);

        assertTrue(entityContent.contains("Integer status;"), "status should be declared");
        assertTrue(entityContent.contains("String name;"), "name should be declared");
        assertTrue(entityContent.contains("Long version;"), "version should be declared");
        assertTrue(entityContent.contains("Boolean enabled;"), "enabled should be declared");
        assertTrue(entityContent.contains("BigDecimal amount;"), "amount should be declared");

        assertFalse(entityContent.contains("Integer status ="), "status should NOT have initializer");
        assertFalse(entityContent.contains("String name ="), "name should NOT have initializer");
        assertFalse(entityContent.contains("Long version ="), "version should NOT have initializer");
        assertFalse(entityContent.contains("Boolean enabled ="), "enabled should NOT have initializer");
        assertFalse(entityContent.contains("BigDecimal amount ="), "amount should NOT have initializer");

        assertTrue(entityContent.contains("默认：'0'"), "default value should still be documented in Javadoc");
    }

}
