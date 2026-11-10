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

    private static void initGit(Path project) throws IOException, InterruptedException {
        Process init = new ProcessBuilder("git", "-C", project.toString(), "init", "-q").start();
        assertEquals(0, init.waitFor());
        Process config = new ProcessBuilder("git", "-C", project.toString(), "config", "user.name", "Test User")
                .start();
        assertEquals(0, config.waitFor());
    }

}
