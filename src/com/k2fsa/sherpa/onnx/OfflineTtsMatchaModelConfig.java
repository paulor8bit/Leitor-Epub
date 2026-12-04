package com.k2fsa.sherpa.onnx;

/** Plain-Java mirror of sherpa-onnx's Kotlin class: the native library reads these fields by name. */
public final class OfflineTtsMatchaModelConfig {
    public String acousticModel = "";
    public String vocoder = "";
    public String lexicon = "";
    public String tokens = "";
    public String dataDir = "";
    public String dictDir = "";
    public float noiseScale;
    public float lengthScale;
}
