package com.ife.simulator.infrastructure.diagnostics;

import com.ife.simulator.common.RunDirectoryManager;
import com.ife.simulator.correlation.CorrelationContext;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MonitorInfo;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Captures a real JVM thread dump (.jstack, plain text) via {@code ThreadMXBean}. This is an
 * "as-captured" native artifact per the execution-state strategy documented in the master
 * prompt (section 4.6): its size reflects however many threads/locks exist at capture time
 * and is never targeted to a requested byte count.
 */
@Component
public class ThreadDumpCollector {

    private final RunDirectoryManager runDirectoryManager;

    public ThreadDumpCollector(RunDirectoryManager runDirectoryManager) {
        this.runDirectoryManager = runDirectoryManager;
    }

    public NativeCaptureResult capture(CorrelationContext ctx) {
        Path dir = runDirectoryManager.nativeDir(ctx.runId(), "execution_state");
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to create native execution-state artifact directory", e);
        }
        Path file = dir.resolve(ctx.runId() + "-thread-dump.jstack");

        ThreadMXBean threadMXBean = ManagementFactory.getThreadMXBean();
        ThreadInfo[] threadInfos = threadMXBean.dumpAllThreads(true, true);
        long[] deadlockedIds = threadMXBean.findDeadlockedThreads();
        Set<Long> deadlockedSet = new HashSet<>();
        if (deadlockedIds != null) {
            for (long id : deadlockedIds) {
                deadlockedSet.add(id);
            }
        }

        StringBuilder out = new StringBuilder();
        out.append("IFE Forensic Simulator - native JVM thread dump (as-captured)\n");
        out.append("run_id: ").append(ctx.runId()).append("\n");
        out.append("scenario_id: ").append(ctx.scenarioId()).append("\n");
        out.append("correlation_id: ").append(ctx.correlationId()).append("\n");
        out.append("capture_timestamp: ").append(Instant.now()).append("\n");
        out.append("process_id: ").append(ctx.processId()).append("\n");
        out.append("thread_count: ").append(threadInfos.length).append("\n\n");

        if (!deadlockedSet.isEmpty()) {
            out.append("Found one Java-level deadlock:\n");
            out.append("=============================\n");
            for (ThreadInfo info : threadInfos) {
                if (deadlockedSet.contains(info.getThreadId())) {
                    out.append(formatDeadlockParticipant(info));
                }
            }
            out.append("\n");
        }

        for (ThreadInfo info : threadInfos) {
            out.append(formatThread(info));
        }

        try {
            Files.writeString(file, out.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write thread dump file: " + file, e);
        }

        long actualBytes;
        try {
            actualBytes = Files.size(file);
        } catch (IOException e) {
            throw new IllegalStateException("Thread dump file missing after capture: " + file, e);
        }

        return new NativeCaptureResult(file, -1, actualBytes, 0.0, "VALID",
                "java.lang.management.ThreadMXBean.dumpAllThreads(lockedMonitors=true, lockedSynchronizers=true)");
    }

    private String formatDeadlockParticipant(ThreadInfo info) {
        return "\"" + info.getThreadName() + "\" is waiting to lock " + describeLock(info)
                + " which is held by \"" + info.getLockOwnerName() + "\"\n";
    }

    private String describeLock(ThreadInfo info) {
        return info.getLockInfo() == null ? "<unknown>" : "<" + info.getLockInfo().getClassName() + ">";
    }

    private String formatThread(ThreadInfo info) {
        StringBuilder sb = new StringBuilder();
        sb.append("\"").append(info.getThreadName()).append("\" #").append(info.getThreadId())
                .append(" ").append(info.getThreadState());
        if (info.getLockName() != null) {
            sb.append(" on ").append(info.getLockName());
            if (info.getLockOwnerName() != null) {
                sb.append(" owned by \"").append(info.getLockOwnerName()).append("\" #").append(info.getLockOwnerId());
            }
        }
        sb.append("\n");
        StackTraceElement[] stack = info.getStackTrace();
        for (StackTraceElement element : stack) {
            sb.append("\tat ").append(element).append("\n");
        }
        for (MonitorInfo monitorInfo : info.getLockedMonitors()) {
            sb.append("\t- locked ").append("<").append(monitorInfo.getClassName()).append(">")
                    .append(" at ").append(monitorInfo.getLockedStackFrame()).append("\n");
        }
        if (info.getLockedSynchronizers().length > 0) {
            sb.append("\n\tLocked ownable synchronizers:\n");
            Arrays.stream(info.getLockedSynchronizers())
                    .forEach(s -> sb.append("\t- <").append(s.getClassName()).append(">\n"));
        }
        sb.append("\n");
        return sb.toString();
    }
}
