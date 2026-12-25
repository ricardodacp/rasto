package pt.rasto.app.ui

import android.graphics.Bitmap
import android.graphics.RectF
import android.view.Gravity
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.*
import org.maplibre.android.style.layers.*
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.geojson.*
import pt.rasto.app.Strings
import pt.rasto.app.data.*
import pt.rasto.app.domain.*

/**
 * How much of each side of the map the panels cover, in pixels. A [notice] at the top comes and
 * goes, so it moves only a route that would end behind it.
 */
data class Covered(
    val left: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
    val notice: Int = 0,
) {
    internal val padding
        get() = doubleArrayOf(left.toDouble(), 0.0, right.toDouble(), bottom.toDouble())
}

/** A line on the map between two airports. */
data class Line(val from: Airport, val to: Airport, val strong: Boolean)

data class Dot(val airport: Airport, val severity: Severity)

data class Scene(
    val aircraft: List<LiveAircraft> = emptyList(),
    val moving: Boolean = false,
    /** The last update failed, so these positions are old. */
    val stale: Boolean = false,
    val selected: String? = null,
    val trail: Trail? = null,
    val lines: List<Line> = emptyList(),
    val dots: List<Dot> = emptyList(),
    val radar: String? = null,
    val sigmets: List<Sigmet> = emptyList(),
    val night: Boolean = true,
)

/** The colours of callsigns and trails, each from its altitude in feet up to the next one. */
val altitudeBands =
    listOf(
        0 to Color(0xFFFF7B6B),
        5000 to Color(0xFFF2D45C),
        15000 to Color(0xFFF6E7C1),
        28000 to Color(0xFFBFD9F2),
        38000 to Color(0xFF6FA8F0),
    )

fun altitudeHue(ft: Int): Color =
    (altitudeBands.lastOrNull { ft >= it.first } ?: altitudeBands.first()).second

fun altitudeColor(ft: Int?, ground: Boolean) =
    if (ground || ft == null) "#9B8C80" else hex(altitudeHue(ft))

private const val BASE = "https://tiles.openfreemap.org/styles/dark"

private fun hex(c: Color) = String.format("#%06X", c.toArgb() and 0xFFFFFF)

private fun LatLon.point(): Point = Point.fromLngLat(lon, lat)

private fun poly(ring: List<LatLon>) =
    Polygon.fromLngLats(
        listOf((if (ring.first() == ring.last()) ring else ring + ring.first()).map { it.point() })
    )

private fun fc(l: List<Feature>) = FeatureCollection.fromFeatures(l)

