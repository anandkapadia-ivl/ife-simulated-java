package com.ife.simulator.correlation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ife.simulator.common.RunDirectoryManager;
import com.ife.simulator.domain.ArtifactManifestEntry;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Read-modify-write appender for {@code manifests/artifact-manifest.json}. The manifest is a
 * JSON array; both native (this class, from Java) and synthetic (generate_synthetic_artifacts.py)
 * artifact variants append to the same file, so every append is atomic (temp file + rename).
 */
@Component
public class ManifestWriter {

    private final RunDirectoryManager runDirectoryManager;
    // Lenient on read: synthetic entries are appended by generate_synthetic_artifacts.py
    // (a separate, independently-evolving implementation) and may carry extra metadata
    // fields beyond ArtifactManifestEntry's own - only missing REQUIRED fields should fail.
    private final ObjectMapper objectMapper = new ObjectMapper()
            .enable(com.fasterxml.jackson.databind.SerializationFeature.INDENT_OUTPUT)
            .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private final ReentrantLock lock = new ReentrantLock();

    public ManifestWriter(RunDirectoryManager runDirectoryManager) {
        this.runDirectoryManager = runDirectoryManager;
    }

    public Path manifestPath(String runId) {
        return runDirectoryManager.manifestsDir(runId).resolve("artifact-manifest.json");
    }

    public void append(String runId, ArtifactManifestEntry entry) {
        lock.lock();
        try {
            Path path = manifestPath(runId);
            List<ArtifactManifestEntry> entries = readAll(runId);
            entries.add(entry);
            writeAll(path, entries);
        } finally {
            lock.unlock();
        }
    }

    public List<ArtifactManifestEntry> readAll(String runId) {
        Path path = manifestPath(runId);
        if (!Files.exists(path)) {
            return new ArrayList<>();
        }
        try {
            String content = Files.readString(path);
            if (content.isBlank()) {
                return new ArrayList<>();
            }
            ArtifactManifestEntry[] arr = objectMapper.readValue(content, ArtifactManifestEntry[].class);
            List<ArtifactManifestEntry> list = new ArrayList<>();
            for (ArtifactManifestEntry e : arr) {
                list.add(e);
            }
            return list;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read artifact manifest for run " + runId, e);
        }
    }

    private void writeAll(Path path, List<ArtifactManifestEntry> entries) {
        try {
            Path tmp = path.resolveSibling(path.getFileName().toString() + ".tmp");
            objectMapper.writeValue(tmp.toFile(), entries);
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write artifact manifest at " + path, e);
        }
    }
}
