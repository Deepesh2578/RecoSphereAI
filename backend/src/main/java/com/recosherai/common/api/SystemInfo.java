package com.recosherai.common.api;

import java.time.Instant;

public record SystemInfo(
        String application,
        String version,
        String phase,
        String javaVersion,
        String javaVendor,
        Instant generatedAt) {
}
