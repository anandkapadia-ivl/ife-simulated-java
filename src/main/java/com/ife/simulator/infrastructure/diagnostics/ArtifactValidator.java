package com.ife.simulator.infrastructure.diagnostics;

import com.ife.simulator.common.ChecksumUtil;
import com.ife.simulator.domain.ArtifactManifestEntry;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Performs the minimum validation described in section 20 of the master prompt: existence,
 * non-empty, a plausible signature/header for the artifact's declared type and mode, and a
 * checksum match against the manifest's recorded SHA-256. This is header/structural
 * validation, not a full parse by an ecosystem-native tool.
 */
@Component
public class ArtifactValidator {

    public ArtifactValidationResult validate(ArtifactManifestEntry entry) {
        List<String> details = new ArrayList<>();
        String location = (entry.path() != null && !entry.path().isBlank()) ? entry.path() : entry.filename();
        Path file = Path.of(location);
        boolean exists = Files.exists(file);
        details.add(exists ? "file exists" : "file missing: " + file);
        if (!exists) {
            return new ArtifactValidationResult(entry.artifactId(), entry.filename(), false, false, false, false,
                    "INVALID", details);
        }

        long size;
        try {
            size = Files.size(file);
        } catch (IOException e) {
            details.add("failed to stat file: " + e.getMessage());
            return new ArtifactValidationResult(entry.artifactId(), entry.filename(), true, false, false, false,
                    "INVALID", details);
        }
        boolean nonEmpty = size > 0;
        details.add("size=" + size + " bytes");

        boolean signaturePlausible = checkSignature(entry, file, details);

        boolean checksumMatches = true;
        if (entry.sha256() != null && !entry.sha256().isBlank()) {
            try {
                String actualSha256 = ChecksumUtil.sha256(file);
                checksumMatches = actualSha256.equalsIgnoreCase(entry.sha256());
                details.add(checksumMatches ? "checksum matches manifest" : "checksum MISMATCH: expected "
                        + entry.sha256() + " actual " + actualSha256);
            } catch (IOException e) {
                checksumMatches = false;
                details.add("failed to compute checksum: " + e.getMessage());
            }
        } else {
            details.add("no checksum recorded in manifest entry - skipped");
        }

        String overallStatus;
        if (!nonEmpty) {
            overallStatus = "INVALID";
        } else if (!checksumMatches) {
            overallStatus = "INVALID";
        } else if (!signaturePlausible) {
            overallStatus = "VALID_WITH_WARNINGS";
        } else if ("synthetic".equals(entry.mode())) {
            overallStatus = "SYNTHETIC_VALID";
        } else {
            overallStatus = entry.validationStatus() != null ? entry.validationStatus() : "VALID";
        }

        return new ArtifactValidationResult(entry.artifactId(), entry.filename(), true, nonEmpty,
                signaturePlausible, checksumMatches, overallStatus, details);
    }

    private boolean checkSignature(ArtifactManifestEntry entry, Path file, List<String> details) {
        try {
            byte[] prefix = readPrefix(file, 4096);
            String textPrefix = new String(prefix, StandardCharsets.UTF_8);
            boolean plausible = switch (entry.artifactType()) {
                case "memory" -> "native".equals(entry.mode())
                        ? textPrefix.startsWith("JAVA PROFILE")
                        : textPrefix.contains("SYNTHETIC");
                case "execution_state" -> "native".equals(entry.mode())
                        ? textPrefix.contains("IFE Forensic Simulator")
                        : textPrefix.contains("SYNTHETIC");
                case "logs" -> "native".equals(entry.mode())
                        ? textPrefix.contains("event_id")
                        : textPrefix.contains("synthetic") || textPrefix.contains("SYNTHETIC");
                default -> false;
            };
            details.add(plausible ? "signature check passed for " + entry.artifactType() + "/" + entry.mode()
                    : "signature check failed for " + entry.artifactType() + "/" + entry.mode());
            return plausible;
        } catch (IOException e) {
            details.add("failed to read file prefix for signature check: " + e.getMessage());
            return false;
        }
    }

    private byte[] readPrefix(Path file, int maxBytes) throws IOException {
        long size = Files.size(file);
        int toRead = (int) Math.min(size, maxBytes);
        byte[] buffer = new byte[toRead];
        try (var in = Files.newInputStream(file)) {
            int read = in.read(buffer);
            if (read < toRead) {
                byte[] trimmed = new byte[Math.max(read, 0)];
                System.arraycopy(buffer, 0, trimmed, 0, trimmed.length);
                return trimmed;
            }
        }
        return buffer;
    }
}
