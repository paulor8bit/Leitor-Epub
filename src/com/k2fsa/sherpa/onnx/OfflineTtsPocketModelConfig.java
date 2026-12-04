package com.k2fsa.sherpa.onnx;

/** Plain-Java mirror of sherpa-onnx's Kotlin class: the native library reads these fields by name. */
public final class OfflineTtsPocketModelConfig {
    public String lmFlow = "";
    public String lmMain = "";
    public String encoder = "";
    public String decoder = "";
    public String textConditioner = "";
    public String vocabJson = "";
    public String tokenScoresJson = "";
    public int voiceEmbeddingCacheCapacity;
}
