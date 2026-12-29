package com.aresstack.hermes.speech;

import ai.onnxruntime.NodeInfo;
import ai.onnxruntime.OnnxJavaType;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;

import java.io.IOException;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turns Orpheus' sound codes into samples: the decoder of SNAC (24 kHz) as an ONNX model, computed by ONNX
 * Runtime on the processor. It is small and many times faster than speech, so it needs no graphics card and no
 * Python.
 */
final class SnacDecoder implements AutoCloseable {
    private final OrtEnvironment environment = OrtEnvironment.getEnvironment();
    private final OrtSession session;

    SnacDecoder(Path model) throws IOException {
        try {
            session = environment.createSession(model.toString(), new OrtSession.SessionOptions());
            if (session.getInputInfo().size() != 3) {
                throw new IOException("Der Ton-Decoder erwartet " + session.getInputInfo().size()
                        + " Eingaben statt drei: " + session.getInputInfo().keySet());
            }
        } catch (OrtException unusable) {
            throw new IOException("Der Ton-Decoder lässt sich nicht laden: " + unusable.getMessage(), unusable);
        }
    }

    /** @param layers coarse, middle and fine codes, as {@link OrpheusCodes#layers} gives them */
    synchronized float[] decode(long[][] layers) throws IOException {
        Map<String, OnnxTensor> inputs = new LinkedHashMap<>();
        try {
            int layer = 0;
            // The model names its inputs in the order of the layers.
            for (Map.Entry<String, NodeInfo> input : session.getInputInfo().entrySet()) {
                long[] codes = layers[layer++];
                long[] shape = {1, codes.length};
                boolean narrow = input.getValue().getInfo() instanceof TensorInfo tensor
                        && tensor.type == OnnxJavaType.INT32;
                if (narrow) {
                    int[] small = new int[codes.length];
                    for (int i = 0; i < codes.length; i++) small[i] = (int) codes[i];
                    inputs.put(input.getKey(), OnnxTensor.createTensor(environment, IntBuffer.wrap(small), shape));
                } else {
                    inputs.put(input.getKey(), OnnxTensor.createTensor(environment, LongBuffer.wrap(codes), shape));
                }
            }
            try (OrtSession.Result result = session.run(inputs)) {
                OnnxTensor sound = (OnnxTensor) result.get(0);
                float[] samples = new float[sound.getFloatBuffer().remaining()];
                sound.getFloatBuffer().get(samples);
                return samples;
            }
        } catch (OrtException failed) {
            throw new IOException("Der Ton-Decoder ist gescheitert: " + failed.getMessage(), failed);
        } finally {
            for (OnnxTensor tensor : inputs.values()) tensor.close();
        }
    }

    @Override
    public synchronized void close() {
        try {
            session.close();
        } catch (OrtException ignored) {
            // nothing left to do with a session that does not close
        }
    }
}
