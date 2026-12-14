package com.recosherai.evaluation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Writes deterministic evaluation artifacts outside the build directory. The
 * default is the approved project-local cache on E:.
 */
public final class EvaluationArtifacts {

    private EvaluationArtifacts() {
    }

    public static Path outputDirectory() {
        String configured = System.getenv("PHASE9_EVAL_OUTPUT");
        Path directory = configured == null || configured.isBlank()
                ? Path.of("E:\\RecoSphereAI\\.cache\\phase9")
                : Path.of(configured);
        try {
            Files.createDirectories(directory);
        } catch (IOException exception) {
            throw new UncheckedIOException(
                    "Could not create evaluation output directory " + directory, exception);
        }
        return directory;
    }

    public static Path write(String filename, String header, List<String> rows) {
        Path directory = outputDirectory();
        Path target = directory.resolve(filename);
        StringBuilder content = new StringBuilder(header).append('\n');
        for (String row : rows) {
            content.append(row).append('\n');
        }
        try {
            Files.writeString(target, content.toString(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException(
                    "Could not write evaluation artifact " + target, exception);
        }
        return target;
    }
}
