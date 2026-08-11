package com.ife.simulator.infrastructure.diagnostics;

import com.ife.simulator.common.RunDirectoryManager;
import com.ife.simulator.configuration.SimulatorLimitsProperties;
import com.ife.simulator.correlation.CorrelationContext;
import com.sun.management.HotSpotDiagnosticMXBean;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Captures a real JVM heap dump (.hprof) via {@code HotSpotDiagnosticMXBean.dumpHeap}, the
 * only artifact type for which this simulator attempts real size calibration (section 16.2
 * of the master prompt). Heap-dump byte size is not a deterministic function of live heap
 * usage, so the result is honestly reported as {@code VALID} (within tolerance) or
 * {@code PARTIAL_SIZE_MATCH} (outside tolerance) - never corrupted or padded to force an
 * exact size.
 */
@Component
public class HeapDumpCollector {

    private static final int CALIBRATION_CHUNK_BYTES = 8 * 1024 * 1024;
    private static final long CALIBRATION_TIMEOUT_MS = 60_000;

    private final RunDirectoryManager runDirectoryManager;
    private final SimulatorLimitsProperties limits;

    public HeapDumpCollector(RunDirectoryManager runDirectoryManager, SimulatorLimitsProperties limits) {
        this.runDirectoryManager = runDirectoryManager;
        this.limits = limits;
    }

    public NativeCaptureResult capture(CorrelationContext ctx, long targetBytes, double tolerancePercent) {
        Path dir = runDirectoryManager.nativeDir(ctx.runId(), "memory");
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to create native memory artifact directory", e);
        }
        Path file = dir.resolve(ctx.runId() + "-heap.hprof");

        List<HeapCalibrationChunk> calibrationPadding = new ArrayList<>();
        MemoryMXBean memoryMXBean = ManagementFactory.getMemoryMXBean();
        long baselineUsed = memoryMXBean.getHeapMemoryUsage().getUsed();
        long allocationCeiling = Math.min(limits.maxProcessMemoryBytes(), baselineUsed + (targetBytes * 2));
        long calibrationStart = System.currentTimeMillis();

        try {
            while (memoryMXBean.getHeapMemoryUsage().getUsed() < targetBytes
                    && memoryMXBean.getHeapMemoryUsage().getUsed() < allocationCeiling
                    && System.currentTimeMillis() - calibrationStart < CALIBRATION_TIMEOUT_MS) {
                calibrationPadding.add(new HeapCalibrationChunk(CALIBRATION_CHUNK_BYTES));
            }
        } catch (OutOfMemoryError oom) {
            // Preserve whatever was allocated; capture proceeds with actual achieved size.
        }

        System.gc();
        try {
            Thread.sleep(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        String captureMethod = "com.sun.management.HotSpotDiagnosticMXBean.dumpHeap(path, live=true)";
        try {
            Files.deleteIfExists(file);
            HotSpotDiagnosticMXBean diagnosticMXBean = ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
            diagnosticMXBean.dumpHeap(file.toString(), true);
        } catch (IOException e) {
            throw new IllegalStateException("Heap dump capture failed for run " + ctx.runId(), e);
        } finally {
            calibrationPadding.clear();
        }

        long actualBytes;
        try {
            actualBytes = Files.size(file);
        } catch (IOException e) {
            throw new IllegalStateException("Heap dump file missing after capture: " + file, e);
        }

        double deviationPercent = targetBytes == 0 ? 0.0 : ((double) (actualBytes - targetBytes) / targetBytes) * 100.0;
        String status = Math.abs(deviationPercent) <= tolerancePercent ? "VALID" : "PARTIAL_SIZE_MATCH";

        return new NativeCaptureResult(file, targetBytes, actualBytes, deviationPercent, status, captureMethod);
    }
}
