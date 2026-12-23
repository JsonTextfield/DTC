package com.jsontextfield.dtc.core.data.gtfs

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import com.jsontextfield.dtc.core.data.fake.FakePreferencesRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class GtfsUpdateServiceTest {

    private class FakeSqlDriver(val fileName: String) : SqlDriver {
        var closed: Boolean = false
        override fun close() {
            closed = true
        }
        override fun currentTransaction() = null
        override fun execute(
            identifier: Int?,
            sql: String,
            parameters: Int,
            binders: (SqlPreparedStatement.() -> Unit)?,
        ): QueryResult<Long> = QueryResult.Value(0L)
        override fun <R> executeQuery(
            identifier: Int?,
            sql: String,
            mapper: (SqlCursor) -> QueryResult<R>,
            parameters: Int,
            binders: (SqlPreparedStatement.() -> Unit)?,
        ): QueryResult<R> = throw UnsupportedOperationException("Not used in unit test")
        override fun newTransaction() = throw UnsupportedOperationException("Not used in unit test")
        override fun addListener(vararg queryKeys: String, listener: app.cash.sqldelight.Query.Listener) {}
        override fun removeListener(vararg queryKeys: String, listener: app.cash.sqldelight.Query.Listener) {}
        override fun notifyListeners(vararg queryKeys: String) {}
    }

    private class FakeGtfsStorage(
        initialFiles: Set<String> = setOf(DEFAULT_GTFS_DB_NAME),
        var nextDownloadSha256: String = "abcdef1234567890",
    ) : GtfsStorage {
        val files = initialFiles.toMutableSet()
        val createdDrivers = mutableListOf<FakeSqlDriver>()
        var downloadCalls = 0

        override fun exists(fileName: String): Boolean = fileName in files

        override fun deleteDatabaseFiles(fileName: String) {
            files.remove(fileName)
        }

        override fun renameFile(fromFileName: String, toFileName: String): Boolean {
            if (fromFileName !in files) return false
            files.remove(fromFileName)
            files.add(toFileName)
            return true
        }

        override fun listDatabaseFiles(): List<String> = files.toList()

        override fun seedBundledDatabaseIfNeeded(targetFileName: String): Boolean {
            return targetFileName in files
        }

        override fun createDriver(fileName: String): SqlDriver {
            val driver = FakeSqlDriver(fileName)
            createdDrivers.add(driver)
            return driver
        }

        override suspend fun downloadAndDecompressGzip(
            url: String,
            destinationFileName: String,
        ): String {
            downloadCalls += 1
            files.add(destinationFileName)
            return nextDownloadSha256
        }
    }

    @Test
    fun updatesDatabaseAndCleansUpOldFilesOnSuccess() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = FakePreferencesRepository()
        val storage = FakeGtfsStorage(
            initialFiles = setOf(DEFAULT_GTFS_DB_NAME),
            nextDownloadSha256 = "11223344556677889900aabbccddeeff",
        )
        val manager = GtfsDatabaseManager(
            storage = storage,
            preferencesRepository = prefs,
            ioDispatcher = dispatcher,
            validateDatabase = { true },
        )
        // Open initial bundled DB first
        manager.withDatabase { }
        val initialDriver = storage.createdDrivers.single()
        assertEquals(0, manager.databaseEpoch.value)

        val manifest = GtfsManifest(
            version = "2026-12-22",
            schemaVersion = GtfsUpdateService.SUPPORTED_SCHEMA_VERSION,
            sha256 = "11223344556677889900aabbccddeeff",
            url = "https://example.com/gtfs.db.gz",
        )
        val service = GtfsUpdateService(
            storage = storage,
            databaseManager = manager,
            preferencesRepository = prefs,
            fetchManifest = { manifest },
            nowEpochMs = { 10_000L },
        )

        val result = service.updateNow()
        assertIs<GtfsUpdateResult.Updated>(result)
        assertEquals("2026-12-22", result.version)
        assertEquals(1, manager.databaseEpoch.value)
        assertTrue(initialDriver.closed)
        assertEquals("gtfs_112233445566.db", prefs.getGtfsDbFileName().first())
        assertEquals("2026-12-22", prefs.getGtfsDbVersion().first())
        assertEquals("11223344556677889900aabbccddeeff", prefs.getGtfsDbSha256().first())
        assertEquals(10_000L, prefs.getGtfsLastCheckedMs().first())
        assertEquals(setOf("gtfs_112233445566.db"), storage.files)
    }

    @Test
    fun returnsUpToDateWithoutDownloadingWhenShaMatches() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = FakePreferencesRepository()
        prefs.setGtfsDbFileName("gtfs_aabbccddeeff.db")
        prefs.setGtfsDbVersion("2026-12-21")
        prefs.setGtfsDbSha256("aabbccddeeff0011")

        val storage = FakeGtfsStorage(initialFiles = setOf("gtfs_aabbccddeeff.db"))
        val manager = GtfsDatabaseManager(
            storage = storage,
            preferencesRepository = prefs,
            ioDispatcher = dispatcher,
            validateDatabase = { true },
        )
        val service = GtfsUpdateService(
            storage = storage,
            databaseManager = manager,
            preferencesRepository = prefs,
            fetchManifest = {
                GtfsManifest(
                    version = "2026-12-21",
                    schemaVersion = GtfsUpdateService.SUPPORTED_SCHEMA_VERSION,
                    sha256 = "aabbccddeeff0011",
                    url = "https://example.com/gtfs.db.gz",
                )
            },
            nowEpochMs = { 50_000L },
        )

        val result = service.updateNow()
        assertIs<GtfsUpdateResult.UpToDate>(result)
        assertEquals(0, storage.downloadCalls)
        assertEquals(0, manager.databaseEpoch.value)
    }

    @Test
    fun rejectsChecksumMismatchAndKeepsExistingDatabase() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = FakePreferencesRepository()
        val storage = FakeGtfsStorage(
            initialFiles = setOf(DEFAULT_GTFS_DB_NAME),
            nextDownloadSha256 = "corrupted_hash",
        )
        val manager = GtfsDatabaseManager(
            storage = storage,
            preferencesRepository = prefs,
            ioDispatcher = dispatcher,
            validateDatabase = { true },
        )
        val service = GtfsUpdateService(
            storage = storage,
            databaseManager = manager,
            preferencesRepository = prefs,
            fetchManifest = {
                GtfsManifest(
                    version = "2026-12-22",
                    schemaVersion = GtfsUpdateService.SUPPORTED_SCHEMA_VERSION,
                    sha256 = "expected_hash",
                    url = "https://example.com/gtfs.db.gz",
                )
            },
        )

        val result = service.updateNow()
        assertIs<GtfsUpdateResult.Failed>(result)
        assertEquals(0, manager.databaseEpoch.value)
        assertEquals(setOf(DEFAULT_GTFS_DB_NAME), storage.files)
    }

    @Test
    fun rejectsIncompatibleSchemaVersion() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = FakePreferencesRepository()
        val storage = FakeGtfsStorage()
        val manager = GtfsDatabaseManager(
            storage = storage,
            preferencesRepository = prefs,
            ioDispatcher = dispatcher,
            validateDatabase = { true },
        )
        val service = GtfsUpdateService(
            storage = storage,
            databaseManager = manager,
            preferencesRepository = prefs,
            fetchManifest = {
                GtfsManifest(
                    version = "2027-01-01",
                    schemaVersion = GtfsUpdateService.SUPPORTED_SCHEMA_VERSION + 1,
                    sha256 = "new_hash",
                    url = "https://example.com/gtfs.db.gz",
                )
            },
        )

        val result = service.updateNow()
        assertIs<GtfsUpdateResult.IncompatibleSchema>(result)
        assertEquals(0, storage.downloadCalls)
    }

    @Test
    fun skipsAutoCheckWithinThrottleWindowWhenDatabaseIsPopulated() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = FakePreferencesRepository()
        prefs.setGtfsLastCheckedMs(100_000L)
        val storage = FakeGtfsStorage()
        val manager = GtfsDatabaseManager(
            storage = storage,
            preferencesRepository = prefs,
            ioDispatcher = dispatcher,
            validateDatabase = { true },
        )
        var manifestFetched = false
        val service = GtfsUpdateService(
            storage = storage,
            databaseManager = manager,
            preferencesRepository = prefs,
            fetchManifest = {
                manifestFetched = true
                error("Should not be called")
            },
            nowEpochMs = { 100_000L + 60_000L },
            autoCheckIntervalMs = GtfsUpdateService.DEFAULT_AUTO_CHECK_INTERVAL_MS,
        )

        val result = service.checkForUpdatesIfDue()
        assertIs<GtfsUpdateResult.Skipped>(result)
        assertFalse(manifestFetched)
    }

    @Test
    fun rollsBackCandidateWhenDatabaseValidationFails() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = FakePreferencesRepository()
        val storage = FakeGtfsStorage(
            initialFiles = setOf(DEFAULT_GTFS_DB_NAME),
            nextDownloadSha256 = "deadbeefcafe0011",
        )
        var validCalls = 0
        val manager = GtfsDatabaseManager(
            storage = storage,
            preferencesRepository = prefs,
            ioDispatcher = dispatcher,
            validateDatabase = {
                validCalls += 1
                false
            },
        )
        manager.withDatabase { }
        val originalDriver = storage.createdDrivers.single()

        val service = GtfsUpdateService(
            storage = storage,
            databaseManager = manager,
            preferencesRepository = prefs,
            fetchManifest = {
                GtfsManifest(
                    version = "2026-12-22",
                    schemaVersion = GtfsUpdateService.SUPPORTED_SCHEMA_VERSION,
                    sha256 = "deadbeefcafe0011",
                    url = "https://example.com/gtfs.db.gz",
                )
            },
        )

        val result = service.updateNow()
        assertIs<GtfsUpdateResult.Failed>(result)
        assertEquals(1, validCalls)
        assertFalse(originalDriver.closed)
        assertTrue(storage.createdDrivers.last().closed)
        assertEquals(0, manager.databaseEpoch.value)
        assertEquals(setOf(DEFAULT_GTFS_DB_NAME), storage.files)
    }
}