@Composable
fun MapLayer(
    scene: Scene,
    aim: Aim?,
    start: MapSpot?,
    covered: Covered,
    hubs: List<Airport>,
    liveries: Liveries,
    modifier: Modifier = Modifier,
    onView: (View) -> Unit,
    onAircraft: (String) -> Unit,
    onAirport: (String) -> Unit,
    onTrouble: () -> Unit = {},
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val pickAircraft by rememberUpdatedState(onAircraft)
    val pickAirport by rememberUpdatedState(onAirport)
    val report by rememberUpdatedState(onView)
    val trouble by rememberUpdatedState(onTrouble)
    val texture = supportsGlassBlur
    val view = remember {
        MapLibre.getInstance(context)
        MapView(
                context,
                MapLibreMapOptions.createFromAttributes(context)
                    // A separate SurfaceView cannot be sampled by Compose behind the glass.
                    .textureMode(texture)
                    .foregroundLoadColor(Hue.ink.toArgb()),
            )
            .apply { onCreate(null) }
    }

    val owner = LocalLifecycleOwner.current
    val active = owner.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.STARTED)
    var retryStyle by remember { mutableStateOf(false) }
    var viewport by remember { mutableStateOf<Bounds?>(null) }
    var panned by remember { mutableStateOf(false) }
    val currentlyCovered by rememberUpdatedState(covered)
    LaunchedEffect(retryStyle, active) {
        if (retryStyle && active) {
            delay(4000)
            retryStyle = false
            if (style == null) map?.setStyle(BASE)
        }
    }
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(o)
        onDispose {
            owner.lifecycle.removeObserver(o)
            view.onPause()
            view.onStop()
            view.onDestroy()
        }
    }

    LaunchedEffect(view) {
        // Decode the generic textures once, off the UI thread, independent of traffic.
        val images = withContext(Dispatchers.Default) { RadarTextures(context).generic() }
        view.getMapAsync { m ->
            map = m
            val d = density.density
            m.uiSettings.apply {
                isLogoEnabled = false
                isCompassEnabled = false
                isRotateGesturesEnabled = false
                isTiltGesturesEnabled = false
                attributionGravity = Gravity.TOP or Gravity.START
                setAttributionTintColor(Hue.muted.toArgb())
            }
            m.setMinZoomPreference(1.0)
            m.moveCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(start?.lat ?: 45.0, start?.lon ?: -3.0))
                        .zoom(start?.zoom ?: 4.0)
                        .padding(currentlyCovered.padding)
                        .build()
                )
            )
            fun reportCamera() {
                m.report {
                    viewport = it.bounds
                    report(it)
                }
            }
            // The setStyle callback is lost when the first attempt fails, so the layers depend
            // on this listener.
            view.addOnDidFinishLoadingStyleListener {
                m.getStyle { s ->
                    if (s.getSource("aircraft") == null) dress(s, images)
                    style = s
                    retryStyle = false
                    reportCamera()
                }
            }
            view.addOnDidFailLoadingMapListener {
                if (style == null) {
                    trouble()
                    retryStyle = true
                }
            }
            m.setStyle(BASE)
            reportCamera()
            m.addOnCameraMoveStartedListener {
                if (it == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) panned = true
            }
            m.addOnCameraIdleListener { reportCamera() }
            m.addOnMapClickListener { at ->
                val p = m.projection.toScreenLocation(at)
                val r = 20 * d
                val box = RectF(p.x - r, p.y - r, p.x + r, p.y + r)
                val plane =
                    m.queryRenderedFeatures(box, "aircraft").firstOrNull()?.getStringProperty("hex")
                val port =
                    if (plane == null)
                        m.queryRenderedFeatures(box, "dots", "hubs")
                            .firstOrNull()
                            ?.getStringProperty("icao")
                    else null
                plane?.let(pickAircraft)
                port?.let(pickAirport)
                plane != null || port != null
            }
        }
    }

    AndroidView({ view }, modifier)

    LaunchedEffect(map, covered) {
        val margin = (14 * density.density).toInt()
        map?.uiSettings?.setAttributionMargins(
            covered.left + margin,
            (44 * density.density).toInt(),
            covered.right + margin,
            0,
        )
    }

    // A panel resize must not replay the last "centre aircraft" after the user has panned.
    var appliedAim by remember(map) { mutableStateOf<String?>(null) }
    var fitted by remember(map) { mutableStateOf(Covered()) }
    LaunchedEffect(map, aim, covered) {
        val m = map ?: return@LaunchedEffect
        val a = aim
        // Fit a route again when the phone turns, or when a notice appears: it often comes just
        // after the route, when the wider area has no answer.
        val changed =
            covered.notice > fitted.notice ||
                covered.left != fitted.left ||
                covered.right != fitted.right
        val again = changed && !panned && (a?.points?.size ?: 0) > 1
        if (a == null || (appliedAim == a.id && !again)) {
            val current = m.cameraPosition
            if (!current.padding.contentEquals(covered.padding)) {
                m.easeCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder(current).padding(covered.padding).build()
                    ),
                    300,
                )
            }
            return@LaunchedEffect
        }
        // The map takes its new size in the next frame.
        if (appliedAim == a.id) withFrameNanos {}
        appliedAim = a.id
        fitted = covered
        panned = false
        val pad = (56 * density.density).toInt()
        if (a.points.size == 1) {
            m.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(a.points[0].lat, a.points[0].lon))
                        .zoom(a.zoom ?: 7.0)
                        .padding(covered.padding)
                        .build()
                ),
                900,
            )
        } else {
            val b =
                LatLngBounds.Builder()
                    .apply { a.points.forEach { include(LatLng(it.lat, it.lon)) } }
                    .build()
            // The map's buttons stand at the end, over what would be the last airport.
            val room = (view.width - covered.left - covered.right).coerceAtLeast(0)
            val buttons = (44 * density.density).toInt()
            val high = (view.height - covered.bottom).coerceAtLeast(0)
            val label = (36 * density.density).toInt()
            m.animateCamera(
                CameraUpdateFactory.newLatLngBounds(
                    b,
                    covered.left + minOf(pad, room / 4),
                    maxOf(pad * 2, covered.notice + label)
                        .coerceAtMost(maxOf(pad * 2, high * 2 / 3)),
                    covered.right + minOf(pad + buttons, room / 2),
                    pad + covered.bottom,
                ),
                900,
            )
        }
    }

    // Between updates, each aircraft moves on by its speed and heading.
    val region = if (scene.moving) null else viewport
    val textures = remember(style) { RadarTextures(context) }
    LaunchedEffect(style, scene.aircraft, scene.moving, scene.selected, region, active) {
        if (!active) return@LaunchedEffect
        val s = style ?: return@LaunchedEffect
        // Keep a margin for panning and projected positions. Do not rebuild GeoJSON for
        // thousands of aircraft on the other side of the globe every five seconds.
        val aircraft =
            withContext(Dispatchers.Default) {
                if (region == null) scene.aircraft
                else scene.aircraft.filter { it.hex == scene.selected || region.nearby(it.pos) }
            }
        val worn =
            withContext(Dispatchers.Default) {
                aircraft
                    .mapNotNull { a ->
                        liveries.of(a.type, Liveries.operator(a.callsign))?.let { a.hex to it }
                    }
                    .toMap()
            }
        val wanted = worn.values.toSet()
        val new = withContext(Dispatchers.Default) { textures.missing(wanted) }
        if (s !== style || !s.isFullyLoaded) return@LaunchedEffect
        textures.show(s, new, wanted)
        while (isActive) {
            val data =
                withContext(Dispatchers.Default) {
                    val now = Instant.now()
                    fc(
                        aircraft.map { a ->
                            val age = (now.toEpochMilli() - a.seenAt.toEpochMilli()) / 1000.0
                            val pos =
                                if (
                                    !a.onGround &&
                                        a.track != null &&
                                        a.speedKt != null &&
                                        age in 0.5..150.0
                                )
                                    Geo.project(a.pos, a.track, a.speedKt, age)
                                else a.pos
                            Feature.fromGeometry(pos.point()).apply {
                                addStringProperty("hex", a.hex)
                                addStringProperty(
                                    "image",
                                    worn[a.hex]?.name ?: RadarImage.forType(a.type).name,
                                )
                                addNumberProperty("track", a.track ?: 0.0)
                                addStringProperty("label", a.callsign)
                                addStringProperty(
                                    "c",
                                    if (a.emergency != null) "#FF3B30"
                                    else if (a.hex == scene.selected) "#FFB570"
                                    else altitudeColor(a.altFt, a.onGround),
                                )
                                addNumberProperty(
                                    "k",
                                    when {
                                        a.hex == scene.selected -> 1.6
                                        a.emergency != null -> 1.25
                                        else -> 1.0
                                    },
                                )
                            }
                        }
                    )
                }
            if (s !== style) return@LaunchedEffect
            s.set("aircraft", data)
            if (aircraft.isEmpty()) break
            delay(if (scene.moving) 1000 else 5000)
        }
    }
    LaunchedEffect(style, scene.stale) {
        val opacity = if (scene.stale) .4f else 1f
        style?.getLayer("aircraft")?.setProperties(iconOpacity(opacity))
        style?.getLayer("aircraft-names")?.setProperties(textOpacity(opacity))
    }
    LaunchedEffect(style, scene.trail) {
        style?.features("trail") {
            scene.trail
                ?.let { t ->
                    t.points.zip(t.altitudesFt).zipWithNext { a, b ->
                        Feature.fromGeometry(
                                LineString.fromLngLats(listOf(a.first.point(), b.first.point()))
                            )
                            .apply { addStringProperty("c", altitudeColor(b.second, false)) }
                    }
                }
                .orEmpty()
        }
    }
    LaunchedEffect(style, scene.lines) {
        style?.features("lines") {
            scene.lines.map { l ->
                Feature.fromGeometry(
                        LineString.fromLngLats(
                            Geo.greatCircle(l.from.pos, l.to.pos).map { it.point() }
                        )
                    )
                    .apply { addNumberProperty("w", if (l.strong) 3.0 else 1.4) }
            }
        }
        style?.features("ends") {
            scene.lines
                .flatMap { listOf(it.from, it.to) }
                .distinct()
                .map { a ->
                    Feature.fromGeometry(a.pos.point()).apply {
                        addStringProperty("label", a.iata)
                    }
                }
        }
    }
    LaunchedEffect(style, scene.dots) {
        style?.features("dots") {
            scene.dots
                .sortedBy { it.severity.rank }
                .map { d ->
                    Feature.fromGeometry(d.airport.pos.point()).apply {
                        addStringProperty("icao", d.airport.icao)
                        addStringProperty("c", hex(d.severity.color))
                    }
                }
        }
    }
    LaunchedEffect(style, hubs) {
        style?.features("hubs") {
            hubs.map { a ->
                Feature.fromGeometry(a.pos.point()).apply {
                    addStringProperty("icao", a.icao)
                    addStringProperty("label", a.iata)
                }
            }
        }
    }
    LaunchedEffect(style, scene.sigmets) {
        style?.features("sigmets") { scene.sigmets.map { Feature.fromGeometry(poly(it.ring)) } }
    }
    LaunchedEffect(style, scene.night, active) {
        if (!active || style == null) return@LaunchedEffect
        while (isActive) {
            style?.set(
                "night",
                fc(
                    if (scene.night) listOf(Feature.fromGeometry(poly(Geo.night(Instant.now()))))
                    else emptyList()
                ),
            )
            if (!scene.night) break
            delay(60_000)
        }
    }
    LaunchedEffect(style, scene.radar) {
        val s = style ?: return@LaunchedEffect
        s.removeLayer("radar")
        s.removeSource("radar")
        scene.radar?.let { url ->
            // The public RainViewer service only has tiles up to zoom 7.
            s.addSource(
                RasterSource(
                    "radar",
                    TileSet("2.1.0", url).apply {
                        maxZoom = 7f
                        attribution = "RainViewer"
                    },
                    256,
                )
            )
            s.addLayerBelow(
                RasterLayer("radar", "radar").withProperties(rasterOpacity(.6f)),
                "lines",
            )
        }
    }
}

