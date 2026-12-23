package com.jsontextfield.dtc.di

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.jsontextfield.dtc.core.data.IPreferencesRepository
import com.jsontextfield.dtc.core.data.ITransitRepository
import com.jsontextfield.dtc.core.data.TransitRepository
import com.jsontextfield.dtc.core.data.fake.FakeTransitRepository
import com.jsontextfield.dtc.core.data.gtfs.GtfsDatabaseManager
import com.jsontextfield.dtc.core.data.gtfs.GtfsStorage
import com.jsontextfield.dtc.core.data.gtfs.GtfsUpdateService
import com.jsontextfield.dtc.core.domain.GetSelectedStopUseCase
import com.jsontextfield.dtc.core.domain.SetFavouriteStopUseCase
import com.jsontextfield.dtc.core.network.TtcGtfsRealtimeApi
import com.jsontextfield.dtc.core.ui.viewmodels.AlertDetailsViewModel
import com.jsontextfield.dtc.core.ui.viewmodels.AlertsViewModel
import com.jsontextfield.dtc.core.ui.viewmodels.MainViewModel
import com.jsontextfield.dtc.core.ui.viewmodels.SettingsViewModel
import com.jsontextfield.dtc.core.ui.viewmodels.StopsViewModel
import com.jsontextfield.dtc.core.ui.viewmodels.TripDetailsViewModel
import okio.Path.Companion.toPath
import org.koin.core.context.startKoin
import org.koin.core.module.Module
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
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

expect fun preferencesModule(): Module

expect fun widgetModule(): Module

expect fun databaseModule(): Module

val viewModelModule = module {
    factoryOf(::GetSelectedStopUseCase)
    factoryOf(::SetFavouriteStopUseCase)
    viewModelOf(::MainViewModel)
    viewModelOf(::AlertsViewModel)
    viewModelOf(::StopsViewModel)
    viewModelOf(::SettingsViewModel)
    viewModel { params ->
        StopsViewModel(
            getSelectedStopUseCase = get<GetSelectedStopUseCase>(),
            setFavouriteStopUseCase = get<SetFavouriteStopUseCase>(),
            transitRepository = get<ITransitRepository>(),
            preferencesRepository = get<IPreferencesRepository>(),
            selectedStopName = params.getOrNull(String::class),
        )
    }
    viewModel { params ->
        TripDetailsViewModel(
            preferencesRepository = get<IPreferencesRepository>(),
            transitRepository = get<ITransitRepository>(),
            selectedStop = params[0],
            stopCode = params[1],
            tripId = params[2],
            lineCode = params[3],
            destination = params[4],
        )
    }
    viewModel { params ->
        AlertDetailsViewModel(
            transitRepository = get<ITransitRepository>(),
            preferencesRepository = get<IPreferencesRepository>(),
            alertId = params[0],
        )
    }
}

fun initKoin(config: KoinAppDeclaration? = null) {
    startKoin {
        config?.invoke(this)
        modules(
            networkModule,
            dataModule,
            databaseModule(),
            viewModelModule,
            preferencesModule(),
            widgetModule(),
        )
    }
}

fun createDataStore(producePath: () -> String): DataStore<Preferences> =
    PreferenceDataStoreFactory.createWithPath(
        produceFile = { producePath().toPath() }
    )

internal const val dataStoreFileName = "union_departures.preferences_pb"
