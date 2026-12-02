package org.onekash.kashcal.ui.viewmodels

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.onekash.kashcal.domain.recap.FakeYearRecapSource
import org.onekash.kashcal.domain.recap.YearRecapFixtures
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class YearRecapViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val source = FakeYearRecapSource()
    private var today = LocalDate.of(2026, 12, 1)

    private fun viewModel() = YearRecapViewModel(source, dispatcher, { today }, { ZoneId.of("UTC") })

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `a launcher open with a full year opens the sheet and shows the row`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.start(plainLauncherOpen = true)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.open)
        assertEquals(2026, vm.uiState.value.drawerRow?.year)
        assertTrue(vm.uiState.value.drawerRow!!.isNew)
    }

    @Test
    fun `any other open shows the row but not the sheet`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.start(plainLauncherOpen = false)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.open)
        assertNotNull(vm.uiState.value.drawerRow)
    }

    @Test
    fun `a year already shown opens no sheet and has no badge`() = runTest(dispatcher) {
        source.lastShown = 2026
        val vm = viewModel()
        vm.start(plainLauncherOpen = true)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.open)
        assertFalse(vm.uiState.value.drawerRow!!.isNew)
    }

    @Test
    fun `a light year shows only the row`() = runTest(dispatcher) {
        source.recap = YearRecapFixtures.full().copy(timedEventCount = 10, distinctTimedDays = 8, eventCount = 12)
        val vm = viewModel()
        vm.start(plainLauncherOpen = true)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.open)
        assertNotNull(vm.uiState.value.drawerRow)
    }

    @Test
    fun `start decides once`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.start(plainLauncherOpen = false)
        advanceUntilIdle()
        vm.start(plainLauncherOpen = true)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.open)
        assertEquals(1, source.loadedDays.size)
    }

    @Test
    fun `refresh shows the row from 1 December and hides it on 1 February`() = runTest(dispatcher) {
        today = LocalDate.of(2026, 11, 30)
        val vm = viewModel()
        vm.start(plainLauncherOpen = true)
        advanceUntilIdle()
        assertNull(vm.uiState.value.drawerRow)

        today = LocalDate.of(2026, 12, 1)
        vm.refresh()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.drawerRow)
        assertFalse("refresh never opens the sheet", vm.uiState.value.open)

        today = LocalDate.of(2027, 2, 1)
        vm.refresh()
        advanceUntilIdle()
        assertNull(vm.uiState.value.drawerRow)
    }

    @Test
    fun `refresh on the same day does not reload`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.start(plainLauncherOpen = false)
        advanceUntilIdle()
        vm.refresh()
        advanceUntilIdle()
        assertEquals(1, source.loadedDays.size)
    }

    @Test
    fun `the drawer opens the sheet`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.start(plainLauncherOpen = false)
        advanceUntilIdle()
        vm.openFromDrawer()
        assertTrue(vm.uiState.value.open)
        assertNotNull(vm.uiState.value.recap)
    }

    @Test
    fun `dismiss stores the year, closes the sheet and clears the badge`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.start(plainLauncherOpen = true)
        advanceUntilIdle()
        vm.dismiss()
        vm.dismiss()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.open)
        assertFalse(vm.uiState.value.drawerRow!!.isNew)
        assertEquals(listOf(2026), source.marked)
    }

    @Test
    fun `a load in flight when the sheet is dismissed keeps the badge cleared`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.start(plainLauncherOpen = false)
        advanceUntilIdle()
        val gate = CompletableDeferred<Unit>()
        source.gate = gate
        today = LocalDate.of(2026, 12, 2)
        vm.refresh()
        advanceUntilIdle()
        vm.openFromDrawer()
        vm.dismiss()
        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.drawerRow!!.isNew)
    }

    @Test
    fun `no recap means no sheet and no row`() = runTest(dispatcher) {
        source.recap = null
        val vm = viewModel()
        vm.start(plainLauncherOpen = true)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.open)
        assertNull(vm.uiState.value.drawerRow)
        vm.openFromDrawer()
        assertFalse(vm.uiState.value.open)
    }

    @Test
    fun `the sheet opens only once the recap is ready`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.start(plainLauncherOpen = true)
        assertFalse(vm.uiState.value.open)
        assertNull(vm.uiState.value.recap)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.open)
    }

    @Test
    fun `a failed refresh keeps the open sheet and the row`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.start(plainLauncherOpen = true)
        advanceUntilIdle()
        source.failure = IllegalStateException("db closed")
        today = LocalDate.of(2026, 12, 2)
        vm.refresh()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.open)
        assertNotNull(vm.uiState.value.recap)
        assertNotNull(vm.uiState.value.drawerRow)
    }

    @Test
    fun `a failed launch load shows no sheet and no row`() = runTest(dispatcher) {
        source.failure = IllegalStateException("db closed")
        val vm = viewModel()
        vm.start(plainLauncherOpen = true)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.open)
        assertNull(vm.uiState.value.drawerRow)
    }

    @Test
    fun `a refresh the same day retries a failed load`() = runTest(dispatcher) {
        source.failure = IllegalStateException("db closed")
        val vm = viewModel()
        vm.start(plainLauncherOpen = false)
        advanceUntilIdle()
        source.failure = null
        vm.refresh()
        advanceUntilIdle()
        assertEquals(2, source.loadedDays.size)
        assertNotNull(vm.uiState.value.drawerRow)
    }

    @Test
    fun `a refresh while the launch load runs loads once`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.start(plainLauncherOpen = true)
        vm.refresh()
        advanceUntilIdle()
        assertEquals(1, source.loadedDays.size)
        assertTrue(vm.uiState.value.open)
    }
}
