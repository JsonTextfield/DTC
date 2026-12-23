package com.jsontextfield.dtc.core.data.gtfs

import app.cash.sqldelight.db.SqlDriver
import co.touchlab.kermit.Logger
import com.jsontextfield.dtc.core.data.IPreferencesRepository
import com.jsontextfield.dtc.core.db.GtfsDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Manages the active SQLDelight [GtfsDatabase] instance and supports live, atomic hot-swapping
 * to newly downloaded versioned GTFS database files without restarting the app.
 */
class GtfsDatabaseManager(
    private val storage: GtfsStorage,
    private val preferencesRepository: IPreferencesRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val validateDatabase: (GtfsDatabase) -> Boolean = { db ->
        db.stopQueries.countStops().executeAsOne() > 0L
    },
) {
    private val mutex = Mutex()
    private var currentFileName: String? = null
    private var currentDriver: SqlDriver? = null
    private var currentDatabase: GtfsDatabase? = null

    private val _databaseEpoch = MutableStateFlow(0)

    /**
     * Incremented every time a new GTFS database file is activated.
     * Repositories with in-memory caches should observe or compare this value to invalidate caches.
     */
    val databaseEpoch: StateFlow<Int> = _databaseEpoch.asStateFlow()

    suspend fun <T> withDatabase(block: (GtfsDatabase) -> T): T = withContext(ioDispatcher) {
        mutex.withLock {
            val db = getOrOpenLocked()
            block(db)
        }
    }

    /**
     * Returns true if the currently active database contains stop records.
     */
    suspend fun hasPopulatedDatabase(): Boolean = withContext(ioDispatcher) {
        mutex.withLock {
            try {
                val db = getOrOpenLocked()
                validateDatabase(db)
            } catch (e: Exception) {
                Logger.withTag(TAG).w(e) { "Failed to check whether GTFS database is populated" }
                false
            }
        }
    }

    /**
     * Validates [fileName] as a readable, populated GTFS SQLite database, swaps it in as the
     * active database, persists metadata, increments [databaseEpoch], and cleans up old files.
     */
    suspend fun activateDatabase(
        fileName: String,
        version: String,
        sha256: String,
    ) = withContext(ioDispatcher) {
        mutex.withLock {
            val candidateDriver = storage.createDriver(fileName)
            val candidateDb = GtfsDatabase(candidateDriver)
            val isValid = try {
                validateDatabase(candidateDb)
            } catch (e: Exception) {
                Logger.withTag(TAG).e(e) { "Validation query failed for $fileName" }
                false
            }

            if (!isValid) {
                runCatching { candidateDriver.close() }
                storage.deleteDatabaseFiles(fileName)
                throw IllegalStateException("Downloaded GTFS database ($fileName) failed validation")
            }

            val previousDriver = currentDriver
            currentDriver = candidateDriver
            currentDatabase = candidateDb
            currentFileName = fileName

            if (previousDriver != null) {
                runCatching { previousDriver.close() }
                    .onFailure { Logger.withTag(TAG).w(it) { "Failed to close previous SQLite driver" } }
            }

            preferencesRepository.setGtfsDbFileName(fileName)
            preferencesRepository.setGtfsDbVersion(version)
            preferencesRepository.setGtfsDbSha256(sha256)

            _databaseEpoch.value += 1

            cleanupStaleFilesLocked(activeFileName = fileName)
        }
    }

    private suspend fun getOrOpenLocked(): GtfsDatabase {
        currentDatabase?.let { return it }

        val savedFileName = preferencesRepository.getGtfsDbFileName().first()
        val targetFileName = if (!savedFileName.isNullOrBlank() && storage.exists(savedFileName)) {
            savedFileName
        } else {
            storage.seedBundledDatabaseIfNeeded(DEFAULT_GTFS_DB_NAME)
            DEFAULT_GTFS_DB_NAME
        }

        val driver = storage.createDriver(targetFileName)
        val database = GtfsDatabase(driver)
        currentFileName = targetFileName
        currentDriver = driver
        currentDatabase = database
        return database
    }

    private fun cleanupStaleFilesLocked(activeFileName: String) {
        val allFiles = storage.listDatabaseFiles()
        for (file in allFiles) {
            if (file != activeFileName) {
                storage.deleteDatabaseFiles(file)
            }
        }
    }

    companion object {
        private const val TAG = "GtfsDatabaseManager"
    }
}
