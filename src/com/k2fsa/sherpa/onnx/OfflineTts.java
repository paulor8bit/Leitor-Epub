package com.k2fsa.sherpa.onnx;

/** Plain-Java mirror of sherpa-onnx's Kotlin class: the native library reads these fields by name. */
public final class OfflineTts {
    static {
        System.loadLibrary("sherpa-onnx-jni");
    }

    private long ptr;

    public OfflineTts(OfflineTtsConfig config) {
        ptr = newFromFile(config);
        if (ptr == 0) throw new IllegalStateException("could not load the voice model");
    }

    public int sampleRate() {
        return getSampleRate(ptr);
    }

    /** sid = speaker id (0 for single-voice models), speed 1.0 = normal. */
    public GeneratedAudio generate(String text, int sid, float speed) {
        return generateImpl(ptr, text, sid, speed);
    }

    public synchronized void release() {
        if (ptr != 0) delete(ptr);
        ptr = 0;
    }

    private native long newFromFile(OfflineTtsConfig config);

    private native void delete(long ptr);

    private native int getSampleRate(long ptr);

    private native GeneratedAudio generateImpl(long ptr, String text, int sid, float speed);
}
