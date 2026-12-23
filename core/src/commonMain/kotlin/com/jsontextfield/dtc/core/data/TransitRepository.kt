package com.jsontextfield.dtc.core.data

import androidx.compose.ui.graphics.Color
import co.touchlab.kermit.Logger
import com.jsontextfield.dtc.core.data.gtfs.GtfsDatabaseManager
import com.jsontextfield.dtc.core.db.SelectTripById
import com.jsontextfield.dtc.core.db.Stops
import com.jsontextfield.dtc.core.entities.Alert
import com.jsontextfield.dtc.core.entities.Schedule
import com.jsontextfield.dtc.core.entities.Stop
import com.jsontextfield.dtc.core.entities.StopRoute
import com.jsontextfield.dtc.core.entities.Trip
import com.jsontextfield.dtc.core.entities.TripDetails
import com.jsontextfield.dtc.core.entities.stopRouteComparator
import com.jsontextfield.dtc.core.network.TtcGtfsRealtimeApi
import com.jsontextfield.dtc.core.network.arrivalsAtStop
import com.rickclephas.kmp.nativecoroutines.NativeCoroutines
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format.FormatStringsInDatetimeFormats
import kotlinx.datetime.format.char
import kotlin.time.Clock
import kotlin.time.Instant

class TransitRepository(
    private val ttcGtfsRealtimeApi: TtcGtfsRealtimeApi,
    private val gtfsDatabaseManager: GtfsDatabaseManager,
) : ITransitRepository {
    private val timeZone = TimeZone.of("America/Toronto")
    private var stopsByName: Map<String, List<Stop>> = emptyMap()
    private var stopsMap: Map<String, String> = emptyMap()
    private var cachedDbEpoch: Int = -1
    private var lastUpdated: Instant = Instant.fromEpochMilliseconds(0)

    override suspend fun getTrips(stopCode: String): List<Trip> {
        val currentTime = Clock.System.now()
        return coroutineScope {
            val tripArrivalsDeferred = async {
                ttcGtfsRealtimeApi.tripUpdates().arrivalsAtStop(stopCode)
            }
            val subwayArrivalsDeferred = async {
                ttcGtfsRealtimeApi.subwayUpdates().arrivalsAtStop(stopCode)
            }

            val allArrivals =
                tripArrivalsDeferred.await() + subwayArrivalsDeferred.await()

            gtfsDatabaseManager.withDatabase { db ->
                val stop = db.stopQueries.selectStopById(
                    stopCode.split(",").first()
                ).executeAsOneOrNull()
                allArrivals.mapNotNull { arrival ->
                    db.tripQueries.selectTripById(trip_id = arrival.tripId)
                        .executeAsOneOrNull()
                        ?.let { tripInfo ->
                            Trip(
                                id = arrival.tripId,
                                code = arrival.routeId.orEmpty(),
                                destination = tripInfo.trip_headsign.orEmpty()
                                    .substringAfter("towards "),
                                color = tripInfo.route_color?.let(Color::fromHex)
                                    ?: Color.Gray,
                                textColor = tripInfo.route_text_color?.let(Color::fromHex)
                                    ?: Color.White,
                                lastUpdated = currentTime,
                                departureTime = Instant.fromEpochSeconds(arrival.predictedEpochSeconds),
                                stopCode = stopCode,
                                stopName = stop?.stop_name
                            )
                        }
                }
            }
        }
    }

    override suspend fun getMoreTrips(
        tripId: String,
        stopCode: String
    ): Set<String> {
        return emptySet()
    }

    override suspend fun getTripDetails(
        tripId: String,
        stopCode: String
    ): TripDetails? {
        return coroutineScope {

            val lastUpdated = Clock.System.now()
            val tripArrivalsDeferred = async {
                ttcGtfsRealtimeApi.tripUpdates().entity
            }
            val subwayArrivalsDeferred = async {
                ttcGtfsRealtimeApi.subwayUpdates().entity
            }

            val allArrivals =
                tripArrivalsDeferred.await() + subwayArrivalsDeferred.await()
            val tripUpdate = allArrivals.firstOrNull {
                it.trip_update?.trip?.trip_id == tripId
            } ?: return@coroutineScope null

            gtfsDatabaseManager.withDatabase { db ->
                TripDetails(
                    id = tripId,
                    stops = tripUpdate.trip_update?.stop_time_update?.mapNotNull { stopTimeUpdate ->
                        stopTimeUpdate.stop_id?.let { stopId ->
                            val stop =
                                db.stopQueries.selectStopById(stopId)
                                    .executeAsOneOrNull()
                            Schedule(
                                name = stop?.stop_name.orEmpty(),
                                code = stopId,
                                time = Instant.fromEpochSeconds(
                                    stopTimeUpdate.arrival?.time
                                        ?: lastUpdated.epochSeconds
                                ),
                                lastUpdated = lastUpdated
                            )
                        }
                    }.orEmpty(),
                )
            }
        }
    }

    override suspend fun getTripInfo(tripId: String): SelectTripById? {
        return gtfsDatabaseManager.withDatabase { db ->
            db.tripQueries.selectTripById(trip_id = tripId)
                .executeAsOneOrNull()
        }
    }

    override suspend fun getRouteColor(routeId: String): Color {
        return gtfsDatabaseManager.withDatabase { db ->
            db.tripQueries.selectRouteById(routeId)
                .executeAsOneOrNull()
                ?.route_color
                ?.let(Color::fromHex)
                ?: Color.Gray
        }
    }

    override suspend fun getRouteTextColor(routeId: String): Color {
        return gtfsDatabaseManager.withDatabase { db ->
            db.tripQueries.selectRouteById(routeId)
                .executeAsOneOrNull()
                ?.route_text_color
                ?.let(Color::fromHex)
                ?: Color.White
        }
    }


    override suspend fun getAllStops(): List<Stop> {
        val currentEpoch = gtfsDatabaseManager.databaseEpoch.value
        if (stopsByName.isNotEmpty() && cachedDbEpoch == currentEpoch) {
            return stopsByName.values.flatten()
        }
        return try {
            val loadedStops = gtfsDatabaseManager.withDatabase { db ->
                val dbStops =
                    db.stopQueries.selectAllStops().executeAsList()
                val routesByStopId = db.stopQueries
                    .selectAllStopRoutes()
                    .executeAsList()
                    .groupBy(
                        keySelector = { it.stop_id },
                        valueTransform = { row ->
                            StopRoute(
                                code = row.route_short_name.orEmpty(),
                                color = row.route_color?.let(Color::fromHex) ?: Color.Gray,
                                textColor = row.route_text_color?.let(Color::fromHex) ?: Color.White,
                            )
                        }
                    )
                dbStops.groupBy { stop ->
                    stop.parent_station ?: stop.stop_id
                }.map { (id, stops) ->
                    val code = stops.joinToString(",") { it.stop_id }
                    val name = db.stopQueries.selectStopById(id)
                        .executeAsOneOrNull()
                    val routes = (stops.map { it.stop_id } + id)
                        .flatMap { stopId -> routesByStopId[stopId].orEmpty() }
                        .filter { it.code.isNotBlank() }
                        .distinctBy { it.code }
                        .sortedWith(stopRouteComparator)
                    Stop(
                        name = name?.stop_name ?: id,
                        code = code,
                        types = emptySet(),
                        routes = routes,
                    )
                }
            }
            if (loadedStops.isNotEmpty()) {
                stopsMap = loadedStops.associate { stop -> stop.code to stop.name }
                stopsByName = loadedStops.groupBy { stop -> stop.name }
                cachedDbEpoch = gtfsDatabaseManager.databaseEpoch.value
            }
            loadedStops
        } catch (e: Exception) {
            Logger.withTag(TransitRepository::class.simpleName.toString())
                .e(e.message.orEmpty())
            emptyList()
        }
    }

    override suspend fun getStopsByName(name: String): List<Stops> {
        return gtfsDatabaseManager.withDatabase { db ->
            db.stopQueries.selectStopsByName(stop_name = name)
                .executeAsList()
        }
    }

    override suspend fun getStopById(id: String): Stops? {
        return gtfsDatabaseManager.withDatabase { db ->
            db.stopQueries.selectStopById(stop_id = id)
                .executeAsOneOrNull()
        }
    }

    @NativeCoroutines
    override fun getAllAlerts(language: String): Flow<List<Alert>> {
        return flow {
            emit(ttcGtfsRealtimeApi.alerts().entity.mapNotNull { entity ->
                entity.alert?.let { alert ->
                    Alert(
                        id = entity.id,
                        subjectEn = alert.header_text?.translation?.let { translations ->
                            translations.firstOrNull { it.language == language }?.text
                                ?: translations.firstOrNull()?.text
                        }.orEmpty(),
                        bodyEn = alert.description_text?.translation?.let { translations ->
                            translations.firstOrNull { it.language == language }?.text
                                ?: translations.firstOrNull()?.text
                        }.orEmpty(),
                        urlEn = alert.url?.translation?.let { translations ->
                            translations.firstOrNull { translation -> translation.language == language }?.text
                                ?: translations.firstOrNull()?.text
                        },
                        affectedLines = alert.informed_entity.mapNotNull { entity ->
                            entity.route_id
                        }.distinct(),
//                        affectedStops = alert.informed_entity.mapNotNull { entity ->
//                            entity.stop_id?.let { stopId ->
//                                getStopById(stopId)?.stop_name
//                            }
//                        }.distinct(),
                    )
                }

            })
        }
    }

    companion object {
        @OptIn(FormatStringsInDatetimeFormats::class)
        val inFormatter = LocalDateTime.Format {
            year()
            char('-')
            monthNumber()
            char('-')
            day()
            char(' ')
            hour()
            char(':')
            minute()
            char(':')
            second()
        }

        @OptIn(FormatStringsInDatetimeFormats::class)
        val serviceUpdateDateFormatter = LocalDateTime.Format {
            monthNumber()
            char('/')
            day()
            char('/')
            year()
            char(' ')
            hour()
            char(':')
            minute()
            char(':')
            second()
        }
    }
}

fun Color.Companion.fromHex(hex: String): Color {
    return try {
        Color("FF${hex.padStart(6, '0')}".toLong(16))
    } catch (e: Exception) {
        Color.Gray
    }
}