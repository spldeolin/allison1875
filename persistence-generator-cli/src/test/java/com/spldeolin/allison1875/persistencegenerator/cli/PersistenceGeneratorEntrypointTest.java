package com.spldeolin.allison1875.persistencegenerator.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.fasterxml.jackson.databind.JsonNode;
import com.spldeolin.allison1875.common.util.JsonUtils;

class PersistenceGeneratorEntrypointTest {

    @Test
    void helpDoesNotRequireProject() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();

        int exitCode = PersistenceGeneratorEntrypoint.run(new String[] {"--help"},
                new PrintStream(out), new PrintStream(err));

        assertEquals(0, exitCode);
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("--mapper-xml-dir"));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("--ignore-columns"));
        assertTrue(err.toString(StandardCharsets.UTF_8).isEmpty());
    }

    @Test
    void requiresMapperXmlDirectory(@TempDir Path project) throws Exception {
        Files.createDirectories(project.resolve("src/main/java"));
        initGit(project);
        ByteArrayOutputStream err = new ByteArrayOutputStream();

        int exitCode = PersistenceGeneratorEntrypoint.run(new String[] {
                "--module=" + project,
                "--entity-package=com.example.entity",
                "--mapper-package=com.example.mapper",
                "--ddl=CREATE TABLE t_demo (id BIGINT PRIMARY KEY)"
        }, new PrintStream(new ByteArrayOutputStream()), new PrintStream(err));

        assertEquals(2, exitCode);
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("mapper-xml-dir"));
    }

    @Test
    void generatesPersistenceFilesWithoutDesign(@TempDir Path project) throws Exception {
        Files.createDirectories(project.resolve("src/main/java"));
        initGit(project);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        String ddl = "CREATE TABLE `t_order` ("
                + "`id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',"
                + "`order_no` varchar(64) NOT NULL COMMENT '订单编号',"
                + "PRIMARY KEY (`id`), UNIQUE KEY `uk_order_no` (`order_no`)"
                + ") ENGINE=InnoDB COMMENT='订单表';";

        int exitCode = PersistenceGeneratorEntrypoint.run(new String[] {
                "--module=" + project,
                "--entity-package=com.example.entity",
                "--mapper-package=com.example.mapper",
                "--mapper-xml-dir=src/main/resources/mapper",
                "--ddl=" + ddl,
                "--format=json"
        }, new PrintStream(out), new PrintStream(err));

        assertEquals(0, exitCode, err.toString(StandardCharsets.UTF_8));
        JsonNode result = JsonUtils.toTree(out.toString(StandardCharsets.UTF_8));
        assertEquals("success", result.get("status").asText());
        assertEquals("t_order", result.get("tables").get(0).asText());

        Path entity = project.resolve("src/main/java/com/example/entity/TOrderEntity.java");
        Path mapper = project.resolve("src/main/java/com/example/mapper/TOrderMapper.java");
        Path xml = project.resolve("src/main/resources/mapper/TOrderMapper.xml");
        assertTrue(Files.exists(entity));
        assertTrue(Files.exists(mapper));
        assertTrue(Files.exists(xml));
        assertFalse(Files.exists(project.resolve("src/main/java/com/example/generated/design/TOrderDesign.java")));
        assertTrue(Files.readString(entity).contains("@Data"));
        assertTrue(Files.readString(entity).contains("Any modifications may be overwritten"));
        String mapperContent = Files.readString(mapper);
        assertTrue(mapperContent.contains("@Mapper"));
        assertTrue(mapperContent.contains("import org.apache.ibatis.annotations.Mapper;"));
    }

    @Test
    void annotatesExistingMapperWithMapperAnnotation(@TempDir Path project) throws Exception {
        Files.createDirectories(project.resolve("src/main/java/com/example/mapper"));
        initGit(project);
        Files.writeString(project.resolve("src/main/java/com/example/mapper/TOrderMapper.java"),
                "package com.example.mapper;\n\npublic interface TOrderMapper {\n}\n");

        int exitCode = PersistenceGeneratorEntrypoint.run(new String[] {
                "--module=" + project,
                "--entity-package=com.example.entity",
                "--mapper-package=com.example.mapper",
                "--mapper-xml-dir=src/main/resources/mapper",
                "--ddl=CREATE TABLE t_order (id BIGINT PRIMARY KEY)"
        }, new PrintStream(new ByteArrayOutputStream()), new PrintStream(new ByteArrayOutputStream()));

        assertEquals(0, exitCode);
        String mapperContent = Files.readString(project.resolve("src/main/java/com/example/mapper/TOrderMapper.java"));
        assertTrue(mapperContent.contains("@Mapper"));
        assertTrue(mapperContent.contains("import org.apache.ibatis.annotations.Mapper;"));
    }

    @Test
    void filtersDdlTables(@TempDir Path project) throws Exception {
        Files.createDirectories(project.resolve("src/main/java"));
        initGit(project);
        String ddl = "CREATE TABLE t_order (id BIGINT PRIMARY KEY);"
                + "CREATE TABLE t_user (id BIGINT PRIMARY KEY);";

        int exitCode = PersistenceGeneratorEntrypoint.run(new String[] {
                "--module=" + project,
                "--entity-package=com.example.entity",
                "--mapper-package=com.example.mapper",
                "--mapper-xml-dir=src/main/resources/mapper",
                "--ddl=" + ddl,
                "--tables=t_order",
                "--format=json"
        }, new PrintStream(new ByteArrayOutputStream()), new PrintStream(new ByteArrayOutputStream()));

        assertEquals(0, exitCode);
        assertTrue(Files.exists(project.resolve("src/main/java/com/example/entity/TOrderEntity.java")));
        assertFalse(Files.exists(project.resolve("src/main/java/com/example/entity/TUserEntity.java")));
    }

    @Test
    void rejectsUnsupportedColumnTypesBeforeWriting(@TempDir Path project) throws IOException {
        Files.createDirectories(project.resolve("src/main/java"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();

        int exitCode = PersistenceGeneratorEntrypoint.run(new String[] {
                "--module=" + project,
                "--entity-package=com.example.entity",
                "--mapper-package=com.example.mapper",
                "--mapper-xml-dir=src/main/resources/mapper",
                "--ddl=CREATE TABLE t_unsupported (id BIGINT PRIMARY KEY, payload BLOB)",
                "--format=json"
        }, new PrintStream(out), new PrintStream(err));

        assertEquals(2, exitCode);
        JsonNode result = JsonUtils.toTree(out.toString(StandardCharsets.UTF_8));
        assertEquals("failed", result.get("status").asText());
        assertEquals("unsupported-column-type", result.get("code").asText());
        assertTrue(result.get("error").asText().contains("t_unsupported.payload"));
        assertTrue(result.get("error").asText().contains("BLOB"));
        assertTrue(err.toString(StandardCharsets.UTF_8).isEmpty());
        assertFalse(Files.exists(project.resolve("src/main/java/com/example/entity/TUnsupportedEntity.java")));
    }

    @Test
    void mapsEnumColumnDeclaredInComment(@TempDir Path project) throws Exception {
        Files.createDirectories(project.resolve("src/main/java"));
        initGit(project);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        String ddl = "CREATE TABLE `t_order` ("
                + "`id` bigint NOT NULL AUTO_INCREMENT,"
                + "`status` enum('PENDING','PAID','CANCELLED') NOT NULL "
                + "COMMENT '订单状态 @enum com.example.enums.OrderStatusEnum',"
                + "PRIMARY KEY (`id`), KEY `idx_status` (`status`)"
                + ") ENGINE=InnoDB;";

        int exitCode = PersistenceGeneratorEntrypoint.run(new String[] {
                "--module=" + project,
                "--entity-package=com.example.entity",
                "--mapper-package=com.example.mapper",
                "--mapper-xml-dir=src/main/resources/mapper",
                "--ddl=" + ddl,
                "--format=json"
        }, new PrintStream(out), new PrintStream(err));

        assertEquals(0, exitCode, err.toString(StandardCharsets.UTF_8));
        Path entity = project.resolve("src/main/java/com/example/entity/TOrderEntity.java");
        Path typeHandler = project.resolve(
                "src/main/java/com/example/entity/typehandler/OrderStatusEnumTypeHandler.java");
        Path mapper = project.resolve("src/main/java/com/example/mapper/TOrderMapper.java");
        Path xml = project.resolve("src/main/resources/mapper/TOrderMapper.xml");
        assertTrue(Files.exists(typeHandler));

        String entityContent = Files.readString(entity);
        assertTrue(entityContent.contains("import com.example.enums.OrderStatusEnum;"));
        assertTrue(entityContent.contains("OrderStatusEnum status;"));
        assertFalse(entityContent.contains("@enum"));

        assertTrue(Files.readString(mapper).contains("import com.example.enums.OrderStatusEnum;"));
        String xmlContent = Files.readString(xml);
        assertTrue(xmlContent.contains("typeHandler=\"com.example.entity.typehandler.OrderStatusEnumTypeHandler\""));
        assertTrue(xmlContent.contains("#{status,typeHandler=com.example.entity.typehandler.OrderStatusEnumTypeHandler}"));
    }

    @Test
    void ignoresWildcardMatchedColumns(@TempDir Path project) throws Exception {
        Files.createDirectories(project.resolve("src/main/java"));
        initGit(project);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        String ddl = "CREATE TABLE `t_order` ("
                + "`id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',"
                + "`order_no` varchar(64) NOT NULL COMMENT '订单编号',"
                + "`bak_remark` varchar(255) DEFAULT NULL COMMENT '废弃备注',"
                + "PRIMARY KEY (`id`), UNIQUE KEY `uk_order_no` (`order_no`)"
                + ") ENGINE=InnoDB COMMENT='订单表';";

        int exitCode = PersistenceGeneratorEntrypoint.run(new String[] {
                "--module=" + project,
                "--entity-package=com.example.entity",
                "--mapper-package=com.example.mapper",
                "--mapper-xml-dir=src/main/resources/mapper",
                "--ddl=" + ddl,
                "--ignore-columns=bak_*",
                "--format=json"
        }, new PrintStream(out), new PrintStream(err));

        assertEquals(0, exitCode, err.toString(StandardCharsets.UTF_8));
        JsonNode result = JsonUtils.toTree(out.toString(StandardCharsets.UTF_8));
        assertEquals("t_order.bak_remark", result.get("ignoredColumns").get(0).asText());

        String entity = Files.readString(project.resolve("src/main/java/com/example/entity/TOrderEntity.java"));
        String mapper = Files.readString(project.resolve("src/main/java/com/example/mapper/TOrderMapper.java"));
        String xml = Files.readString(project.resolve("src/main/resources/mapper/TOrderMapper.xml"));
        assertFalse(entity.contains("bakRemark"));
        assertFalse(mapper.contains("bakRemark"));
        assertFalse(xml.contains("bak_remark"));
        assertTrue(entity.contains("orderNo"));
        assertTrue(xml.contains("order_no"));
    }

    @Test
    void ignoresUnsupportedColumnWhenMatched(@TempDir Path project) throws Exception {
        Files.createDirectories(project.resolve("src/main/java"));
        initGit(project);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();

        int exitCode = PersistenceGeneratorEntrypoint.run(new String[] {
                "--module=" + project,
                "--entity-package=com.example.entity",
                "--mapper-package=com.example.mapper",
                "--mapper-xml-dir=src/main/resources/mapper",
                "--ddl=CREATE TABLE t_deprecated (id BIGINT PRIMARY KEY, bak_content BLOB)",
                "--ignore-columns=BAK_*"
        }, new PrintStream(out), new PrintStream(err));

        assertEquals(0, exitCode, err.toString(StandardCharsets.UTF_8));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("ignoredColumns=t_deprecated.bak_content"));
        String entity = Files.readString(project.resolve("src/main/java/com/example/entity/TDeprecatedEntity.java"));
        assertFalse(entity.contains("bakContent"));
    }

    @Test
    void rejectsIgnoredPrimaryKey(@TempDir Path project) throws Exception {
        Files.createDirectories(project.resolve("src/main/java"));
        initGit(project);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();

        int exitCode = PersistenceGeneratorEntrypoint.run(new String[] {
                "--module=" + project,
                "--entity-package=com.example.entity",
                "--mapper-package=com.example.mapper",
                "--mapper-xml-dir=src/main/resources/mapper",
                "--ddl=CREATE TABLE t_order (bak_id BIGINT PRIMARY KEY, order_no VARCHAR(64))",
                "--ignore-columns=bak_*",
                "--format=json"
        }, new PrintStream(out), new PrintStream(err));

        assertEquals(2, exitCode);
        JsonNode result = JsonUtils.toTree(out.toString(StandardCharsets.UTF_8));
        assertEquals("failed", result.get("status").asText());
        assertEquals("ignored-required-column", result.get("code").asText());
        assertTrue(result.get("error").asText().contains("t_order.bak_id"));
        assertTrue(result.get("error").asText().contains("主键"));
        assertFalse(Files.exists(project.resolve("src/main/java/com/example/entity/TOrderEntity.java")));
    }

    @Test
    void rejectsIgnoredDeleteFlagColumn(@TempDir Path project) throws Exception {
        Files.createDirectories(project.resolve("src/main/java"));
        initGit(project);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        String ddl = "CREATE TABLE t_order (id BIGINT PRIMARY KEY,"
                + " is_deleted TINYINT(1) NOT NULL DEFAULT 0)";

        int exitCode = PersistenceGeneratorEntrypoint.run(new String[] {
                "--module=" + project,
                "--entity-package=com.example.entity",
                "--mapper-package=com.example.mapper",
                "--mapper-xml-dir=src/main/resources/mapper",
                "--ddl=" + ddl,
                "--deleted-sql=is_deleted=1",
                "--not-deleted-sql=is_deleted=0",
                "--ignore-columns=is_{deleted,removed}",
                "--format=json"
        }, new PrintStream(out), new PrintStream(err));

        assertEquals(2, exitCode);
        JsonNode result = JsonUtils.toTree(out.toString(StandardCharsets.UTF_8));
        assertEquals("ignored-required-column", result.get("code").asText());
        assertTrue(result.get("error").asText().contains("t_order.is_deleted"));
        assertTrue(result.get("error").asText().contains("逻辑删除列"));
        assertFalse(Files.exists(project.resolve("src/main/java/com/example/entity/TOrderEntity.java")));
    }

    private static void initGit(Path project) throws IOException, InterruptedException {
        Process init = new ProcessBuilder("git", "-C", project.toString(), "init", "-q").start();
        assertEquals(0, init.waitFor());
        Process config = new ProcessBuilder("git", "-C", project.toString(), "config", "user.name", "Test User")
                .start();
        assertEquals(0, config.waitFor());
    }

}
