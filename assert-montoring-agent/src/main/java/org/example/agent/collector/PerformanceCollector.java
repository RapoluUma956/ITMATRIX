package org.example.agent.collector;

import org.example.agent.model.PerformanceInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PerformanceCollector {

    private static final Logger log = LoggerFactory.getLogger(PerformanceCollector.class);
    private static final long COMMAND_TIMEOUT_SECONDS = 15L;

    public PerformanceInfo collect() {

        log.debug("Starting performance collection...");

        PerformanceInfo performance =
                new PerformanceInfo();

        try {

            String processOutput = ProcessCommandRunner.runPowerShell(
                    "(Get-Process).Count",
                    COMMAND_TIMEOUT_SECONDS
            ).output();

            int processCount =
                    Integer.parseInt(
                            processOutput.trim()
                    );

            performance.setProcessCount(
                    processCount
            );

            // --------------------------------------------------------
            // THREAD COUNT
            // --------------------------------------------------------

            String threadOutput = ProcessCommandRunner.runPowerShell(
                    """
                    $total = 0

                    Get-Process | ForEach-Object {
                        try {
                            $total += $_.Threads.Count
                        }
                        catch {
                        }
                    }

                    Write-Output $total
                    """,
                    COMMAND_TIMEOUT_SECONDS
            ).output();

            int threadCount =
                    Integer.parseInt(
                            threadOutput.trim()
                    );

            performance.setThreadCount(
                    threadCount
            );

        } catch (Exception e) {
            log.error("Performance collection failed", e);
        }

        log.info("Performance metrics collected: processCount={}, threadCount={}",
                performance.getProcessCount(), performance.getThreadCount());

        return performance;
    }
}