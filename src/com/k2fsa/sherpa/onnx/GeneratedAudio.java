package com.k2fsa.sherpa.onnx;

/** Plain-Java mirror of sherpa-onnx's Kotlin class: the native library reads these fields by name. */
public final class GeneratedAudio {
    public final float[] samples;
    public final int sampleRate;

    public GeneratedAudio(float[] samples, int sampleRate) {
        this.samples = samples;
        this.sampleRate = sampleRate;
    }
}
