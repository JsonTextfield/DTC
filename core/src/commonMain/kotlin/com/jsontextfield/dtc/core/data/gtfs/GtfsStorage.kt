package com.jsontextfield.dtc.core.data.gtfs

import app.cash.sqldelight.db.SqlDriver

const val DEFAULT_GTFS_DB_NAME = "gtfs.db"

interface GtfsStorage {
    fun exists(fileName: String): Boolean

    fun deleteDatabaseFiles(fileName: String)

    fun renameFile(fromFileName: String, toFileName: String): Boolean

    fun listDatabaseFiles(): List<String>

    /**
     * Copies a bundled seed database into [targetFileName] if [targetFileName] does not exist yet.
     * Returns true if [targetFileName] is present after this call.
     */
    fun seedBundledDatabaseIfNeeded(targetFileName: String): Boolean

    /**
     * Creates a SQLDelight [SqlDriver] backed by [fileName].
     */
    fun createDriver(fileName: String): SqlDriver

    /**
     * Streams a gzipped database from [url], decompresses it into [destinationFileName],
     * and returns the lowercase hex SHA-256 checksum of the decompressed file.
     */
    suspend fun downloadAndDecompressGzip(
        url: String,
        destinationFileName: String,
    ): String
}
