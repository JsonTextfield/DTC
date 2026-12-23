package com.jsontextfield.dtc.core.ui.viewmodels

import com.jsontextfield.dtc.core.data.fake.FakePreferencesRepository
import com.jsontextfield.dtc.core.data.fake.FakeTransitRepository
import com.jsontextfield.dtc.core.domain.GetSelectedStopUseCase
import com.jsontextfield.dtc.core.domain.SetFavouriteStopUseCase
import com.jsontextfield.dtc.core.entities.Stop
import com.jsontextfield.dtc.core.entities.StopRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class StopsViewModelTest {

    lateinit var preferencesRepository: FakePreferencesRepository
    lateinit var goTrainDataSource: FakeTransitRepository
    lateinit var getSelectedStopUseCase: GetSelectedStopUseCase

    lateinit var setFavouriteStopUseCase: SetFavouriteStopUseCase
    lateinit var stopsViewModel: StopsViewModel
    val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        preferencesRepository = FakePreferencesRepository()
        goTrainDataSource = FakeTransitRepository()
        getSelectedStopUseCase = GetSelectedStopUseCase(
            preferencesRepository,
            goTrainDataSource,
        )
        setFavouriteStopUseCase = SetFavouriteStopUseCase(
            preferencesRepository,
        )
        stopsViewModel = StopsViewModel(
            getSelectedStopUseCase = getSelectedStopUseCase,
            transitRepository = goTrainDataSource,
            preferencesRepository = preferencesRepository,
            setFavouriteStopUseCase = setFavouriteStopUseCase,
        )
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /**
     * GIVEN a target stop selection
     * WHEN setSelectedStop is called
     * THEN selected stop is persisted in preferences and exposed via selectedStop state
     */
    @Test
    fun testSetSelectedStop() = runTest(testDispatcher) {
        val stop = Stop(
            name = "Test",
            code = "TST",
        )
        goTrainDataSource.stops = listOf(
            Stop(
                name = "Union Station",
                code = "UN",
            ),
            Stop(
                name = "Test",
                code = "TST",
            )
        )
        advanceUntilIdle()
        assertEquals(true, goTrainDataSource.stops.isNotEmpty())
        assertEquals(true, "UN" in (stopsViewModel.uiState.value.selectedStop?.code ?: ""))
        stopsViewModel.setSelectedStop(stop)
        advanceUntilIdle()
        assertEquals(stop.name, preferencesRepository.getSelectedStop().first())
        assertEquals(stop, getSelectedStopUseCase().first())
        stopsViewModel = StopsViewModel(
            getSelectedStopUseCase = getSelectedStopUseCase,
            setFavouriteStopUseCase = setFavouriteStopUseCase,
            transitRepository = goTrainDataSource,
            preferencesRepository = preferencesRepository,
        )
        advanceUntilIdle()
        val selectedStop = stopsViewModel.uiState.value.selectedStop
        assertEquals(stop, selectedStop)
    }

    @Test
    fun testMergedStopRoutesAreDeduplicatedAndSorted() = runTest(testDispatcher) {
        goTrainDataSource.stops = listOf(
            Stop(
                name = "Bloor-Yonge Station",
                code = "13755",
                routes = listOf(StopRoute("511"), StopRoute("2")),
            ),
            Stop(
                name = "Bloor-Yonge Station",
                code = "13863",
                routes = listOf(StopRoute("1"), StopRoute("2"), StopRoute("97")),
            ),
        )
        stopsViewModel = StopsViewModel(
            getSelectedStopUseCase = getSelectedStopUseCase,
            setFavouriteStopUseCase = setFavouriteStopUseCase,
            transitRepository = goTrainDataSource,
            preferencesRepository = preferencesRepository,
        )
        advanceUntilIdle()
        val bloorYonge = stopsViewModel.uiState.value.allStops.single()
        assertEquals(listOf("1", "2", "97", "511"), bloorYonge.routes.map { it.code })
    }
}
