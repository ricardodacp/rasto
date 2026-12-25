package pt.rasto.app

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import pt.rasto.app.data.*
import pt.rasto.app.domain.*
import pt.rasto.app.ui.*

/** Draws every screen with sample data and saves the image in app/build/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class ScreensTest {
    @get:Rule val rule = createComposeRule()
    private val app
        get() = ApplicationProvider.getApplicationContext<RastoApp>()

    private val dep = Instant.now().plusSeconds(5 * 86400).epochSecond

    private var model: AppModel? = null

    private fun flight() =
        SavedFlight(
            "t1",
            "BA 430",
            "BA",
            "British Airways",
            "EGLL",
            "EHAM",
            LocalDate.now().plusDays(5).toString(),
            dep,
            dep + 8400,
            dep + 1500,
            dep + 9600,
            depTerminal = "Main",
            depGate = "12",
            arrTerminal = "Main",
            status = "Delayed",
            aircraftType = "A20N",
            reg = "G-ABCD",
            seat = "14A",
            booking = "ABC123",
            checkedAt = Instant.now().epochSecond,
        )

    /** Results of background work wait in the main looper, which only moves when told to. */
    private fun waitFor(condition: () -> Boolean) =
        rule.waitUntil(timeoutMillis = 20_000) {
            shadowOf(Looper.getMainLooper()).idle()
            condition()
        }

    private fun show(
        name: String,
        expanded: Boolean = true,
        check: String,
        prepare: (AppModel) -> Unit = {},
        act: () -> Unit = {},
    ) {
        val m = AppModel(app)
        rule.setContent {
            RastoTheme {
                ShellFrame(m, false, expanded) { Box(Modifier.fillMaxSize().background(Hue.ink)) }
            }
        }
        waitFor { m.ready }
        rule.runOnUiThread { prepare(m) }
        rule.waitForIdle()
        act()
        rule.waitForIdle()
        rule.onAllNodesWithText(check, substring = true).onFirst().assertExists()
        rule.onRoot().captureRoboImage("build/screens/$name.png")
    }

    @Test fun trips() = show("trips", false, "Departs in", { it.store.put(flight()) })

    @Test
    @Config(qualifiers = "+pt-rPT")
    fun tripsInPortuguese() = show("trips-pt", false, "Parte em", { it.store.put(flight()) })

    @Test fun noTrips() = show("trips-empty", false, "You have no flights yet", {})

    @Test
    fun flightTop() =
        show(
            "flight",
            check = "London – Amsterdam",
            prepare = { m ->
                m.store.put(flight())
                m.open(Page.Flight("t1"))
            },
        )

    @Test
    fun flightCards() =
        show(
            "flight-cards",
            check = "Moderate turbulence is possible; bumps on some stretches",
            prepare = { m ->
                m.store.put(flight())
                m.open(Page.Flight("t1"))
                val b =
                    listOf(1, 0, 0, 0, 1, 1, 2, 1, 0, 0, 1, 0).mapIndexed { i, v ->
                        TurbulencePoint(i / 11.0, Bump.entries[v])
                    }
                m.extras("t1").turbulence = Load.Ok(TurbulenceForecast(b, emptyList()))
                m.extras("t1").punctuality = Load.Ok(Punctuality(12, 43, 62, 38))
            },
        ) {
            rule.onNode(hasScrollToIndexAction()).performScrollToIndex(4)
        }

    @Test
    fun punctuality() =
        show(
            "flight-end",
            check = "Usually arrives",
            prepare = { m ->
                m.store.put(flight())
                m.open(Page.Flight("t1"))
                m.extras("t1").punctuality = Load.Ok(Punctuality(12, 43, 62, 38))
            },
        ) {
            rule.onNode(hasScrollToIndexAction()).performScrollToIndex(8)
        }

    @Test
    fun search() =
        show(
            "search",
            check = "Who flies",
            prepare = { m ->
                m.form =
                    m.form.copy(
                        from = m.dir.search("london")[0],
                        to = m.dir.search("amesterdão")[0],
                    )
                m.open(Page.Search)
                m.search()
                model = m
            },
        ) {
            waitFor { model!!.known is Load.Ok && model!!.viaRoutes.isNotEmpty() }
            rule.onNode(hasScrollToIndexAction()).performScrollToIndex(3)
        }

    @Test
    fun logbook() =
        show(
            "logbook",
            check = "times around the Earth",
            prepare = { m ->
                m.store.put(
                    flight()
                        .copy(
                            id = "p1",
                            date = "2025-05-02",
                            depUtc = 1746180000,
                            arrUtc = 1746188400,
                            depNow = null,
                            arrNow = null,
                            status = "Arrived",
                        )
                )
                m.store.put(
                    flight()
                        .copy(
                            id = "p2",
                            from = "LPPT",
                            to = "KJFK",
                            number = "TP 209",
                            date = "2025-08-10",
                            depUtc = null,
                            arrUtc = null,
                            depNow = null,
                            arrNow = null,
                            status = "Arrived",
                        )
                )
                m.tab(Page.Logbook)
            },
        )

    @Test
    fun sources() = show("sources", check = "AeroDataBox", prepare = { it.open(Page.Sources) })

    @Test
    fun `sharing leaves private data out`() {
        val f = flight().copy(notes = "secret")
        val link = Share.link(f, "Ana")
        assertFalse(listOf("ABC123", "secret", "14A").any { it in link })
        val back = Share.read("Look at my flight\n$link", app.core.dir)!!
        assertEquals("BA 430", back.number)
        assertEquals("Ana", back.friend)
        assertEquals(f.depUtc, back.depUtc)
        assertEquals("", back.booking)
        assertNull(Share.read("rasto://flight?number=xx&from=EGLL", app.core.dir))
    }

    @Test
    fun `alerts only at the right moments`() {
        val now = Instant.parse("2027-02-13T13:00:00Z")
        val d = Instant.parse("2027-02-14T12:50:00Z").epochSecond
        val f = flight().copy(depUtc = d, depNow = d, checkedAt = now.epochSecond - 86400)
        assertTrue(Watch.due(f, now))
        assertFalse(Watch.due(f.copy(checkedAt = now.epochSecond), now.plusSeconds(3600)))
        assertTrue(
            Watch.due(f.copy(checkedAt = now.epochSecond), Instant.ofEpochSecond(d - 5 * 3600))
        )
        assertFalse(Watch.due(f, now.minusSeconds(86400)))
        assertEquals(
            listOf("25 min late", "Gate 14"),
            Watch.changes(f, f.copy(depNow = d + 1500, depGate = "14")),
        )
    }
}
