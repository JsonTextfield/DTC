package com.jsontextfield.dtc.core.data.gtfs

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import co.touchlab.kermit.Logger
import com.jsontextfield.dtc.core.db.GtfsDatabase
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.readAvailable
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import platform.CoreCrypto.CC_SHA256_CTX
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.CoreCrypto.CC_SHA256_Final
import platform.CoreCrypto.CC_SHA256_Init
import platform.CoreCrypto.CC_SHA256_Update
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSBundle
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fwrite
import platform.zlib.gzclose
import platform.zlib.gzeof
import platform.zlib.gzopen
import platform.zlib.gzread

@OptIn(ExperimentalForeignApi::class)
class IosGtfsStorage(
    private val appGroupId: String = DEFAULT_APP_GROUP_ID,
) : GtfsStorage {

    private val downloadClient: HttpClient by lazy {
        HttpClient {
            expectSuccess = true
            followRedirects = true
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 60_000
                requestTimeoutMillis = 180_000
            }
        }
    }

    private val baseDirectoryPath: String by lazy {
        val fileManager = NSFileManager.defaultManager
        val containerUrl = fileManager.containerURLForSecurityApplicationGroupIdentifier(appGroupId)
            ?: fileManager.URLForDirectory(
                directory = NSApplicationSupportDirectory,
                inDomain = NSUserDomainMask,
                appropriateForURL = null,
                create = true,
                error = null,
            )
        val dirPath = requireNotNull(containerUrl?.path) {
            "Unable to resolve iOS storage directory for GTFS database"
        } + "/gtfs"
        fileManager.createDirectoryAtPath(
            path = dirPath,
            withIntermediateDirectories = true,
            attributes = null,
            error = null,
        )
        dirPath
    }

    private fun fullPath(fileName: String): String = "$baseDirectoryPath/$fileName"

    override fun exists(fileName: String): Boolean {
        return NSFileManager.defaultManager.fileExistsAtPath(fullPath(fileName))
    }

    override fun deleteDatabaseFiles(fileName: String) {
        val fileManager = NSFileManager.defaultManager
        listOf(fileName, "$fileName-wal", "$fileName-shm", "$fileName-journal").forEach { name ->
            val path = fullPath(name)
            if (fileManager.fileExistsAtPath(path)) {
                fileManager.removeItemAtPath(path, error = null)
            }
        }
    }

    override fun renameFile(fromFileName: String, toFileName: String): Boolean {
        val fileManager = NSFileManager.defaultManager
        val srcPath = fullPath(fromFileName)
        val dstPath = fullPath(toFileName)
        if (!fileManager.fileExistsAtPath(srcPath)) return false
        deleteDatabaseFiles(toFileName)
        return fileManager.moveItemAtPath(srcPath, toPath = dstPath, error = null)
    }

    override fun listDatabaseFiles(): List<String> {
        val contents = NSFileManager.defaultManager.contentsOfDirectoryAtPath(baseDirectoryPath, error = null)
            ?: return emptyList()
        return contents
            .mapNotNull { it as? String }
            .filter { name ->
                name.startsWith("gtfs") && (name.endsWith(".db") || name.endsWith(".db.tmp") || name.endsWith(".db.gz"))
            }
    }

    override fun seedBundledDatabaseIfNeeded(targetFileName: String): Boolean {
        val fileManager = NSFileManager.defaultManager
        val dstPath = fullPath(targetFileName)
        if (fileManager.fileExistsAtPath(dstPath)) return true

        val bundledPath = NSBundle.mainBundle.pathForResource("gtfs", ofType = "db")
            ?: return false
        val copied = fileManager.copyItemAtPath(bundledPath, toPath = dstPath, error = null)
        if (!copied) {
            Logger.withTag(TAG).w { "Failed to copy bundled gtfs.db from $bundledPath to $dstPath" }
        }
        return fileManager.fileExistsAtPath(dstPath)
    }

    override fun createDriver(fileName: String): SqlDriver {
        return NativeSqliteDriver(
            schema = GtfsDatabase.Schema,
            name = fileName,
            onConfiguration = { config ->
                config.copy(
                    extendedConfig = config.extendedConfig.copy(
                        basePath = baseDirectoryPath,
                    )
                )
            },
        )
    }

    override suspend fun downloadAndDecompressGzip(
        url: String,
        destinationFileName: String,
    ): String = withContext(Dispatchers.IO) {
        val gzFileName = "$destinationFileName.gz"
        val gzPath = fullPath(gzFileName)
        val destPath = fullPath(destinationFileName)

        deleteDatabaseFiles(gzFileName)
        deleteDatabaseFiles(destinationFileName)

        try {
            // 1. Stream compressed download to disk
            downloadClient.prepareGet(url).execute { response ->
                val channel = response.bodyAsChannel()
                val gzOut = fopen(gzPath, "wb")
                    ?: error("Failed to open $gzPath for writing")
                try {
                    val buffer = ByteArray(64 * 1024)
                    while (!channel.isClosedForRead) {
                        val read = channel.readAvailable(buffer)
                        if (read <= 0) continue
                        buffer.usePinned { pinned ->
                            val written = fwrite(pinned.addressOf(0), 1u, read.toULong(), gzOut)
                            if (written != read.toULong()) {
                                error("Short write while saving compressed GTFS database")
                            }
                        }
                    }
                } finally {
                    fclose(gzOut)
                }
            }

            // 2. Decompress gzip to destination file while computing SHA-256
            decompressAndHash(gzPath, destPath)
        } catch (e: Exception) {
            deleteDatabaseFiles(destinationFileName)
            throw e
        } finally {
            deleteDatabaseFiles(gzFileName)
        }
    }

    private fun decompressAndHash(gzPath: String, destPath: String): String = memScoped {
        val gz = gzopen(gzPath, "rb") ?: error("Failed to open gzip file: $gzPath")
        val outFile = fopen(destPath, "wb")
        if (outFile == null) {
            gzclose(gz)
            error("Failed to open destination file: $destPath")
        }

        val shaCtx = alloc<CC_SHA256_CTX>()
        CC_SHA256_Init(shaCtx.ptr)

        try {
            val buffer = ByteArray(64 * 1024)
            buffer.usePinned { pinned ->
                while (true) {
                    val read = gzread(gz, pinned.addressOf(0), buffer.size.toUInt())
                    if (read < 0) {
                        error("Error while decompressing gzip GTFS database")
                    }
                    if (read == 0) {
                        if (gzeof(gz) == 0) {
                            error("Unexpected EOF while decompressing gzip GTFS database")
                        }
                        break
                    }
                    val written = fwrite(pinned.addressOf(0), 1u, read.toULong(), outFile)
                    if (written != read.toULong()) {
                        error("Short write while decompressing GTFS database")
                    }
                    CC_SHA256_Update(shaCtx.ptr, pinned.addressOf(0), read.toUInt())
                }
            }
        } finally {
            fclose(outFile)
            gzclose(gz)
        }

        val digest = UByteArray(CC_SHA256_DIGEST_LENGTH)
        digest.usePinned { pinned ->
            CC_SHA256_Final(pinned.addressOf(0), shaCtx.ptr)
        }
        digest.joinToString("") { byte ->
            val hex = byte.toInt().toString(16)
            if (hex.length == 1) "0$hex" else hex
        }
    }

    companion object {
        private const val TAG = "IosGtfsStorage"
        const val DEFAULT_APP_GROUP_ID = "group.com.jsontextfield.godepartures"
    }
}
