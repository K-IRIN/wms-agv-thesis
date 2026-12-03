package com.wmssim.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * 内核纯度守卫（ADR-002）。
 *
 * <p>内核零 IO、零框架、确定性，这三条不能只写在文档里。这个测试扫描
 * {@code kernel/src/main/java}，出现禁用写法就让构建失败。
 */
class KernelPurityTest {

    private static final Path MAIN_SOURCES = Path.of("src/main/java");

    private static final Map<String, String> FORBIDDEN = forbidden();

    private static Map<String, String> forbidden() {
        Map<String, String> rules = new LinkedHashMap<>();
        rules.put("org.springframework", "kernel 不允许依赖 Spring");
        rules.put("java.sql.", "kernel 不允许访问数据库");
        rules.put("javax.sql.", "kernel 不允许访问数据库");
        rules.put("java.net.http", "kernel 不允许发起 HTTP");
        rules.put("java.net.Socket", "kernel 不允许网络 IO");
        rules.put("java.io.File", "kernel 不允许文件 IO");
        rules.put("java.nio.file.Files", "kernel 不允许文件 IO");
        rules.put("java.nio.file.Paths", "kernel 不允许文件 IO");
        rules.put("System.currentTimeMillis", "时间必须来自 Tick，不能读墙钟");
        rules.put("System.nanoTime", "时间必须来自 Tick，不能读墙钟");
        rules.put("Instant.now", "时间必须来自 Tick，不能读墙钟");
        rules.put("LocalDateTime.now", "时间必须来自 Tick，不能读墙钟");
        rules.put("LocalDate.now", "时间必须来自 Tick，不能读墙钟");
        rules.put("new Random()", "随机必须由注入 seed 驱动");
        rules.put("Math.random", "随机必须由注入 seed 驱动");
        rules.put("ThreadLocalRandom", "随机必须由注入 seed 驱动");
        return Map.copyOf(rules);
    }

    @Test
    void mainSourcesExist() throws IOException {
        assertTrue(Files.isDirectory(MAIN_SOURCES), "kernel 主源码目录必须存在: " + MAIN_SOURCES.toAbsolutePath());
        try (Stream<Path> files = Files.walk(MAIN_SOURCES)) {
            assertTrue(
                    files.anyMatch(path -> path.toString().endsWith(".java")),
                    "kernel 主源码目录里至少要有一个 .java 文件");
        }
    }

    @Test
    void kernelStaysPure() throws IOException {
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(MAIN_SOURCES)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                List<String> lines = Files.readAllLines(file);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i);
                    for (Map.Entry<String, String> rule : FORBIDDEN.entrySet()) {
                        if (line.contains(rule.getKey())) {
                            violations.add(
                                    file + ":" + (i + 1) + " 出现 `" + rule.getKey() + "` — " + rule.getValue());
                        }
                    }
                }
            }
        }
        if (!violations.isEmpty()) {
            fail("kernel 纯度违规:\n" + String.join("\n", violations));
        }
        assertEquals(0, violations.size());
    }
}