/** Extend the visible area by half a screen, including across the antimeridian. */
internal fun Bounds.nearby(pos: LatLon): Boolean {
    val margin = ((north - south) / 2).coerceAtLeast(1.0)
    if (pos.lat < south - margin || pos.lat > north + margin) return false
    val span = if (east < west) east + 360 - west else east - west
    if (span >= 180 || span <= 0) return true
    val dx = ((pos.lon - west) % 360 + 360) % 360
    val pad = (span / 2).coerceAtLeast(1.0)
    return dx <= span + pad || dx >= 360 - pad
}

val Severity.color
    get() =
        when (this) {
            Severity.MAJOR -> Hue.bad
            Severity.MINOR -> Hue.warn
            Severity.OK -> Hue.good
            Severity.UNKNOWN -> Hue.muted
        }

/** Construct geometry off the UI thread, then publish to MapLibre on the main thread. */
private suspend fun Style.features(id: String, build: () -> List<Feature>) {
    set(id, withContext(Dispatchers.Default) { fc(build()) })
}

private fun Style.set(id: String, data: FeatureCollection) {
    if (isFullyLoaded) getSourceAs<GeoJsonSource>(id)?.setGeoJson(data)
}

private fun MapLibreMap.report(to: (View) -> Unit) {
    val b = projection.visibleRegion.latLngBounds
    val c = cameraPosition.target ?: return
    to(
        View(
            LatLon(c.latitude, c.longitude),
            Bounds(b.latitudeSouth, b.longitudeWest, b.latitudeNorth, b.longitudeEast),
            cameraPosition.zoom,
        )
    )
}

