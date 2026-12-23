package com.jsontextfield.dtc.core.data.gtfs

import android.content.Context
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import co.touchlab.kermit.Logger
import com.jsontextfield.dtc.core.db.GtfsDatabase
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

class AndroidGtfsStorage(
    private val context: Context,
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

    private fun dbFile(fileName: String): File = context.getDatabasePath(fileName)

    private fun dbDirectory(): File? = context.getDatabasePath(DEFAULT_GTFS_DB_NAME).parentFile

    override fun exists(fileName: String): Boolean = dbFile(fileName).exists()

    override fun deleteDatabaseFiles(fileName: String) {
        listOf(fileName, "$fileName-wal", "$fileName-shm", "$fileName-journal").forEach { name ->
            val file = dbFile(name)
            if (file.exists() && !file.delete()) {
                Logger.withTag(TAG).w { "Failed to delete file: ${file.absolutePath}" }
            }
        }
    }

    override fun renameFile(fromFileName: String, toFileName: String): Boolean {
        val src = dbFile(fromFileName)
        val dst = dbFile(toFileName)
        if (!src.exists()) return false
        dst.parentFile?.mkdirs()
        deleteDatabaseFiles(toFileName)
        return src.renameTo(dst)
    }

    override fun listDatabaseFiles(): List<String> {
        val dir = dbDirectory() ?: return emptyList()
        if (!dir.exists()) return emptyList()
        return dir.listFiles()
            ?.map { it.name }
            ?.filter { name ->
                name.startsWith("gtfs") && (name.endsWith(".db") || name.endsWith(".db.tmp") || name.endsWith(".db.gz"))
            }
            .orEmpty()
    }

    override fun seedBundledDatabaseIfNeeded(targetFileName: String): Boolean {
        val target = dbFile(targetFileName)
        if (target.exists() && target.length() > 0L) return true
        target.parentFile?.mkdirs()

        val tempSeed = dbFile("$targetFileName.seed.tmp")
        val assetCandidates = listOf(
            "composeResources/com.jsontextfield.dtc.core.generated.resources/files/gtfs.db",
            "gtfs.db",
        )
        for (assetPath in assetCandidates) {
            try {
                context.assets.open(assetPath).use { input ->
                    FileOutputStream(tempSeed).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                }
                if (tempSeed.renameTo(target)) {
                    return true
                }
            } catch (_: Exception) {
                tempSeed.delete()
            }
        }
        return target.exists()
    }

    override fun createDriver(fileName: String): SqlDriver {
        return AndroidSqliteDriver(GtfsDatabase.Schema, context, fileName)
    }

    override suspend fun downloadAndDecompressGzip(
        url: String,
        destinationFileName: String,
    ): String = withContext(Dispatchers.IO) {
        val destFile = dbFile(destinationFileName)
        destFile.parentFile?.mkdirs()
        if (destFile.exists()) {
            destFile.delete()
        }

        val sha256 = MessageDigest.getInstance("SHA-256")
        try {
            downloadClient.prepareGet(url).execute { response ->
                val networkStream = response.bodyAsChannel().toInputStream()
                GZIPInputStream(BufferedInputStream(networkStream, 64 * 1024), 64 * 1024).use { gzipStream ->
                    DigestInputStream(gzipStream, sha256).use { digestStream ->
                        BufferedOutputStream(FileOutputStream(destFile), 64 * 1024).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = digestStream.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                            }
                            output.flush()
                        }
                    }
                }
            }
            sha256.digest().joinToString("") { byte ->
                val unsigned = byte.toInt() and 0xFF
                val hex = unsigned.toString(16)
                if (hex.length == 1) "0$hex" else hex
            }
        } catch (e: Exception) {
            destFile.delete()
            throw e
        }
    }

    companion object {
        private const val TAG = "AndroidGtfsStorage"
    }
}
