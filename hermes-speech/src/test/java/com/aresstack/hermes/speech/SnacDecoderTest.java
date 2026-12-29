package com.aresstack.hermes.speech;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class SnacDecoderTest {
    /**
     * Not SNAC itself (its decoder is fetched on the user's machine), but a model with the same three inputs
     * that hands the codes back as samples: it shows that the layers reach the model in their order and that
     * the samples come back.
     */
    @Test
    void theThreeLayersReachTheModelInTheirOrderAndSamplesComeBack() throws Exception {
        Path model = Path.of(SnacDecoderTest.class.getResource("codes-as-samples.onnx").toURI());
        try (SnacDecoder decoder = new SnacDecoder(model)) {
            float[] samples = decoder.decode(OrpheusCodes.layers(new int[]{10, 11, 12, 13, 14, 15, 16}));

            assertArrayEquals(new float[]{10, 11, 14, 12, 13, 15, 16}, samples);
        }
    }
}