/** Gives the base map Rasto's colours and creates the app's layers. */
private fun dress(s: Style, images: Map<String, Bitmap>) {
    s.layers.forEach { l ->
        when (l) {
            is BackgroundLayer -> l.setProperties(backgroundColor("#1D324B"))
            is FillLayer ->
                l.setProperties(
                    when {
                        l.id == "water" -> fillColor("#09192D")
                        "ice" in l.id || "glacier" in l.id -> fillColor("#3F536A")
                        "wood" in l.id || "park" in l.id -> fillColor("#18394A")
                        "aeroway" in l.id -> fillColor("#415976")
                        else -> fillColor("#233953")
                    }
                )
            is LineLayer ->
                if ("boundary" in l.id) l.setProperties(lineColor("#556F91"))
                else if ("aeroway" in l.id) l.setProperties(lineColor("#627D9B"))
                else if ("water" in l.id) l.setProperties(lineColor("#09192D"))
                else l.setProperties(lineColor("#2D4864"))
            is SymbolLayer -> {
                if (l.id.startsWith("place") || l.id.startsWith("water_name"))
                    l.setProperties(
                        textField(
                            coalesce(
                                get("name:${Strings.locale.language}"),
                                get("name:latin"),
                                get("name"),
                            )
                        )
                    )
                l.setProperties(
                    textColor(if ("water" in l.id) "#7099BC" else "#B4CBE0"),
                    textHaloColor(hex(Hue.ink)),
                )
            }
            else -> Unit
        }
    }
    listOf("night", "sigmets", "lines", "trail", "hubs", "dots", "ends", "aircraft").forEach {
        s.addSource(GeoJsonSource(it))
    }
    images.forEach { (name, bitmap) -> s.addImage(name, bitmap) }
    val font = textFont(arrayOf("Noto Sans Regular"))
    s.addLayer(
        FillLayer("night", "night")
            .withProperties(fillColor("#000000"), fillOpacity(.28f), fillAntialias(false))
    )
    s.addLayer(
        FillLayer("sigmets", "sigmets")
            .withProperties(
                fillColor(hex(Hue.warn)),
                fillOpacity(.18f),
                fillOutlineColor(hex(Hue.warn)),
            )
    )
    s.addLayer(
        LineLayer("lines", "lines")
            .withProperties(
                lineColor(hex(Hue.amber)),
                lineWidth(get("w")),
                lineOpacity(.9f),
                lineCap("round"),
                lineJoin("round"),
            )
    )
    s.addLayer(
        LineLayer("trail", "trail")
            .withProperties(lineColor(toColor(get("c"))), lineWidth(3f), lineCap("round"))
    )
    s.addLayer(
        CircleLayer("hubs", "hubs")
            .withProperties(circleRadius(3f), circleColor("#B4CBE0"), circleOpacity(.7f))
            .apply { minZoom = 5f }
    )
    s.addLayer(
        SymbolLayer("hub-names", "hubs")
            .withProperties(
                textField(get("label")),
                font,
                textSize(11f),
                textOffset(arrayOf(0f, 1f)),
                textColor("#B4CBE0"),
                textHaloColor(hex(Hue.ink)),
                textHaloWidth(1f),
            )
            .apply { minZoom = 6f }
    )
    s.addLayer(
        CircleLayer("dots", "dots")
            .withProperties(
                circleRadius(interpolate(linear(), zoom(), stop(1, 4f), stop(6, 7f))),
                circleColor(toColor(get("c"))),
                circleStrokeColor(hex(Hue.ink)),
                circleStrokeWidth(1.5f),
            )
    )
    // Use the same zoom stops for the radius in dp, icon scale and label offset in em.
    fun aircraftRadius(unit: Float, gap: Float = 0f) =
        interpolate(
            linear(),
            zoom(),
            stop(2, sum(product(literal(4f * unit), get("k")), literal(gap))),
            stop(5, sum(product(literal(7f * unit), get("k")), literal(gap))),
            stop(9, sum(product(literal(16f * unit), get("k")), literal(gap))),
            stop(14, sum(product(literal(28f * unit), get("k")), literal(gap))),
        )
    // Only the selection and emergency flights have rings. Altitude colours remain
    // on callsigns and trails without covering busy parts of the map.
    s.addLayer(
        CircleLayer("aircraft-halo", "aircraft")
            .withFilter(gt(get("k"), literal(1f)))
            .withProperties(
                circleColor(toColor(get("c"))),
                circleRadius(aircraftRadius(1f)),
                circleOpacity(.16f),
                circleStrokeColor(toColor(get("c"))),
                circleStrokeWidth(2f),
            )
    )
    s.addLayer(
        SymbolLayer("aircraft", "aircraft")
            .withProperties(
                iconImage(get("image")),
                symbolSortKey(get("k")),
                iconRotate(get("track")),
                iconRotationAlignment("map"),
                iconAllowOverlap(true),
                iconIgnorePlacement(true),
                iconSize(aircraftRadius(1f / 32f)),
            )
    )
    s.addLayer(
        SymbolLayer("aircraft-names", "aircraft")
            .withProperties(
                textField(get("label")),
                font,
                textSize(11f),
                textAnchor("top"),
                textRadialOffset(aircraftRadius(1f / 11f, gap = .45f)),
                textColor(toColor(get("c"))),
                textHaloColor(hex(Hue.ink)),
                textHaloWidth(1.2f),
            )
            .apply { minZoom = 7.5f }
    )
    s.addLayer(
        CircleLayer("ends", "ends")
            .withProperties(
                circleRadius(5f),
                circleColor(hex(Hue.amber)),
                circleStrokeColor(hex(Hue.ink)),
                circleStrokeWidth(2f),
            )
    )
    s.addLayer(
        SymbolLayer("end-names", "ends")
            .withProperties(
                textField(get("label")),
                font,
                textSize(14f),
                textOffset(arrayOf(0f, -1.3f)),
                textColor(hex(Hue.amber)),
                textHaloColor(hex(Hue.ink)),
                textHaloWidth(2f),
                textAllowOverlap(true),
            )
    )
}
