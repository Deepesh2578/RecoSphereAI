package com.recosherai.common.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SystemControllerTest {

    private final SystemController controller = new SystemController();

    @Test
    void infoReportsApplicationMetadata() {
        SystemInfo info = controller.info();

        assertThat(info.application()).isEqualTo("RecoSphereAI");
        assertThat(info.version()).isEqualTo("0.1.0-SNAPSHOT");
        assertThat(info.phase()).isEqualTo("phase-8-hybrid");
        assertThat(info.javaVersion()).isNotBlank();
        assertThat(info.generatedAt()).isNotNull();
    }
}
