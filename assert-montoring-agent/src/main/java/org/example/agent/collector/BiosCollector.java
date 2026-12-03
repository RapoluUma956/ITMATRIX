package org.example.agent.collector;

import org.example.agent.model.BiosInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDate;

public class BiosCollector {

    private static final Logger log = LoggerFactory.getLogger(BiosCollector.class);

    public BiosCollector() {
    }

    public BiosInfo collect() {

        BiosInfo biosInfo =
                new BiosInfo();

        // ==================================================
        // WINDOWS BIOS INFORMATION
        // ==================================================

        try {

            String result = ProcessCommandRunner.runPowerShell(
                    "$bios = Get-CimInstance Win32_BIOS | " +
                            "Select-Object -First 1; " +

                            "[PSCustomObject]@{" +
                            "Manufacturer=$bios.Manufacturer;" +
                            "Version=$bios.SMBIOSBIOSVersion;" +
                            "ReleaseDate=$bios.ReleaseDate.ToString('yyyy-MM-dd')" +
                            "} | ConvertTo-Json -Compress",
                    15L
            ).output().trim();

            if (!result.isEmpty()) {

                // ==================================================
                // MANUFACTURER
                // ==================================================

                String manufacturer =
                        extractStringValue(
                                result,
                                "Manufacturer"
                        );

                if (manufacturer != null
                        && !manufacturer.isBlank()) {

                    biosInfo.setManufacturer(
                            manufacturer
                    );
                }

                // ==================================================
                // BIOS VERSION
                // ==================================================

                String version =
                        extractStringValue(
                                result,
                                "Version"
                        );

                if (version != null
                        && !version.isBlank()) {

                    biosInfo.setVersion(
                            version
                    );
                }

                // ==================================================
                // RELEASE DATE
                // ==================================================

                String releaseDate =
                        extractStringValue(
                                result,
                                "ReleaseDate"
                        );

                if (releaseDate != null
                        && !releaseDate.isBlank()) {

                    try {

                        biosInfo.setReleaseDate(
                                LocalDate.parse(
                                        releaseDate
                                )
                        );

                    } catch (Exception e) {
                        log.warn("Unable to parse BIOS release date '{}': {}", releaseDate, e.getMessage());
                    }
                }
            }

        } catch (Exception e) {
            log.warn("Unable to collect BIOS information: {}", e.getMessage());
        }

        // ==================================================
        // FALLBACK VALUES
        // ==================================================

        if (biosInfo.getManufacturer() == null) {

            biosInfo.setManufacturer(
                    "UNKNOWN"
            );
        }

        if (biosInfo.getVersion() == null) {

            biosInfo.setVersion(
                    "UNKNOWN"
            );
        }

        return biosInfo;
    }

    // ==================================================
    // EXTRACT STRING FROM JSON
    // ==================================================

    private String extractStringValue(
            String json,
            String propertyName) {

        try {

            String search =
                    "\"" + propertyName + "\"";

            int propertyIndex =
                    json.indexOf(search);

            if (propertyIndex < 0) {
                return null;
            }

            int colonIndex =
                    json.indexOf(
                            ":",
                            propertyIndex
                    );

            if (colonIndex < 0) {
                return null;
            }

            int firstQuote =
                    json.indexOf(
                            "\"",
                            colonIndex + 1
                    );

            if (firstQuote < 0) {
                return null;
            }

            int secondQuote =
                    json.indexOf(
                            "\"",
                            firstQuote + 1
                    );

            if (secondQuote < 0) {
                return null;
            }

            return json.substring(
                    firstQuote + 1,
                    secondQuote
            );

        } catch (Exception e) {

            return null;
        }
    }
}