package pt.rasto.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.time.Duration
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

/** A line on the map between two airports. */
data class Line(val from: Airport, val to: Airport, val strong: Boolean)

data class Dot(val airport: Airport, val severity: Severity)

data class Scene(
    val aircraft: List<LiveAircraft> = emptyList(),
    val moving: Boolean = false,
    val selected: String? = null,
    val trail: Trail? = null,
    val lines: List<Line> = emptyList(),
    val dots: List<Dot> = emptyList(),
    val radar: String? = null,
    val sigmets: List<Sigmet> = emptyList(),
    val night: Boolean = true,
)

fun altitudeColor(ft: Int?, ground: Boolean) =
    when {
        ground || ft == null -> "#9B8C80"
        ft < 5000 -> "#FF7B6B"
        ft < 15000 -> "#FFB067"
        ft < 28000 -> "#F3C653"
        ft < 38000 -> "#F6E7C1"
        else -> "#94BDE0"
    }

private const val BASE = "https://tiles.openfreemap.org/styles/dark"

private fun hex(c: androidx.compose.ui.graphics.Color) =
    String.format("#%06X", c.toArgb() and 0xFFFFFF)

private fun LatLon.point(): Point = Point.fromLngLat(lon, lat)

private fun poly(ring: List<LatLon>) =
    Polygon.fromLngLats(
        listOf((if (ring.first() == ring.last()) ring else ring + ring.first()).map { it.point() })
    )

private fun fc(l: List<Feature>) = FeatureCollection.fromFeatures(l)

private fun planeBitmap(px: Int): Bitmap =
    createBitmap(px, px).also { b ->
        val p =
            PathParser.createPathFromPathData(
                "M12 2c.8 0 1.4 1.2 1.4 3v4.2l7.6 4.6v2l-7.6-2.3v4.3l2.3 1.7v1.5L12 20l-3.7 1v-1.5l2.3-1.7v-4.3L3 15.800v-2l7.6-4.6V5c0-1.800.6-3 1.4-3z"
            )
        Canvas(b).apply {
            scale(px / 24f, px / 24f)
            drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1 })
        }
    }

