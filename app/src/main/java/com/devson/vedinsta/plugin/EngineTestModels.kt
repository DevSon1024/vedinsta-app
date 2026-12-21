package com.devson.vedinsta.plugin

/**
 * Single check result in the Engine Testing Lab's automated self-test suite.
 */
data class SelfTestCheckResult(
    val name: String,
    val passed: Boolean,
    val detail: String,
    val latencyMs: Long
)

/**
 * Result of a live dry-run URL extraction test (no file download, no Room DB write).
 */
data class DryRunExtractResult(
    val url: String,
    val detectedPlatform: String,
    val engineUsed: String,
    val extractionTimeMs: Long,
    val success: Boolean,
    val mediaSummary: String? = null,
    val author: String? = null,
    val errorMessage: String? = null
)
