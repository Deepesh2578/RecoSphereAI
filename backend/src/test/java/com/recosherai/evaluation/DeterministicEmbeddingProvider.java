package com.recosherai.evaluation;

import java.util.ArrayList;
import java.util.List;

import com.recosherai.embedding.provider.EmbeddingModelDescriptor;
import com.recosherai.embedding.provider.EmbeddingProvider;

/**
 * Deterministic provider used only by evaluation tests. Text preferences are
 * not exercised; the vector exists so the service contract is satisfied without
 * calling Ollama.
 */
public final class DeterministicEmbeddingProvider implements EmbeddingProvider {

    private final String model;
    private final String version;
    private final int dimensions;
    private final float[] vector;

    public DeterministicEmbeddingProvider(String model, String version, int dimensions) {
        this.model = model;
        this.version = version;
        this.dimensions = dimensions;
        this.vector = new float[dimensions];
        if (dimensions > 0) {
            this.vector[dimensions - 1] = 1f;
        }
    }

    @Override
    public List<float[]> embedBatch(List<String> inputs) {
        List<float[]> output = new ArrayList<>(inputs.size());
        for (int index = 0; index < inputs.size(); index++) {
            output.add(embed(inputs.get(index)));
        }
        return output;
    }

    @Override
    public float[] embed(String input) {
        return vector.clone();
    }

    @Override
    public EmbeddingModelDescriptor descriptor() {
        return new EmbeddingModelDescriptor(
                model, version, model + ":" + version, dimensions, 16, 6000);
    }
}
