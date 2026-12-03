package org.example.agent.collector;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs external OS commands and PowerShell scripts with a bounded timeout so a
 * stalled child process cannot freeze the monitoring loop indefinitely.
 */
public final class ProcessCommandRunner {

    private static final Logger log = LoggerFactory.getLogger(ProcessCommandRunner.class);

    private ProcessCommandRunner() {
    }

    public record CommandResult(int exitCode, String output) {
    }

    public static CommandResult runPowerShell(String script, long timeoutSeconds) throws Exception {
        List<String> command = List.of(
                "powershell.exe",
                "-NoProfile",
                "-NonInteractive",
                "-ExecutionPolicy",
                "Bypass",
                "-Command",
                script
        );
        return run(command, timeoutSeconds);
    }

    public static CommandResult run(List<String> command, long timeoutSeconds) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);

        Process process = builder.start();
        closeQuietly(process);

        StringBuilder output = new StringBuilder();
        AtomicReference<Throwable> readError = new AtomicReference<>();

        Thread readerThread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append(System.lineSeparator());
                }
            } catch (Throwable t) {
                readError.set(t);
            }
        }, "collector-cmd-reader");
        readerThread.setDaemon(true);
        readerThread.start();

        boolean finished;
        try {
            finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
        } catch (InterruptedException ie) {
            destroyProcessTree(process);
            Thread.currentThread().interrupt();
            throw ie;
        }

        if (!finished) {
            String cmdPreview = summarizeCommand(command);
            log.warn("Command timed out after {}s and will be terminated: {}", timeoutSeconds, cmdPreview);
            destroyProcessTree(process);
            readerThread.join(1000L);
            throw new TimeoutException("Command timed out after " + timeoutSeconds + "s: " + cmdPreview);
        }

        readerThread.join(2000L);
        Throwable streamFailure = readError.get();
        if (streamFailure instanceof IOException io && process.exitValue() != 0) {
            log.debug("Output stream read warning for command {}: {}", summarizeCommand(command), io.getMessage());
        }

        return new CommandResult(process.exitValue(), output.toString());
    }

    private static void closeQuietly(Process process) {
        try {
            process.getOutputStream().close();
        } catch (IOException ignored) {
        }
    }

    private static void destroyProcessTree(Process process) {
        try {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
        } catch (Exception ignored) {
        }
        try {
            process.destroyForcibly();
        } catch (Exception ignored) {
        }
    }

    private static String summarizeCommand(List<String> command) {
        List<String> preview = new ArrayList<>();
        for (int i = 0; i < Math.min(command.size(), 4); i++) {
            String arg = command.get(i);
            preview.add(arg.length() > 80 ? arg.substring(0, 77) + "..." : arg);
        }
        return String.join(" ", preview);
    }
}
