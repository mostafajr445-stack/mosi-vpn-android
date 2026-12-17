package com.mosi.vpn

/** JNI bridge to the embedded tunnel entry (librakhsh_jni.so). */
object NativeBridge {
    init {
        System.loadLibrary("rakhsh_jni")
    }

    /** Returns 0 when the entry runtime was started, negative on failure. */
    external fun nativeStart(configPath: String): Int

    /** Shuts the embedded entry runtime down. */
    external fun nativeStop(): Int
}
