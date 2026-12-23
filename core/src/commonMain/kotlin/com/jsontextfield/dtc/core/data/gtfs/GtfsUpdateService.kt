package com.jsontextfield.dtc.core.data.gtfs

import co.touchlab.kermit.Logger
import com.jsontextfield.dtc.core.data.IPreferencesRepository
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlin.time.Clock

class GtfsUpdateService(
    private val storage: GtfsStorage,
    private val databaseManager: GtfsDatabaseManager,
    private val preferencesRepository: IPreferencesRepository,
    private val manifestUrl: String = DEFAULT_MANIFEST_URL,
    private val fetchManifest: suspend () -> GtfsManifest = { fetchRemoteManifest(manifestUrl) },
    private val nowEpochMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val autoCheckIntervalMs: Long = DEFAULT_AUTO_CHECK_INTERVAL_MS,
) {
    private val updateMutex = Mutex()

    private val _state = MutableStateFlow<GtfsUpdateState>(GtfsUpdateState.Idle)
    val state: StateFlow<GtfsUpdateState> = _state.asStateFlow()

    /**
     * Checks for an OTA GTFS database update if the last check is older than [autoCheckIntervalMs],
     * or immediately if no populated local database exists yet.
     */
    suspend fun checkForUpdatesIfDue(): GtfsUpdateResult {
        val hasPopulatedDb = databaseManager.hasPopulatedDatabase()
        if (hasPopulatedDb) {
            val lastCheckedMs = preferencesRepository.getGtfsLastCheckedMs().first()
            val elapsedMs = nowEpochMs() - lastCheckedMs
            if (elapsedMs in 0 until autoCheckIntervalMs) {
                return GtfsUpdateResult.Skipped
            }
        }
        return updateNow(force = !hasPopulatedDb)
    }

    /**
     * Fetches the remote manifest, downloads and verifies a newer GTFS database if available,
     * and live hot-swaps it into [GtfsDatabaseManager].
     */
    suspend fun updateNow(force: Boolean = false): GtfsUpdateResult = updateMutex.withLock {
        _state.value = GtfsUpdateState.Checking
        val manifest = try {
            fetchManifest()
        } catch (e: Exception) {
            Logger.withTag(TAG).w(e) { "Failed to fetch GTFS manifest from $manifestUrl" }
            val message = e.message ?: "Failed to check for schedule updates"
            _state.value = GtfsUpdateState.Error(message)
            return@withLock GtfsUpdateResult.Failed(message, e)
        }

        if (manifest.schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            Logger.withTag(TAG).w {
                "Remote GTFS schemaVersion=${manifest.schemaVersion} does not match supported=$SUPPORTED_SCHEMA_VERSION"
            }
            preferencesRepository.setGtfsLastCheckedMs(nowEpochMs())
            val message = "Update requires a newer version of the app"
            _state.value = GtfsUpdateState.Error(message)
            return@withLock GtfsUpdateResult.IncompatibleSchema(
                remoteSchemaVersion = manifest.schemaVersion,
                supportedSchemaVersion = SUPPORTED_SCHEMA_VERSION,
            )
        }

        val currentSha = preferencesRepository.getGtfsDbSha256().first()
        val currentVersion = preferencesRepository.getGtfsDbVersion().first()
        val currentFileName = preferencesRepository.getGtfsDbFileName().first()
        val hasActiveFile = currentFileName != null && storage.exists(currentFileName)

        if (!force && hasActiveFile && currentSha.equals(manifest.sha256, ignoreCase = true)) {
            preferencesRepository.setGtfsLastCheckedMs(nowEpochMs())
            _state.value = GtfsUpdateState.UpToDate(currentVersion ?: manifest.version)
            return@withLock GtfsUpdateResult.UpToDate(currentVersion ?: manifest.version)
        }

        val shortHash = manifest.sha256.lowercase().take(12).ifBlank { "latest" }
        val baseFinalName = "gtfs_$shortHash.db"
        val finalFileName = if (baseFinalName == currentFileName) {
            "gtfs_${shortHash}_${nowEpochMs()}.db"
        } else {
            baseFinalName
        }
        val tempFileName = "$finalFileName.tmp"

        _state.value = GtfsUpdateState.Downloading
        return@withLock try {
            val actualSha256 = storage.downloadAndDecompressGzip(
                url = manifest.url,
                destinationFileName = tempFileName,
            )

            if (!actualSha256.equals(manifest.sha256, ignoreCase = true)) {
                storage.deleteDatabaseFiles(tempFileName)
                val message = "Checksum mismatch for downloaded GTFS database"
                Logger.withTag(TAG).e {
                    "$message (expected=${manifest.sha256}, actual=$actualSha256)"
                }
                _state.value = GtfsUpdateState.Error(message)
                return@withLock GtfsUpdateResult.Failed(message)
            }

            if (!storage.renameFile(tempFileName, finalFileName)) {
                storage.deleteDatabaseFiles(tempFileName)
                val message = "Failed to stage downloaded GTFS database"
                _state.value = GtfsUpdateState.Error(message)
                return@withLock GtfsUpdateResult.Failed(message)
            }

            databaseManager.activateDatabase(
                fileName = finalFileName,
                version = manifest.version,
                sha256 = actualSha256,
            )

            preferencesRepository.setGtfsLastCheckedMs(nowEpochMs())
            Logger.withTag(TAG).i {
                "Activated GTFS database version=${manifest.version} file=$finalFileName"
            }
            _state.value = GtfsUpdateState.Updated(manifest.version)
            GtfsUpdateResult.Updated(manifest.version)
        } catch (e: Exception) {
            storage.deleteDatabaseFiles(tempFileName)
            Logger.withTag(TAG).e(e) { "Failed to update GTFS database" }
            val message = e.message ?: "Failed to update GTFS database"
            _state.value = GtfsUpdateState.Error(message)
            GtfsUpdateResult.Failed(message, e)
        }
    }

    companion object {
        private const val TAG = "GtfsUpdateService"
        const val SUPPORTED_SCHEMA_VERSION = 1
        const val DEFAULT_MANIFEST_URL =
            "https://github.com/JsonTextfield/DTC/releases/download/gtfs-v$SUPPORTED_SCHEMA_VERSION/manifest.json"
        const val DEFAULT_AUTO_CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000

        private val manifestJson = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        private val manifestClient: HttpClient by lazy {
            HttpClient {
                expectSuccess = true
                followRedirects = true
                install(HttpTimeout) {
                    connectTimeoutMillis = 10_000
                    requestTimeoutMillis = 15_000
                    socketTimeoutMillis = 15_000
                }
            }
        }

        private suspend fun fetchRemoteManifest(url: String): GtfsManifest {
            val body = manifestClient.get(url).bodyAsText()
            return manifestJson.decodeFromString(body)
        }
    }
}
