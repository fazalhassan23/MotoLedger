package com.personal.vehicleledger

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.appwidget.runComposition
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.db.TrackingSessionEntity
import com.personal.vehicleledger.widgets.QuickTripWidget
import com.pvl.domain.DomainResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalGlanceApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QuickTripWidgetTest {
    private lateinit var app: VehicleLedgerApp
    private lateinit var container: AppContainer

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        container = AppContainer(app, inMemoryDb = true)
        app.replaceContainerForTest(container)
    }

    @After
    fun tearDown() = container.db.close()

    /** Android keeps a widget running after drawing it, and it must not hold on to what it read first. */
    @Test
    fun `a widget that is already running follows the trip`() = runBlocking {
        val vehicleId = (container.repo.createVehicleWithDefaultTank("Bike") as DomainResult.Ok).value
        val drawn = MutableStateFlow<RemoteViews?>(null)
        val widget = launch(Dispatchers.Default) { QuickTripWidget().runComposition(app).collect { drawn.value = it } }
        suspend fun awaitLabel(label: String) = withTimeout(10_000) { drawn.filterNotNull().first { label in it.texts(app) } }

        awaitLabel("Start / Manage Trip")
        val session = TrackingSessionEntity("s", vehicleId, status = "RECORDING", startedMs = 1, trigger = "MANUAL")
        container.db.tripDao().insertSession(session)
        awaitLabel("Trip Recording Active")
        container.db.tripDao().updateSession(session.copy(status = "PAUSED"))
        awaitLabel("Trip Paused")
        container.db.tripDao().updateSession(session.copy(status = "ENDED"))
        awaitLabel("Start / Manage Trip")
        widget.cancel()
    }

    private fun RemoteViews.texts(context: Context): List<CharSequence> = texts(apply(context, FrameLayout(context)))

    private fun texts(view: View): List<CharSequence> = when (view) {
        is TextView -> listOf(view.text.toString())
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }
}
