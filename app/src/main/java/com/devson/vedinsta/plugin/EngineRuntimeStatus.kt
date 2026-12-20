package com.devson.vedinsta.plugin

/**
 * Live runtime status of the dynamic `.dex` extractor engine and C++17 native engine.
 */
data class EngineRuntimeStatus(
    val installedVersionOnDisk: Int = 0,
    val installedVersionName: String = "",
    val activeLoadedVersionInMemory: Int = 0,
    val isDynamicActive: Boolean = false,
    val classLoaderName: String = "PathClassLoader (Bundled)",
    val needsRestart: Boolean = false,
    val lastLoadError: String? = null,
    val nativeEngineActive: Boolean = false
)
