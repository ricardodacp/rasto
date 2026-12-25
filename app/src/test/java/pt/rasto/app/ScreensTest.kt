package pt.rasto.app

import android.os.Looper
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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
    private var mapTaps = 0
    private var back: OnBackPressedDispatcher? = null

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
            back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            RastoTheme {
                ShellFrame(m, false, expanded) {
                    Box(Modifier.fillMaxSize().background(Hue.ink).clickable { mapTaps++ })
                }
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
    fun `floating controls expose selection and open search`() =
        show("search-form", expanded = false, check = "Search for a trip") {
            rule.onNodeWithContentDescription("Show night").assertIsSelected().performClick()
            rule.onNodeWithContentDescription("Show night").assertIsNotSelected()
            rule.onNode(hasText("Trips") and isSelected()).assertIsDisplayed()
            rule.onNodeWithText("Friends").assertDoesNotExist()
            rule.onNodeWithText("Logbook").performClick()
            rule.onNode(hasText("Logbook") and isSelected()).assertIsDisplayed()
            rule.onNode(hasText("Search") and hasClickAction() and isNotSelected()).performClick()
            rule.onNode(hasText("Search") and isSelected()).assertIsDisplayed()
            rule.onNodeWithContentDescription("Hide panel").assertIsDisplayed()
        }

    @Test
    fun `panel hides completely and keeps drafts when reopened`() =
        show("reopened", false, "BA430") {
            rule.onNode(hasSetTextAction()).performTextInput("BA430")
            rule.onNodeWithContentDescription("Hide panel").performClick()
            rule.onNodeWithContentDescription("Show panel").assertIsDisplayed()
            rule.onNodeWithText("BA430").assertIsNotDisplayed()
            rule.onNodeWithText("Search").assertIsDisplayed()
            rule.onNode(hasText("Trips") and isSelected()).performClick()
            rule.onNodeWithText("BA430").assertIsDisplayed()
        }

    @Test
    fun `a downward swipe hides the panel and tapping a map control opens it`() =
        show("reopened-sources", false, "AeroDataBox") {
            rule.onNodeWithContentDescription("Hide panel").performTouchInput {
                swipe(center, center.copy(y = center.y + 1050f), 400)
            }
            rule.onNodeWithContentDescription("Show panel").assertIsDisplayed()
            rule.onNodeWithContentDescription("Data sources").performClick()
            rule.onNodeWithContentDescription("Hide panel").assertIsDisplayed()
        }

    @Test
    fun `dock stays below flight details and opens another tab from the map`() =
        show(
            "dock",
            check = "Search for a trip",
            prepare = { m ->
                m.store.put(flight())
                m.open(Page.Flight("t1"))
            },
        ) {
            val trips = rule.onNode(hasText("Trips") and isSelected()).assertIsDisplayed()
            val list = rule.onNode(hasScrollToIndexAction())
            assertTrue(
                list.fetchSemanticsNode().boundsInRoot.bottom <=
                    trips.fetchSemanticsNode().boundsInRoot.top
            )
            rule.onNodeWithContentDescription("Hide panel").performClick()
            for (label in listOf("Trips", "Explore", "Logbook", "Search")) {
                rule.onNodeWithText(label).assertIsDisplayed()
            }
            rule.onNodeWithText("Search").performClick()
            rule.onNode(hasText("Search") and isSelected()).assertIsDisplayed()
            rule.onNodeWithContentDescription("Hide panel").assertIsDisplayed()
        }

    @Test
    fun `taps on the panel do not reach the map`() =
        show("panel-taps", check = "Search for a trip", prepare = { it.tab(Page.Search) }) {
            rule.onNodeWithText("Search for a trip").performClick()
            rule.onNodeWithText("Direct only").performClick()
            assertEquals(0, mapTaps)
            rule.onNodeWithContentDescription("Hide panel").performClick()
            rule.onRoot().performTouchInput { click(center) }
            assertEquals(1, mapTaps)
        }

    @Test
    fun `back leaves the city picker before the panel`() =
        show("picker-back", check = "Search for a trip", prepare = { it.tab(Page.Search) }) {
            rule.onNodeWithText("From").performClick()
            rule.onNodeWithText("Where from?").assertIsDisplayed()
            rule.runOnUiThread { back!!.onBackPressed() }
            rule.onNodeWithText("Where from?").assertDoesNotExist()
            rule.onNodeWithText("Search for a trip").assertIsDisplayed()

            // A picker that is out of sight leaves the button to the system.
            rule.onNodeWithText("From").performClick()
            rule.onNodeWithContentDescription("Hide panel").performClick()
            rule.waitForIdle()
            assertFalse(back!!.hasEnabledCallbacks())
            rule.onNodeWithContentDescription("Show panel").performClick()
            rule.onNodeWithText("Where from?").assertIsDisplayed()
            rule.runOnUiThread { back!!.onBackPressed() }
        }

    @Test
    fun `the map says why it is empty and offers closer sources`() {
        val real = Http.client
        Http.client =
            OkHttpClient.Builder()
                .addInterceptor {
                    Response.Builder()
                        .request(it.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(429)
                        .message("")
                        .body("".toResponseBody())
                        .build()
                }
                .build()
        try {
            show(
                "map-limit",
                expanded = false,
                check = "No live aircraft",
                prepare = { m ->
                    model = m
                    m.moved(View(LatLon(45.0, -3.0), Bounds(30.0, -20.0, 58.0, 14.0), 4.0))
                },
            ) {
                val m = model!!
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
                waitFor { m.trafficError != null }
                rule
                    .onNodeWithText("The OpenSky request limit was reached. Try again later.")
                    .assertIsDisplayed()
                rule.onNodeWithText("Zoom in to see aircraft").performClick()
                assertEquals(7.0, m.aim!!.zoom!!, 0.0)
                assertEquals(listOf(LatLon(45.0, -3.0)), m.aim!!.points)
            }
        } finally {
            Http.client = real
        }
    }

    @Test
    fun `a flight seen in the air leads with that`() {
        val left = Instant.now().minusSeconds(900).atZone(java.time.ZoneId.of("Europe/London"))
        show(
            "flight-live",
            check = "In flight",
            prepare = { m ->
                m.store.put(
                    SavedFlight(
                        "t2",
                        "BA 430",
                        "BA",
                        "British Airways",
                        "EGLL",
                        "EHAM",
                        left.toLocalDate().toString(),
                    )
                )
                m.extras("t2").plane =
                    Load.Ok(
                        LiveAircraft(
                            hex = "400f01",
                            callsign = "BAW430",
                            reg = "G-TTNA",
                            type = "A20N",
                            pos = LatLon(51.9, 2.2),
                            altFt = 24_000,
                            onGround = false,
                            speedKt = 420.0,
                            track = 80.0,
                            climbFpm = 0,
                            squawk = null,
                        )
                    )
                m.open(Page.Flight("t2"))
            },
        ) {
            waitFor { rule.onAllNodesWithText("In flight").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Live").assertIsDisplayed()
            rule.onNodeWithText("Time to be confirmed").assertDoesNotExist()
            rule.onNodeWithText("km to go", substring = true).assertIsDisplayed()
            rule.onNodeWithText("In the air at 24,000 ft, 420 kt").assertIsDisplayed()
        }
    }

    /** Text scaled to 200% must neither be cut by its box nor leave its tab. */
    private fun assertWhole(text: String) {
        val node = rule.onNodeWithText(text, substring = true, useUnmergedTree = true)
        val seen = node.fetchSemanticsNode()
        assertEquals(text, seen.size.height.toFloat(), seen.boundsInRoot.height, 1f)
        val result = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(result) }
        val drawn = result.single()
        assertFalse(text, drawn.didOverflowHeight)
        for (line in 0 until drawn.lineCount) {
            assertFalse(text, drawn.isLineEllipsized(line))
            assertTrue(text, drawn.getLineRight(line) <= seen.size.width + 1)
        }
    }

    @Test
    fun `the largest text fits the ticket and the tabs`() {
        RuntimeEnvironment.setFontScale(2f)
        show("trips-large-text", check = "Departs in", prepare = { it.store.put(flight()) }) {
            assertWhole("Departs in")
            assertWhole(LocalDate.now().short())
            for (tab in listOf("Explore", "Logbook", "Search")) assertWhole(tab)
        }
    }

    @Test
    fun `the largest text fits the top of a flight`() {
        RuntimeEnvironment.setFontScale(2f)
        show(
            "flight-large-text",
            check = "Departs in",
            prepare = { m ->
                m.store.put(flight())
                m.open(Page.Flight("t1"))
            },
        ) {
            assertWhole("Departs in")
        }
    }

    @Test
    fun `aircraft profiles use local images and the map falls back for missing types`() {
        assertEquals(RadarImage.Jet, RadarImage.forType(null))
        assertEquals(RadarImage.Light, RadarImage.forType("C172"))
        assertEquals(RadarImage.Heavy, RadarImage.forType("B744"))
        assertEquals(RadarImage.Prop, RadarImage.forType("AT76"))
        for ((type, _) in Cabin.all) {
            assertNotNull(type, app.core.liveries.of(type))
        }
    }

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
    fun aircraftCard() =
        show(
            "aircraft",
            check = "Airbus A320neo",
            prepare = { m ->
                m.store.put(flight())
                m.open(Page.Flight("t1"))
            },
        ) {
            val picture =
                hasContentDescription(
                    "Side view of the Airbus A320neo in the livery of British Airways"
                )
            // The airline is looked up in the background.
            rule.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
            waitFor { rule.onAllNodes(picture).fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
            rule.onNode(picture).assertIsDisplayed()
            rule
                .onNodeWithText("Drawn as the Airbus A320, the closest model available.")
                .assertIsDisplayed()
            rule.onNode(hasText("Trips") and isSelected()).assertIsDisplayed()
        }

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
            rule.onNode(hasScrollToIndexAction()).performScrollToIndex(3)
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
            rule
                .onNode(hasScrollToIndexAction())
                .performScrollToNode(hasText("Arrival punctuality"))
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
            val list = rule.onNode(hasScrollToIndexAction())
            // Without keys the routes come first and what a key adds is told once, at the end.
            rule.onNodeWithText("Prices").assertDoesNotExist()
            list.performScrollToNode(hasText("More with a key"))
            rule.onNodeWithText("Open Google Flights").assertIsDisplayed()
            // An airline has one card, with a line for each pair of airports.
            val klm = model!!.known.value!!.filter { it.airline.icao == "KLM" }
            assertTrue(klm.size > 1)
            list.performScrollToNode(hasText("KLM"))
            rule.onAllNodesWithText("KLM").assertCountEquals(1)
            for (r in klm) rule
                .onNodeWithText("${r.from.iata}–${r.to.iata}", substring = true)
                .assertExists()
            list.performScrollToIndex(2)
        }

    @Test
    fun `a flight number is chosen first and saved with the known route`() =
        show(
            "search-number",
            check = "in Trips",
            prepare = { m ->
                m.form =
                    m.form.copy(from = m.dir.search("lisboa")[0], to = m.dir.search("london")[0])
                m.open(Page.Search)
                m.search()
                model = m
            },
        ) {
            val m = model!!
            waitFor { m.known is Load.Ok }
            val route = m.known.value!!.first()
            val number = "${route.airline.iata} ${route.numbers.first()}"
            val list = rule.onNode(hasScrollToIndexAction())
            list.performScrollToNode(hasText(number))
            rule.onAllNodesWithText(number).onFirst().performClick()
            assertTrue(m.store.data.value.flights.isEmpty())
            // The list makes room for the button that appears.
            rule.onNodeWithText("Save $number on", substring = true).performClick()
            rule.waitForIdle()
            val f = m.store.data.value.flights.single()
            assertEquals(
                listOf(number, route.from.icao, route.to.icao, m.form.out.toString()),
                listOf(f.number, f.from, f.to, f.date),
            )
            rule.onNodeWithText("Open $number in Trips").assertIsDisplayed()

            // The same flight is not saved twice, and the message can take it out again.
            rule.runOnUiThread { m.saveKnown(route, number, m.form.out) }
            rule.waitForIdle()
            assertEquals(f, m.store.data.value.flights.single())
            rule.onNodeWithText("is already saved", substring = true).assertIsDisplayed()
            rule.runOnUiThread { m.store.remove(f.id) }
            rule.waitForIdle()
            rule.onNodeWithText("Save $number on", substring = true).performClick()
            rule.onNodeWithText("Undo").performClick()
            rule.waitForIdle()
            assertTrue(m.store.data.value.flights.isEmpty())
            rule.onNodeWithText("Save $number on", substring = true).performClick()
            rule.waitForIdle()
        }

    @Test
    fun `changing cities clears the previous routes`() =
        show(
            "search-edited",
            check = "Search for a trip",
            prepare = { m ->
                m.form =
                    m.form.copy(from = m.dir.search("london")[0], to = m.dir.search("amsterdam")[0])
                m.open(Page.Search)
                m.search()
                model = m
            },
        ) {
            val m = model!!
            waitFor { m.known is Load.Ok && m.viaRoutes.isNotEmpty() }
            rule.runOnUiThread { m.form = m.form.copy(to = m.dir.search("lisboa")[0]) }
            rule.waitForIdle()
            assertTrue(m.known is Load.Idle)
            assertTrue(m.viaRoutes.isEmpty())
        }

    @Test
    fun `adults go up and down and the cabin is a menu`() =
        show(
            "search-travellers",
            check = "Business",
            prepare = { m ->
                m.tab(Page.Search)
                model = m
            },
        ) {
            val m = model!!
            rule.onNodeWithContentDescription("One adult fewer").assertIsNotEnabled()
            repeat(5) { rule.onNodeWithContentDescription("One adult more").performClick() }
            assertEquals(6, m.form.adults)
            rule.onNodeWithContentDescription("One adult more").assertIsNotEnabled()
            rule.onNodeWithContentDescription("One adult fewer").performClick()
            rule.onNodeWithContentDescription("5 adults").assertIsDisplayed()
            rule.onNodeWithText("Economy").performClick()
            rule.onNodeWithText("Business").performClick()
            assertEquals("business", m.form.cabin)
        }

    @Test
    fun `the city picker is ready to type and offers the last places`() =
        show(
            "picker-recent",
            check = "Recent",
            prepare = { m ->
                m.remember(m.dir.search("lisboa")[0])
                m.remember(m.dir.search("london")[0])
                m.tab(Page.Search)
                model = m
            },
        ) {
            rule.onNodeWithText("From").performClick()
            rule.onNode(hasSetTextAction()).assertIsFocused()
            waitFor { rule.onAllNodesWithText("Lisbon").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Lisbon").performClick()
            assertEquals("LIS", model!!.form.from!!.code)
            rule.onNodeWithText("To").performClick()
            waitFor { rule.onAllNodesWithText("London").fetchSemanticsNodes().isNotEmpty() }
        }

    @Test
    fun `a flight without details shows one prompt instead of empty cards`() =
        show(
            "flight-bare",
            check = "More with a key",
            prepare = { m ->
                m.store.put(
                    SavedFlight(
                        "t3",
                        "TP 1366",
                        "TP",
                        "TAP Air Portugal",
                        "LPPT",
                        "EGLL",
                        LocalDate.now().plusDays(9).toString(),
                    )
                )
                m.open(Page.Flight("t3"))
            },
        ) {
            val list = rule.onNode(hasScrollToIndexAction())
            list.performScrollToNode(hasText("Still to come"))
            rule
                .onNodeWithText("You can find the aircraft from the day before the flight.")
                .assertIsDisplayed()
            list.performScrollToNode(hasText("Add key"))
            rule.onAllNodesWithText("Add key").assertCountEquals(1)
            for (empty in listOf("Turbulence", "Seats", "Flight times", "Arrival punctuality")) rule
                .onNodeWithText(empty)
                .assertDoesNotExist()
        }

    @Test
    @Config(qualifiers = "w914dp-h411dp-land")
    fun `a wide window keeps the map beside the panel`() =
        show(
            "wide",
            expanded = false,
            check = "Departs in",
            prepare = { it.store.put(flight()) },
        ) {
            val trips = rule.onNode(hasText("Trips") and isSelected()).fetchSemanticsNode()
            val handle = rule.onNodeWithContentDescription("Hide panel")
            val panel = handle.fetchSemanticsNode().boundsInRoot
            val whole = rule.onRoot().fetchSemanticsNode().boundsInRoot
            assertTrue(trips.boundsInRoot.right <= panel.left)
            assertTrue(panel.right < whole.width * .6f)
            rule.onNodeWithContentDescription("Rain radar").assertIsDisplayed()
            rule.onNodeWithText("Search").assertIsDisplayed()
            handle.performClick()
            rule.onNodeWithText("Departs in", substring = true).assertIsNotDisplayed()
            rule.onNodeWithContentDescription("Show panel").performClick()
        }

    @Test
    @Config(qualifiers = "w914dp-h411dp-land")
    fun `the flight page fits a wide window`() =
        show(
            "wide-flight",
            check = "London – Amsterdam",
            prepare = { m ->
                m.store.put(flight())
                m.open(Page.Flight("t1"))
            },
        )

    @Test
    @Config(qualifiers = "w360dp-h480dp")
    fun `tapping the open tab goes back to the start of its page`() =
        show("tab-again", check = "Where from?", prepare = { it.tab(Page.Explore) }) {
            val explore = rule.onNode(hasText("Explore") and isSelected())
            rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Data sources"))
            rule.onNodeWithText("Find in the air").assertIsNotDisplayed()
            explore.performClick()
            rule.waitForIdle()
            rule.onNodeWithText("Find in the air").assertIsDisplayed()
            rule.onNodeWithContentDescription("Hide panel").assertIsDisplayed()

            // It also leaves a picker, which is not the start of the page.
            rule.onNodeWithText("See airport").performClick()
            rule.onNodeWithText("Which airport?").assertIsDisplayed()
            explore.performClick()
            rule.onNodeWithText("Which airport?").assertDoesNotExist()

            rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Data sources"))
            rule.onNodeWithText("Data sources").performClick()
            rule.onNodeWithText("AeroDataBox").assertIsDisplayed()
            rule.onNode(hasText("Search") and !isSelected()).performClick()
            rule.onNodeWithText("From").performClick()
        }

    @Test
    @Config(qualifiers = "w320dp-h700dp")
    fun `values keep apart on a narrow screen`() =
        show(
            "aircraft-narrow",
            check = "Squawk",
            prepare = { m ->
                m.select(
                    LiveAircraft(
                        hex = "400f01",
                        callsign = "BAW430",
                        reg = "G-TTNA",
                        type = "A20N",
                        pos = LatLon(51.9, 2.2),
                        altFt = 16_500,
                        onGround = false,
                        speedKt = 347.0,
                        track = 74.0,
                        climbFpm = 12_624,
                        mach = .49,
                        squawk = "6253",
                    )
                )
            },
        ) {
            fun at(text: String) = rule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot
            val gap = 12 * app.resources.displayMetrics.density
            val climb = at("12,624 ft/min")
            val others = listOf("16,500 ft", "347 kt", "74°", "0.49", "6253").map(::at)
            for (x in others.filter { it.top < climb.bottom && climb.top < it.bottom }) assertTrue(
                "$x $climb",
                x.left - climb.right >= gap || climb.left - x.right >= gap,
            )
        }

    @Test
    @Config(qualifiers = "w320dp-h700dp")
    fun `a long airport name ends in an ellipsis`() {
        var long = ""
        show(
            "flight-long-name",
            check = "BA 430",
            prepare = { m ->
                val a = m.dir.airport("KATL")!!
                long = a.name
                m.store.put(flight().copy(from = a.icao))
                m.open(Page.Flight("t1"))
            },
        ) {
            val drawn = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            rule
                .onNodeWithText(long, useUnmergedTree = true)
                .fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult]
                .action!!(drawn)
            val text = drawn.single()
            assertTrue(!text.didOverflowHeight || text.isLineEllipsized(text.lineCount - 1))
            assertFalse(text.didOverflowWidth)
        }
    }

    @Test
    fun `controls without words are labelled and large enough`() =
        show("labels", expanded = false, check = "Search for a trip") {
            rule.onNodeWithContentDescription("Turbulence warnings").performTouchInput {
                longClick()
            }
            rule.onNodeWithText("Turbulence warnings").assertExists()
            assertTrue(model == null || model!!.sigmets.isEmpty())
            rule.onNodeWithContentDescription("Hide panel").performClick()
            rule
                .onNodeWithContentDescription("Show panel")
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)
                .performClick()
            rule
                .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
                .onFirst()
                .assertExists()
        }

    @Test
    fun `the weather in words comes before the raw reports`() {
        val real = Http.client
        val metar =
            """[{"icaoId":"EGLL","temp":13,"wdir":240,"wspd":12,"visib":"6+","altim":1012,"rawOb":"METAR EGLL 251150Z 24012KT 9999 BKN014 13/10 Q1012","fltCat":"MVFR"}]"""
        Http.client =
            OkHttpClient.Builder()
                .addInterceptor {
                    val body = if ("metar" in it.request().url.toString()) metar else ""
                    Response.Builder()
                        .request(it.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(if (body.isEmpty()) 404 else 200)
                        .message("")
                        .body(body.toResponseBody())
                        .build()
                }
                .build()
        try {
            show(
                "airport",
                check = "Hide raw reports",
                prepare = { m ->
                    m.openAirport(m.dir.airport("EGLL")!!)
                    model = m
                },
            ) {
                waitFor { model!!.airportMetar is Load.Ok }
                rule.onNodeWithText("METAR EGLL", substring = true).assertDoesNotExist()
                rule.onNodeWithText("Show raw reports").performClick()
                rule.onNodeWithText("METAR EGLL", substring = true).assertExists()
            }
        } finally {
            Http.client = real
        }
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
    fun `alerts cannot be turned on without the key they need`() =
        show(
            "sources-alerts",
            check = "Alerts need an AeroDataBox key",
            prepare = { m ->
                m.store.edit { it.copy(notify = true) }
                m.open(Page.Sources)
            },
        ) {
            rule.onNode(hasScrollToIndexAction()).performScrollToNode(isToggleable())
            rule.onNode(isToggleable()).assertIsNotEnabled().assertIsOff()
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
