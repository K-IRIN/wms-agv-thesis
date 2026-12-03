package com.wmssim.sim;

import com.wmssim.kernel.sim.RunResult;
import com.wmssim.kernel.sim.Scenario;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** 把 trace 与 metrics 落到磁盘。目录不存在就创建。 */
public final class RunWriter {

    private RunWriter() {
    }

    public static void write(Path directory, Scenario scenario, RunResult result) throws IOException {
        Files.createDirectories(directory);
        Files.writeString(directory.resolve("trace.jsonl"), result.traceText(), StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("metrics.json"),
                result.metrics().toJson(result.layoutHash(), result.scenarioHash(),
                        result.traceHash(), scenario.seed()),
                StandardCharsets.UTF_8);
    }
}
