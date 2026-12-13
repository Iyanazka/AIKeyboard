package com.aikeyboard.app;

/** Fungsi native llama.cpp (lihat app/src/main/cpp/llama_jni.cpp). */
public final class LlamaNative {
    private LlamaNative() {
    }

    public interface TokenCallback {
        /** @return false untuk berhenti. */
        boolean onToken(byte[] piece);
    }

    private static boolean loaded = false;
    private static Throwable loadError = null;

    public static synchronized boolean ensureLoaded() {
        if (loaded) return true;
        if (loadError != null) return false;
        try {
            System.loadLibrary("aikb_llama");
            loaded = true;
        } catch (Throwable t) {
            loadError = t;
        }
        return loaded;
    }

    public static String loadErrorMessage() {
        return loadError == null ? "" : String.valueOf(loadError.getMessage());
    }

    public static native void initBackend(String nativeLibDir);

    public static native int loadModel(String path, int nCtx, int nThreads);

    public static native void unload();

    public static native void stop();

    public static native int generate(String system, String user, int maxTokens, float temp, TokenCallback cb);
}
