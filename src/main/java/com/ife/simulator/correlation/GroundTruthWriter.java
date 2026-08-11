package com.ife.simulator.correlation;

import com.ife.simulator.common.RunDirectoryManager;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Stamps run-specific identifiers into the static per-scenario expected-findings and
 * source-correlation-map templates (classpath resources authored once per scenario) and
 * writes the result into the run directory. Scenario content (root cause, markers, expected
 * code locations) does not change between runs of the same scenario; only run_id,
 * correlation_id, and timestamps do.
 */
@Component
public class GroundTruthWriter {

    private final RunDirectoryManager runDirectoryManager;

    public GroundTruthWriter(RunDirectoryManager runDirectoryManager) {
        this.runDirectoryManager = runDirectoryManager;
    }

    public Path writeExpectedFindings(CorrelationContext ctx) {
        String template = readTemplate("ground-truth-templates/" + ctx.scenarioId() + ".expected-findings.json");
        String stamped = stamp(template, ctx);
        Path target = runDirectoryManager.groundTruthDir(ctx.runId()).resolve("expected-findings.json");
        writeFile(target, stamped);
        return target;
    }

    public Path writeSourceCorrelationMap(CorrelationContext ctx) {
        String template = readTemplate("correlation-templates/" + ctx.scenarioId() + ".source-correlation.json");
        String stamped = stamp(template, ctx);
        Path target = runDirectoryManager.manifestsDir(ctx.runId()).resolve("source-correlation-map.json");
        writeFile(target, stamped);
        return target;
    }

    private String stamp(String template, CorrelationContext ctx) {
        return template
                .replace("{{RUN_ID}}", ctx.runId())
                .replace("{{SCENARIO_ID}}", ctx.scenarioId())
                .replace("{{CORRELATION_ID}}", ctx.correlationId());
    }

    private String readTemplate(String classpathLocation) {
        try (InputStream in = new ClassPathResource(classpathLocation).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Missing ground-truth template: " + classpathLocation, e);
        }
    }

    private void writeFile(Path target, String content) {
        try {
            Files.createDirectories(target.getParent());
            Files.writeString(target, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write ground-truth file at " + target, e);
        }
    }
}
