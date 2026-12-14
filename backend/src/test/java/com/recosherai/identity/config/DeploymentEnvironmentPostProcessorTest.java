package com.recosherai.identity.config;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.core.io.support.SpringFactoriesLoader;

class DeploymentEnvironmentPostProcessorTest {

    @Test
    void isRegisteredAsAnEnvironmentPostProcessor() {
        List<String> names = SpringFactoriesLoader.loadFactoryNames(
                EnvironmentPostProcessor.class,
                DeploymentEnvironmentPostProcessorTest.class.getClassLoader());

        assertTrue(names.contains(DeploymentEnvironmentPostProcessor.class.getName()),
                "spring.factories must register DeploymentEnvironmentPostProcessor under "
                        + "org.springframework.boot.EnvironmentPostProcessor");
    }
}
