package com.sushil.gcamclone

/**
 * Optional loader for a separately licensed native processing bridge.
 * GCam's private shared objects are not drop-in: their JNI entry points,
 * dependencies, ABI and runtime assumptions must match.
 */
object OptionalNativeProcessor {
    val isAvailable: Boolean = try {
        System.loadLibrary("gcam_processing_bridge")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    } catch (_: SecurityException) {
        false
    }
}