@Composable
fun MapLayer(
    scene: Scene,
    aim: Aim?,
    bottomInset: Int,
    hubs: List<Airport>,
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
    val view = remember {
        MapLibre.getInstance(context)
        MapView(
                context,
                MapLibreMapOptions.createFromAttributes(context)
                    .foregroundLoadColor(0xFF151A1E.toInt()),
            )
            .apply { onCreate(null) }
    }

    val owner = LocalLifecycleOwner.current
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
        view.getMapAsync { m ->
            map = m
            val d = density.density
            m.uiSettings.apply {
                isLogoEnabled = false
                isCompassEnabled = false
                isRotateGesturesEnabled = false
                isTiltGesturesEnabled = false
                attributionGravity = Gravity.TOP or Gravity.START
                setAttributionMargins((14 * d).toInt(), (44 * d).toInt(), 0, 0)
                setAttributionTintColor(Hue.muted.toArgb())
            }
            m.setMinZoomPreference(1.0)
            m.moveCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(45.0, -3.0))
                        .zoom(4.0)
                        .padding(0.0, 0.0, 0.0, bottomInset.toDouble())
                        .build()
                )
            )
            // The setStyle callback is lost when the first attempt fails, so the layers depend
            // on this listener.
            view.addOnDidFinishLoadingStyleListener {
                m.getStyle { s ->
                    if (s.getSource("aircraft") == null) dress(s, d)
                    style = s
                    m.report(report)
                }
            }
            view.addOnDidFailLoadingMapListener {
                if (style == null) {
                    trouble()
                    view.postDelayed({ if (style == null) m.setStyle(BASE) }, 4000)
                }
            }
            m.setStyle(BASE)
            m.report(report)
            m.addOnCameraIdleListener { m.report(report) }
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

    LaunchedEffect(map, aim, bottomInset > 0) {
        val m = map ?: return@LaunchedEffect
        val a = aim ?: return@LaunchedEffect
        val pad = (56 * density.density).toInt()
        if (a.points.size == 1) {
            m.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(a.points[0].lat, a.points[0].lon))
                        .zoom(a.zoom ?: 7.0)
                        .padding(0.0, 0.0, 0.0, bottomInset.toDouble())
                        .build()
                ),
                900,
            )
        } else {
            val b =
                LatLngBounds.Builder()
                    .apply { a.points.forEach { include(LatLng(it.lat, it.lon)) } }
                    .build()
            m.animateCamera(
                CameraUpdateFactory.newLatLngBounds(b, pad, pad * 2, pad, pad + bottomInset),
                900,
            )
        }
    }

    // Between updates, each aircraft moves on by its speed and heading.
    LaunchedEffect(style, scene.aircraft, scene.moving, scene.selected) {
        val s = style ?: return@LaunchedEffect
        while (isActive) {
            val data =
                withContext(Dispatchers.Default) {
                    val now = Instant.now()
                    fc(
                        scene.aircraft.map { a ->
                            val age = Duration.between(a.seenAt, now).toMillis() / 1000.0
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
                                addNumberProperty("track", a.track ?: 0.0)
                                addStringProperty("label", a.callsign)
                                addStringProperty(
                                    "c",
                                    if (a.hex == scene.selected) "#FFFFFF"
                                    else if (a.emergency != null) "#FF3B30"
                                    else altitudeColor(a.altFt, a.onGround),
                                )
                                addNumberProperty("k", if (a.hex == scene.selected) 1.5 else 1.0)
                            }
                        }
                    )
                }
            if (!s.isFullyLoaded && s !== style) return@LaunchedEffect
            s.set("aircraft", data)
            delay(if (scene.moving) 1000 else 5000)
        }
    }
    LaunchedEffect(style, scene.trail) {
        style?.set(
            "trail",
            fc(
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
            ),
        )
    }
    LaunchedEffect(style, scene.lines) {
        style?.set(
            "lines",
            fc(
                scene.lines.map { l ->
                    Feature.fromGeometry(
                            LineString.fromLngLats(
                                Geo.greatCircle(l.from.pos, l.to.pos).map { it.point() }
                            )
                        )
                        .apply { addNumberProperty("w", if (l.strong) 3.0 else 1.4) }
                }
            ),
        )
        style?.set(
            "ends",
            fc(
                scene.lines
                    .flatMap { listOf(it.from, it.to) }
                    .distinct()
                    .map { a ->
                        Feature.fromGeometry(a.pos.point()).apply {
                            addStringProperty("label", a.iata)
                        }
                    }
            ),
        )
    }
    LaunchedEffect(style, scene.dots) {
        style?.set(
            "dots",
            fc(
                scene.dots
                    .sortedBy { it.severity.rank }
                    .map { d ->
                        Feature.fromGeometry(d.airport.pos.point()).apply {
                            addStringProperty("icao", d.airport.icao)
                            addStringProperty("c", hex(d.severity.color))
                        }
                    }
            ),
        )
    }
    LaunchedEffect(style, hubs) {
        style?.set(
            "hubs",
            fc(
                hubs.map { a ->
                    Feature.fromGeometry(a.pos.point()).apply {
                        addStringProperty("icao", a.icao)
                        addStringProperty("label", a.iata)
                    }
                }
            ),
        )
    }
    LaunchedEffect(style, scene.sigmets) {
        style?.set("sigmets", fc(scene.sigmets.map { Feature.fromGeometry(poly(it.ring)) }))
    }
    LaunchedEffect(style, scene.night) {
        while (isActive) {
            style?.set(
                "night",
                fc(
                    if (scene.night) listOf(Feature.fromGeometry(poly(Geo.night(Instant.now()))))
                    else emptyList()
                ),
            )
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

val Severity.color
    get() =
        when (this) {
            Severity.MAJOR -> Hue.bad
            Severity.MINOR -> Hue.warn
            Severity.OK -> Hue.good
            Severity.UNKNOWN -> Hue.muted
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
private fun dress(s: Style, density: Float) {
    s.layers.forEach { l ->
        when (l) {
            is BackgroundLayer -> l.setProperties(backgroundColor("#2B2420"))
            is FillLayer ->
                l.setProperties(
                    when {
                        l.id == "water" -> fillColor("#151A1E")
                        "ice" in l.id || "glacier" in l.id -> fillColor("#4A4540")
                        "wood" in l.id || "park" in l.id -> fillColor("#2A2B20")
                        "aeroway" in l.id -> fillColor("#4A3F37")
                        else -> fillColor("#332B26")
                    }
                )
            is LineLayer ->
                if ("boundary" in l.id) l.setProperties(lineColor("#7A6656"))
                else if ("aeroway" in l.id) l.setProperties(lineColor("#6E5C4D"))
                else if ("water" in l.id) l.setProperties(lineColor("#151A1E"))
                else l.setProperties(lineColor("#3E342D"))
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
                    textColor(if ("water" in l.id) "#6F8596" else "#C4B09E"),
                    textHaloColor("#14110F"),
                )
            }
            else -> Unit
        }
    }
    listOf("night", "sigmets", "lines", "trail", "hubs", "dots", "ends", "aircraft").forEach {
        s.addSource(GeoJsonSource(it))
    }
    s.addImage("plane", planeBitmap((26 * density).toInt()), true)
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
            .withProperties(circleRadius(3f), circleColor("#C4B09E"), circleOpacity(.7f))
            .apply { minZoom = 5f }
    )
    s.addLayer(
        SymbolLayer("hub-names", "hubs")
            .withProperties(
                textField(get("label")),
                font,
                textSize(11f),
                textOffset(arrayOf(0f, 1f)),
                textColor("#C4B09E"),
                textHaloColor("#14110F"),
                textHaloWidth(1f),
            )
            .apply { minZoom = 6f }
    )
    s.addLayer(
        CircleLayer("dots", "dots")
            .withProperties(
                circleRadius(interpolate(linear(), zoom(), stop(1, 4f), stop(6, 7f))),
                circleColor(toColor(get("c"))),
                circleStrokeColor("#14110F"),
                circleStrokeWidth(1.5f),
            )
    )
    s.addLayer(
        SymbolLayer("aircraft", "aircraft")
            .withProperties(
                iconImage("plane"),
                iconRotate(get("track")),
                iconRotationAlignment("map"),
                iconAllowOverlap(true),
                iconIgnorePlacement(true),
                iconColor(toColor(get("c"))),
                iconHaloColor("#14110F"),
                iconHaloWidth(1f),
                iconSize(
                    interpolate(
                        linear(),
                        zoom(),
                        stop(2, product(literal(.32f), get("k"))),
                        stop(5, product(literal(.6f), get("k"))),
                        stop(9, product(literal(1f), get("k"))),
                    )
                ),
            )
    )
    s.addLayer(
        SymbolLayer("aircraft-names", "aircraft")
            .withProperties(
                textField(get("label")),
                font,
                textSize(11f),
                textOffset(arrayOf(0f, 1.6f)),
                textColor("#F8EFE6"),
                textHaloColor("#14110F"),
                textHaloWidth(1.2f),
            )
            .apply { minZoom = 7.5f }
    )
    s.addLayer(
        CircleLayer("ends", "ends")
            .withProperties(
                circleRadius(5f),
                circleColor(hex(Hue.amber)),
                circleStrokeColor("#14110F"),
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
                textHaloColor("#14110F"),
                textHaloWidth(2f),
                textAllowOverlap(true),
            )
    )
}
