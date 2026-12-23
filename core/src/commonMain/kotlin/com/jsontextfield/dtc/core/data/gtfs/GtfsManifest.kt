package com.jsontextfield.dtc.core.data.gtfs

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Serializable
data class GtfsManifest(
    val version: String,
    val schemaVersion: Int,
    val sha256: String,
    val url: String,
    val compressedSizeBytes: Long? = null,
    val uncompressedSizeBytes: Long? = null,
)

@Immutable
sealed interface GtfsUpdateState {
    data object Idle : GtfsUpdateState
    data object Checking : GtfsUpdateState
    data object Downloading : GtfsUpdateState
    data class UpToDate(val version: String?) : GtfsUpdateState
    data class Updated(val version: String) : GtfsUpdateState
    data class Error(val message: String) : GtfsUpdateState
}

sealed interface GtfsUpdateResult {
    data object Skipped : GtfsUpdateResult
    data class UpToDate(val version: String?) : GtfsUpdateResult
    data class Updated(val version: String) : GtfsUpdateResult
    data class IncompatibleSchema(
        val remoteSchemaVersion: Int,
        val supportedSchemaVersion: Int,
    ) : GtfsUpdateResult
    data class Failed(
        val reason: String,
        val cause: Throwable? = null,
    ) : GtfsUpdateResult
}
