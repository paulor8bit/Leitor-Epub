package com.k2fsa.sherpa.onnx;

/** Plain-Java mirror of sherpa-onnx's Kotlin class: the native library reads these fields by name. */
public final class OfflineTtsZipVoiceModelConfig {
    public String tokens = "";
    public String encoder = "";
    public String decoder = "";
    public String vocoder = "";
    public String dataDir = "";
    public String lexicon = "";
    public float featScale;
    public float tShift;
    public float targetRms;
    public float guidanceScale;
}
