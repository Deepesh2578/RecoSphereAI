package com.recosherai.common.api;

import java.time.Instant;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/system")
public class SystemController {

    @GetMapping("/info")
    public SystemInfo info() {
        return new SystemInfo(
                "RecoSphereAI",
                "0.1.0-SNAPSHOT",
                "phase-8-hybrid",
                System.getProperty("java.version"),
                System.getProperty("java.vendor"),
                Instant.now());
    }
}
