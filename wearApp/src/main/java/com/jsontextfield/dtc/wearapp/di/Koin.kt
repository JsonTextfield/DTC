package com.jsontextfield.dtc.wearapp.di

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.jsontextfield.dtc.core.data.DataStorePreferencesRepository
import com.jsontextfield.dtc.core.data.IPreferencesRepository
import com.jsontextfield.dtc.core.data.ITransitRepository
import com.jsontextfield.dtc.core.data.TransitRepository
import com.jsontextfield.dtc.core.data.fake.FakeTransitRepository
import com.jsontextfield.dtc.core.data.gtfs.AndroidGtfsStorage
import com.jsontextfield.dtc.core.data.gtfs.GtfsDatabaseManager
import com.jsontextfield.dtc.core.data.gtfs.GtfsStorage
import com.jsontextfield.dtc.core.data.gtfs.GtfsUpdateService
import com.jsontextfield.dtc.core.domain.GetSelectedStopUseCase
import com.jsontextfield.dtc.core.domain.SetFavouriteStopUseCase
import com.jsontextfield.dtc.core.network.TtcGtfsRealtimeApi
import com.jsontextfield.dtc.core.ui.viewmodels.MainViewModel
import okio.Path.Companion.toPath
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.KoinAppDeclaration
import org.koin.dsl.module

val networkModule = module {
    singleOf(::TtcGtfsRealtimeApi)
}

val dataModule = module {
    single {
        GtfsDatabaseManager(
            storage = get<GtfsStorage>(),
            preferencesRepository = get<IPreferencesRepository>(),
        )
    }
    single {
        GtfsUpdateService(
            storage = get<GtfsStorage>(),
            databaseManager = get<GtfsDatabaseManager>(),
            preferencesRepository = get<IPreferencesRepository>(),
        )
    }
    single<ITransitRepository> {
        val useFake = false
        if (useFake) {
            FakeTransitRepository()
        } else {
            TransitRepository(
                ttcGtfsRealtimeApi = get<TtcGtfsRealtimeApi>(),
                gtfsDatabaseManager = get<GtfsDatabaseManager>(),
            )
        }
    }
}

val databaseModule = module {
    single<GtfsStorage> { AndroidGtfsStorage(androidContext()) }
}

val preferencesModule = module {
    single<IPreferencesRepository> {
        DataStorePreferencesRepository(
            createDataStore(
                producePath = {
                    androidContext().filesDir.resolve(dataStoreFileName).absolutePath
                }
            )
        )
    }
}

val viewModelModule = module {
    factoryOf(::GetSelectedStopUseCase)
    factoryOf(::SetFavouriteStopUseCase)
    factoryOf(::MainViewModel)
}

fun initKoin(config: KoinAppDeclaration? = null) {
    startKoin {
        config?.invoke(this)
        modules(
            networkModule,
            dataModule,
            databaseModule,
            viewModelModule,
            preferencesModule,
        )
    }
}

fun createDataStore(producePath: () -> String): DataStore<Preferences> =
    PreferenceDataStoreFactory.createWithPath(
        produceFile = { producePath().toPath() }
    )

internal const val dataStoreFileName = "union_departures.preferences_pb"
