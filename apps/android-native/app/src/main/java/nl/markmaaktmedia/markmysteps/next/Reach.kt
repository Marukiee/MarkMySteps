package nl.markmaaktmedia.markmysteps.next

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/*
 * How far the trip would have taken you in one straight line (Mark, December 2026). A tap on the kilometres under
 * the cover opens this page the way any page opens. The trip's own route straightens out into one great circle from
 * where it started, toward the place furthest from there and exactly as long as the trip; the map zooms out; then
 * the line sweeps round once like the leg of a pair of compasses and its tip draws the circle of every place the
 * same distance could have reached. Well-known cities close to that circle get a label.
 *
 * On a flat map, like the trip's own: on a globe a circle of thousands of kilometres hugs the edge and looks like
 * nearly the whole earth (Mark). Drawn here rather than with MapLibre, so line, circle and camera move as one.
 * Longer than half the earth round, every place is in reach: then the line simply goes round, lap after lap.
 */

private const val EARTH_KM = 6371.0
private const val ROUND_KM = 40075.0
private const val DEG = PI / 180.0
private const val MAX_LAT = 85.0
/** Lines stop short of the poles, where a flat map stretches them out of all proportion. */
private val PEN_Y = mercY(84.0)
private val TOP_Y = mercY(MAX_LAT)
private val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val Standard = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

/**
 * A city trip: every place slept at lies within [SPREAD_KM] of the main one (the one with the most nights), and home,
 * the first home airport, at least [HOME_KM] away. What it is worth then is how far it is from home, not the few
 * kilometres walked there (Mark, 13 Dec 2026): the km tile says "km van huis" and this page draws the line from home.
 * A day trip out of town (Sintra from Lisbon) is no stop of its own, so it keeps a city trip one.
 */
internal object CityTrip {
    private const val SPREAD_KM = 60.0
    private const val HOME_KM = 100.0

    class City(val name: String, val at: LonLat, val km: Int)

    fun of(trip: Trip): City? {
        val main = trip.stops.maxByOrNull { it.nights } ?: return null
        if (trip.stops.any { kmBetween(main.at, it.at) > SPREAD_KM }) return null
        val km = kmBetween(AirportPref.home, main.at)
        return if (km < HOME_KM) null else City(main.name, main.at, km.roundToInt())
    }
}

/** Test only (dry run): pretend the trip was this many kilometres, to see a long or short one. */
internal object ReachDebug { var km: Int? = null }

/** A place on the circle: its name, where the line would end there, the way to it, its flag and the line under it. */
internal class ReachSpot(val name: String, val at: LonLat, val bearing: Double, val code: String?, val sub: String?)

/** What the straight line works out to, for one trip. */
internal class ReachPlan(
    val km: Int,
    val start: LonLat,
    /** Compass direction of the line, in degrees from north. */
    val bearing: Double,
    /** The line's length as an angle on the globe, in radians. */
    val theta: Double,
    /** The route, evenly spaced, and where each of its points lands on the straight line. */
    val from: List<LonLat>,
    val to: List<LonLat>,
    val end: LonLat,
    val startName: String?,
    /** Where the line ends: a city, a country or a sea, and under it how far that is from a city people know. */
    val endTitle: String,
    val endSub: String?,
    /** The country the line ends in, for its flag. */
    val endCode: String?,
    /** Well-known cities about as far from the start as the line is long, on the circle in their direction. */
    val cities: List<ReachSpot>,
    /** A city trip: the line runs from home to the city, as long as it is from home (see [CityTrip]). */
    val fromHome: Boolean = false,
) {
    /** Where the line ends first, then the cities: tapping one turns the line to it. */
    val spots: List<ReachSpot> get() = listOf(ReachSpot(endTitle, end, bearing, endCode, endSub)) + cities
    /** Past half the earth round, the circle is everything: no circle, the line goes round instead. */
    val everywhere get() = theta >= PI
    val laps get() = km / ROUND_KM
    /** Round the world: a dot runs the line, a little longer for more laps. */
    val runSeconds get() = (laps * 1.2).coerceIn(1.5, 4.0).toFloat()
    /** When the map gets to where the line ends (seconds into the story). */
    val endAt get() = if (everywhere) 1.95f + runSeconds else 3.45f
}

internal fun destination(from: LonLat, bearingDeg: Double, theta: Double): LonLat {
    val l1 = from.first * DEG
    val p1 = from.second * DEG
    val b = bearingDeg * DEG
    val p2 = asin((sin(p1) * cos(theta) + cos(p1) * sin(theta) * cos(b)).coerceIn(-1.0, 1.0))
    val l2 = l1 + atan2(sin(b) * sin(theta) * cos(p1), cos(theta) - sin(p1) * sin(p2))
    return wrap180(l2 / DEG) to p2 / DEG
}

/**
 * How far the line turns from one place to the next, in degrees. The short way round, unless that swings it over the
 * pole on the start's side while it reaches up there: the flat map stretches that without end, so the line seemed to
 * grow and its tip left the map (Mark). Then it goes the other way, along the circle past the places on the map.
 */
internal fun reachTurn(plan: ReachPlan, from: Double, to: Double): Double {
    val turn = wrap180(to - from)
    val lat = plan.start.second
    if (plan.theta / DEG + abs(lat) < 75.0) return turn
    val pole = wrap180((if (lat >= 0) 0.0 else 180.0) - from)
    val crosses = if (turn > 0) pole > 0 && pole < turn else pole < 0 && pole > turn
    return if (crosses) turn - 360.0 * kotlin.math.sign(turn) else turn
}

internal fun bearingTo(a: LonLat, b: LonLat): Double {
    val p1 = a.second * DEG
    val p2 = b.second * DEG
    val dl = (b.first - a.first) * DEG
    return atan2(sin(dl) * cos(p2), cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)) / DEG
}

private fun wrap180(d: Double): Double = ((d % 360.0) + 540.0) % 360.0 - 180.0

private fun mercY(lat: Double): Double {
    val f = lat.coerceIn(-MAX_LAT, MAX_LAT) * DEG
    return ln(tan(PI / 4 + f / 2)) / (2 * PI)
}

private fun unit(p: LonLat): DoubleArray {
    val l = p.first * DEG
    val f = p.second * DEG
    return doubleArrayOf(cos(f) * cos(l), cos(f) * sin(l), sin(f))
}

private fun lonLatOf(v: DoubleArray): LonLat = atan2(v[1], v[0]) / DEG to atan2(v[2], sqrt(v[0] * v[0] + v[1] * v[1])) / DEG

/** The point [t] of the way from [a] to [b] along the globe. */
private fun slerp(a: DoubleArray, b: DoubleArray, t: Double): DoubleArray {
    val dot = (a[0] * b[0] + a[1] * b[1] + a[2] * b[2]).coerceIn(-1.0, 1.0)
    val w = kotlin.math.acos(dot)
    if (w < 1e-9) return a
    val s = sin(w)
    if (s < 1e-6) {
        // Almost opposite: go straight through, then push back out to the surface.
        val x = a[0] + (b[0] - a[0]) * t; val y = a[1] + (b[1] - a[1]) * t; val z = a[2] + (b[2] - a[2]) * t
        val n = max(1e-9, sqrt(x * x + y * y + z * z))
        return doubleArrayOf(x / n, y / n, z / n)
    }
    val k1 = sin((1 - t) * w) / s
    val k2 = sin(t * w) / s
    return doubleArrayOf(k1 * a[0] + k2 * b[0], k1 * a[1] + k2 * b[1], k1 * a[2] + k2 * b[2])
}

private fun kmBetween(a: LonLat, b: LonLat) = angle(a, b) * DEG * EARTH_KM

/**
 * How far off a place may lie and still count as where the line ends or as on the circle: 2.5% of the distance, at
 * least 15 km and at most 150 (Mark: 170 km off on a 500 km trip is too much). Fewer cities, then, but each one really that far.
 */
internal fun reachTol(km: Double) = (km * 0.025).coerceIn(15.0, 150.0)

private fun groupKm(km: Double) = "%,d".format(Lang.locale, ((km / 10).roundToInt() * 10))

/*
 * Cities people know, to name the places near the circle and where the line ends. Airports are too many and too
 * small for that ("Cat Hill"), so a short list by hand: name, latitude, longitude.
 */
private val Known: List<Pair<String, LonLat>> by lazy {
    """
    Londen|51.507|-0.128;Parijs|48.857|2.352;Madrid|40.417|-3.704;Lissabon|38.722|-9.139;Rome|41.902|12.496;Berlijn|52.520|13.405
    Wenen|48.208|16.373;Praag|50.075|14.438;Warschau|52.230|21.012;Stockholm|59.329|18.069;Oslo|59.914|10.752;Kopenhagen|55.676|12.568
    Helsinki|60.170|24.938;Dublin|53.350|-6.260;Edinburgh|55.953|-3.189;Reykjavik|64.147|-21.943;Athene|37.984|23.728;Istanbul|41.008|28.978
    Boedapest|47.498|19.040;Boekarest|44.427|26.103;Kyiv|50.450|30.523;Moskou|55.756|37.617;Sint-Petersburg|59.931|30.360;Barcelona|41.385|2.173
    Milaan|45.464|9.190;Amsterdam|52.370|4.895;Brussel|50.850|4.352;Zürich|47.377|8.541;Sevilla|37.389|-5.984;Murmansk|68.970|33.075
    Tromsø|69.649|18.956;Marrakesh|31.630|-7.990;Casablanca|33.573|-7.590;Tunis|36.806|10.181;Algiers|36.754|3.059;Caïro|30.044|31.236
    Dakar|14.716|-17.467;Accra|5.604|-0.187;Lagos|6.524|3.379;Kinshasa|-4.441|15.266;Luanda|-8.839|13.289;Nairobi|-1.292|36.822
    Addis Abeba|9.030|38.740;Kampala|0.348|32.582;Dar es Salaam|-6.792|39.208;Zanzibar|-6.165|39.199;Johannesburg|-26.204|28.047
    Kaapstad|-33.925|18.424;Windhoek|-22.560|17.066;Antananarivo|-18.879|47.508;Khartoem|15.501|32.560;Timboektoe|16.766|-3.003
    Praia|14.933|-23.513;Las Palmas|28.124|-15.430;Port Louis|-20.161|57.499;Harare|-17.829|31.052;Maputo|-25.969|32.573
    Jeruzalem|31.769|35.216;Beiroet|33.894|35.502;Riyad|24.713|46.675;Dubai|25.205|55.271;Doha|25.285|51.531;Teheran|35.689|51.389
    Bagdad|33.315|44.366;Bakoe|40.409|49.867;Tbilisi|41.715|44.827;Tasjkent|41.299|69.240;Almaty|43.222|76.851;Kabul|34.555|69.207
    Karachi|24.861|67.010;Delhi|28.614|77.209;Mumbai|19.076|72.878;Bangalore|12.972|77.595;Chennai|13.083|80.270;Kolkata|22.573|88.364
    Colombo|6.927|79.861;Malé|4.175|73.509;Kathmandu|27.717|85.324;Dhaka|23.810|90.413;Bangkok|13.756|100.502;Hanoi|21.028|105.854
    Ho Chi Minhstad|10.823|106.630;Kuala Lumpur|3.139|101.687;Singapore|1.352|103.820;Jakarta|-6.209|106.846;Bali|-8.650|115.217
    Manilla|14.600|120.984;Hongkong|22.320|114.170;Taipei|25.033|121.565;Shanghai|31.230|121.474;Peking|39.904|116.407;Seoul|37.567|126.978
    Tokio|35.676|139.650;Ulaanbaatar|47.886|106.906;Novosibirsk|55.008|82.935;Irkoetsk|52.287|104.305;Jakoetsk|62.035|129.676
    Vladivostok|43.115|131.886;Jekaterinenburg|56.838|60.597;Lhasa|29.652|91.172;Chengdu|30.573|104.066;Perth|-31.950|115.860
    Darwin|-12.463|130.842;Sydney|-33.869|151.209;Melbourne|-37.814|144.963;Brisbane|-27.470|153.026;Auckland|-36.848|174.763
    Christchurch|-43.532|172.636;Port Moresby|-9.443|147.180;Fiji|-18.124|178.450;Tahiti|-17.535|-149.570;Honolulu|21.307|-157.858
    Guam|13.444|144.794;New York|40.713|-74.006;Washington|38.907|-77.037;Boston|42.360|-71.059;Chicago|41.878|-87.630
    Toronto|43.653|-79.383;Montreal|45.502|-73.567;Atlanta|33.749|-84.388;Miami|25.762|-80.192;Houston|29.760|-95.370
    Dallas|32.777|-96.797;Denver|39.739|-104.990;Las Vegas|36.170|-115.140;Los Angeles|34.052|-118.244;San Francisco|37.775|-122.419
    Seattle|47.606|-122.332;Vancouver|49.283|-123.121;Calgary|51.045|-114.072;Anchorage|61.218|-149.900;Mexico-Stad|19.433|-99.133
    Cancún|21.162|-86.851;Havana|23.114|-82.367;Curaçao|12.110|-68.932;Panama-Stad|8.983|-79.517;Bogotá|4.711|-74.072
    Caracas|10.481|-66.904;Quito|-0.180|-78.468;Lima|-12.046|-77.043;La Paz|-16.490|-68.119;Santiago|-33.449|-70.669
    Buenos Aires|-34.604|-58.382;Montevideo|-34.901|-56.164;São Paulo|-23.551|-46.633;Rio de Janeiro|-22.907|-43.173
    Salvador|-12.978|-38.501;Recife|-8.048|-34.877;Manaus|-3.119|-60.022;Paramaribo|5.852|-55.204;Nuuk|64.181|-51.694
    Ushuaia|-54.801|-68.303;Paaseiland|-27.113|-109.350;Bermuda|32.299|-64.790;Azoren|37.741|-25.676;Longyearbyen|78.223|15.627
    Iqaluit|63.749|-68.522;New Orleans|29.951|-90.072;Halifax|44.649|-63.575;St. John's|47.562|-52.713;Kaapverdië|16.000|-24.000
    Rotterdam|51.922|4.479;Antwerpen|51.219|4.402;Gent|51.054|3.717;Brugge|51.209|3.225;Luik|50.633|5.567;Luxemburg|49.612|6.130
    Keulen|50.938|6.960;Düsseldorf|51.227|6.773;Aken|50.776|6.084;Hamburg|53.551|9.994;Bremen|53.079|8.802;Hannover|52.376|9.732
    Frankfurt|50.110|8.682;Stuttgart|48.776|9.183;München|48.137|11.576;Neurenberg|49.452|11.077;Dresden|51.050|13.738;Leipzig|51.340|12.375
    Kiel|54.323|10.123;Rostock|54.092|12.099;Freiburg|47.999|7.842;Straatsburg|48.573|7.752;Lille|50.629|3.057;Calais|50.951|1.858
    Reims|49.258|4.032;Rouen|49.443|1.099;Rennes|48.117|-1.678;Nantes|47.218|-1.554;Tours|47.394|0.685;Dijon|47.322|5.041
    Lyon|45.764|4.836;Grenoble|45.188|5.724;Bordeaux|44.838|-0.579;Toulouse|43.605|1.444;Montpellier|43.611|3.877;Marseille|43.296|5.370
    Nice|43.710|7.262;Monaco|43.738|7.425;Biarritz|43.483|-1.559;Perpignan|42.699|2.895;Andorra|42.507|1.522;Ajaccio|41.919|8.739
    Genève|46.204|6.143;Bern|46.948|7.447;Bazel|47.560|7.589;Innsbruck|47.269|11.404;Salzburg|47.810|13.055;Graz|47.071|15.440
    Linz|48.306|14.286;Turijn|45.070|7.687;Genua|44.405|8.946;Verona|45.438|10.992;Venetië|45.441|12.316;Bologna|44.494|11.343
    Florence|43.770|11.256;Pisa|43.723|10.402;Napels|40.852|14.268;Bari|41.117|16.872;Palermo|38.116|13.361;Catania|37.502|15.087
    Cagliari|39.223|9.122;Valletta|35.899|14.514;Valencia|39.470|-0.376;Málaga|36.721|-4.421;Granada|37.177|-3.599;Bilbao|43.263|-2.935
    Zaragoza|41.649|-0.889;Alicante|38.345|-0.481;Palma|39.570|2.650;Ibiza|38.907|1.421;Santiago de Compostela|42.878|-8.545;Porto|41.158|-8.629
    Faro|37.019|-7.930;Gibraltar|36.140|-5.354;Tenerife|28.469|-16.255;Funchal|32.650|-16.908;Manchester|53.481|-2.243;Liverpool|53.408|-2.991
    Birmingham|52.486|-1.890;Newcastle|54.978|-1.618;Glasgow|55.864|-4.252;Inverness|57.478|-4.225;Cardiff|51.481|-3.179;Belfast|54.597|-5.930
    Cork|51.898|-8.470;Galway|53.271|-9.057;Tórshavn|62.009|-6.772;Bergen|60.391|5.322;Stavanger|58.970|5.733;Trondheim|63.430|10.395
    Bodø|67.280|14.405;Göteborg|57.709|11.975;Malmö|55.605|13.004;Kiruna|67.856|20.225;Aarhus|56.163|10.204;Odense|55.403|10.402
    Turku|60.452|22.267;Tampere|61.498|23.761;Rovaniemi|66.503|25.729;Tallinn|59.437|24.754;Riga|56.950|24.105;Vilnius|54.687|25.280
    Gdańsk|54.352|18.647;Poznań|52.406|16.925;Wrocław|51.108|17.039;Krakau|50.065|19.945;Brno|49.195|16.607;Bratislava|48.149|17.107
    Ljubljana|46.056|14.506;Zagreb|45.815|15.982;Split|43.508|16.440;Dubrovnik|42.650|18.094;Sarajevo|43.856|18.413;Belgrado|44.787|20.457
    Podgorica|42.441|19.263;Tirana|41.328|19.819;Skopje|41.998|21.425;Sofia|42.698|23.322;Thessaloniki|40.640|22.944;Heraklion|35.339|25.144
    Rhodos|36.434|28.217;Korfoe|39.624|19.922;Nicosia|35.186|33.382;Antalya|36.897|30.713;Izmir|38.424|27.143;Ankara|39.934|32.860
    Lviv|49.839|24.030;Odesa|46.482|30.723;Charkiv|49.994|36.230;Chisinau|47.011|28.864;Minsk|53.904|27.562;Kazan|55.796|49.106
    Sotsji|43.585|39.723;Archangelsk|64.540|40.540;Jerevan|40.179|44.499;Samarkand|39.654|66.975;Bisjkek|42.875|74.570;Asjchabad|37.960|58.326
    Tanger|35.759|-5.834;Fez|34.033|-5.000;Agadir|30.427|-9.598;Tripoli|32.887|13.191;Alexandrië|31.200|29.918;Luxor|25.687|32.640
    Hurghada|27.258|33.812;Abuja|9.077|7.399;Bamako|12.639|-8.003;Abidjan|5.360|-4.008;Nouakchott|18.079|-15.965;Kigali|-1.950|30.059
    Mombasa|-4.043|39.668;Lusaka|-15.387|28.322;Durban|-29.858|31.022;Mogadishu|2.047|45.318;Djibouti|11.589|43.145;Victoria|-4.620|55.455
    Saint-Denis|-20.882|55.450;Amman|31.954|35.911;Damascus|33.514|36.277;Tel Aviv|32.085|34.782;Muscat|23.588|58.383;Abu Dhabi|24.454|54.377
    Koeweit|29.376|47.977;Jeddah|21.486|39.193;Islamabad|33.684|73.048;Lahore|31.520|74.359;Jaipur|26.912|75.787;Goa|15.491|73.828
    Hyderabad|17.385|78.487;Yangon|16.840|96.173;Phnom Penh|11.556|104.928;Vientiane|17.975|102.633;Chiang Mai|18.788|98.985;Phuket|7.880|98.392
    Penang|5.414|100.330;Cebu|10.316|123.885;Yogyakarta|-7.796|110.369;Guangzhou|23.129|113.264;Xi'an|34.341|108.940;Kunming|25.039|102.718
    Harbin|45.803|126.535;Busan|35.180|129.076;Osaka|34.694|135.502;Kyoto|35.012|135.768;Sapporo|43.062|141.354;Okinawa|26.212|127.681
    Macau|22.199|113.544;Ürümqi|43.825|87.617;Omsk|54.989|73.368;Krasnojarsk|56.015|92.893;Petropavlovsk|53.025|158.650;Magadan|59.568|150.808
    Adelaide|-34.929|138.601;Canberra|-35.281|149.129;Hobart|-42.882|147.327;Cairns|-16.919|145.771;Alice Springs|-23.698|133.881;Wellington|-41.286|174.776
    Queenstown|-45.031|168.663;Nouméa|-22.276|166.458;Apia|-13.834|-171.770;Rarotonga|-21.237|-159.778;Philadelphia|39.953|-75.165;Detroit|42.331|-83.046
    Minneapolis|44.978|-93.265;Nashville|36.163|-86.781;Orlando|28.538|-81.379;Austin|30.267|-97.743;Phoenix|33.448|-112.074;Salt Lake City|40.761|-111.891
    San Diego|32.716|-117.161;Portland|45.515|-122.679;Ottawa|45.421|-75.697;Quebec|46.813|-71.208;Winnipeg|49.895|-97.138;Edmonton|53.546|-113.494
    Yellowknife|62.454|-114.372;Whitehorse|60.721|-135.057;Fairbanks|64.838|-147.716;Guadalajara|20.659|-103.349;Monterrey|25.686|-100.316;Guatemala-Stad|14.634|-90.507
    San José|9.928|-84.091;Kingston|17.971|-76.793;Santo Domingo|18.486|-69.931;San Juan|18.466|-66.106;Nassau|25.048|-77.355;Aruba|12.520|-70.035
    Barbados|13.098|-59.616;Trinidad|10.660|-61.508;Martinique|14.616|-61.059;Medellín|6.244|-75.581;Cartagena|10.391|-75.479;Guayaquil|-2.170|-79.922
    Galápagos|-0.743|-90.313;Cusco|-13.532|-71.967;Asunción|-25.264|-57.576;Mendoza|-32.889|-68.845;Bariloche|-41.133|-71.310;Punta Arenas|-53.164|-70.917
    Brasília|-15.794|-47.882;Belo Horizonte|-19.917|-43.935;Fortaleza|-3.732|-38.527;Belém|-1.456|-48.490;Porto Alegre|-30.035|-51.218;Florianópolis|-27.595|-48.548
    Georgetown|6.801|-58.155;Cayenne|4.922|-52.313;Stanley|-51.697|-57.852;Ilulissat|69.217|-51.100;Sint-Helena|-15.965|-5.711;Tristan da Cunha|-37.067|-12.311
    """.trimIndent().split(';', '\n').mapNotNull { e ->
        val f = e.trim().split('|')
        if (f.size != 3) null else f[0] to (f[2].toDouble() to f[1].toDouble())
    }
}

/** Seas by rough boxes: enough to say where out on the water a line ends. */
private fun seaAt(lon: Double, lat: Double): String {
    val atlanticWest = when { lat < -55 -> -65.0; lat < 8 -> -70.0; lat < 18 -> -84.0; lat < 31 -> -98.0; else -> -100.0 }
    return when {
        lat > 66 -> "Noordelijke IJszee"
        lat < -60 -> "Zuidelijke Oceaan"
        lat in 30.0..46.0 && lon in -6.0..36.5 -> "Middellandse Zee"
        lat in 40.5..47.0 && lon in 27.0..42.0 -> "Zwarte Zee"
        lat in 53.5..66.0 && lon in 9.5..30.5 -> "Oostzee"
        lat in 51.0..61.0 && lon in -4.0..9.5 -> "Noordzee"
        lat in 18.0..31.0 && lon in -98.0..-81.0 -> "Golf van Mexico"
        lat in 8.0..18.0 && lon in atlanticWest..-60.0 -> "Caribische Zee"
        lat in 12.0..30.0 && lon in 32.0..43.5 -> "Rode Zee"
        lat in 24.0..30.5 && lon in 47.5..56.5 -> "Perzische Golf"
        lon in atlanticWest..20.0 -> "Atlantische Oceaan"
        lat in 0.0..23.0 && lon in 105.0..121.0 -> "Zuid-Chinese Zee"
        lat < 30 && lon in 20.0..120.0 -> "Indische Oceaan"
        lat < -10 && lon in 120.0..147.0 -> "Indische Oceaan"
        else -> "Stille Oceaan"
    }
}

private class ReachCountry(val code: String, val polys: List<List<DoubleArray>>)

private var reachCountries: List<ReachCountry>? = null

private fun countries(context: Context): List<ReachCountry> = reachCountries ?: run {
    val all = JSONArray(context.assets.open("countries110.json").bufferedReader().use { it.readText() })
    List(all.length()) { i ->
        val o = all.getJSONObject(i)
        val p = o.getJSONArray("p")
        ReachCountry(o.getString("c"), List(p.length()) { j ->
            val poly = p.getJSONArray(j)
            List(poly.length()) { r ->
                val ring = poly.getJSONArray(r)
                DoubleArray(ring.length() * 2) { k -> ring.getJSONArray(k / 2).getDouble(k % 2) }
            }
        })
    }.also { reachCountries = it }
}

private fun inRing(r: DoubleArray, x: Double, y: Double): Boolean {
    var inside = false
    var j = r.size / 2 - 1
    for (i in 0 until r.size / 2) {
        val xi = r[2 * i]; val yi = r[2 * i + 1]; val xj = r[2 * j]; val yj = r[2 * j + 1]
        if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside
        j = i
    }
    return inside
}

private fun countryAt(context: Context, p: LonLat): String? = countries(context).firstOrNull { c ->
    c.polys.any { poly -> inRing(poly[0], p.first, p.second) && poly.drop(1).none { inRing(it, p.first, p.second) } }
}?.code

private fun countryName(code: String): String = java.util.Locale("", code.uppercase()).getDisplayCountry(Lang.locale).ifBlank { code.uppercase() }

/** The plan for [trip], or null when it has no kilometres or no route to start from. */
internal fun reachPlan(context: Context, trip: Trip, kmOverride: Int? = null): ReachPlan? {
    // A city trip goes from home to the city (a test's own kilometres still go the trip's way).
    val city = if (kmOverride == null) CityTrip.of(trip) else null
    val km = city?.km ?: (kmOverride ?: trip.km)?.takeIf { it > 0 } ?: return null
    val raw = if (city != null) listOf(AirportPref.home, city.at) else trip.segments.flatten().ifEmpty { trip.route }.ifEmpty { trip.stopDots }
    if (raw.isEmpty()) return null
    // The route at even steps along its own length, so each point lands an even step along the line.
    val cum = DoubleArray(raw.size)
    for (i in 1 until raw.size) cum[i] = cum[i - 1] + angle(raw[i - 1], raw[i])
    val total = cum.last()
    val n = 400
    // A city trip starts on the city and the line grows from there back home; otherwise the route straightens out.
    val from = if (city != null) List(n) { city.at } else List(n) { k ->
        if (total <= 0) raw.first() else {
            val at = total * k / (n - 1)
            var i = cum.binarySearch(at).let { if (it >= 0) it else -it - 2 }.coerceIn(0, raw.lastIndex - 1)
            if (raw.size == 1) i = 0
            val j = min(i + 1, raw.lastIndex)
            val span = cum[j] - cum[i]
            val t = if (span > 0) (at - cum[i]) / span else 0.0
            lonLatOf(slerp(unit(raw[i]), unit(raw[j]), t))
        }
    }
    val start = raw.first()
    val far = raw.maxBy { angle(start, it) }
    val tripBearing = if (angle(start, far) < 0.01) 90.0 else bearingTo(start, far)
    val theta = km / EARTH_KM
    val nearestKnown = { p: LonLat -> Known.minBy { angle(p, it.second) }.let { it to kmBetween(p, it.second) } }
    val startKnown = nearestKnown(start).takeIf { it.second < 50 }?.first?.first
    val startName = startKnown ?: Airports.nearest(start.first, start.second)?.takeIf { it.second < 120 }?.first?.city

    // The line ends at a real place (Mark: an ocean is no place): a city about as far away as the trip was long,
    // as close as can be to the way the trip went. Round the world, it is where the laps leave off.
    val lap = theta % (2 * PI)
    val back = lap > PI
    val reachKm = (if (back) 2 * PI - lap else lap) * EARTH_KM
    val tol = reachTol(reachKm)
    class Place(val name: String, val at: LonLat, val country: String?, val known: Boolean)
    val places = Known.map { Place(it.first, it.second, null, true) } +
        Airports.all().map { Place(it.city, it.lon to it.lat, it.country, false) }
    fun best(from: List<Place>) = from.asSequence()
        .filter { it.name != startName }
        .map { it to kmBetween(start, it.at) }
        .filter { abs(it.second - reachKm) <= tol && it.second > 0.5 }
        .minByOrNull { (pl, dist) ->
            val way = bearingTo(start, pl.at) + if (back) 180.0 else 0.0
            abs(wrap180(way - tripBearing)) / 30.0 + abs(dist - reachKm) / tol
        }?.first
    // A city people know first, in whatever direction; only without one a big airport's town, then a smaller one.
    val target = if (city != null) Place(city.name, city.at, null, true)
        else best(places.filter { it.known }) ?: best(Airports.all("L").map { Place(it.city, it.lon to it.lat, it.country, false) })
        ?: best(places.filter { !it.known })
    val bearing = target?.let { bearingTo(start, it.at) + if (back) 180.0 else 0.0 } ?: tripBearing
    val to = List(n) { k -> destination(start, bearing, theta * k / (n - 1)) }
    val end = destination(start, bearing, theta)
    val country = target?.country ?: countryAt(context, target?.at ?: end)
    val (title, sub) = if (target != null) target.name to country?.let(::countryName) else {
        val (city, cityKm) = nearestKnown(end)
        when {
            cityKm < 60 -> city.first to country?.let(::countryName)
            country != null -> countryName(country) to "${groupKm(cityKm)} km van ${city.first}"
            else -> seaAt(end.first, end.second) to "${groupKm(cityKm)} km van ${city.first}"
        }
    }

    // Cities close to the circle, spread round it: the nearest first, none in nearly the same direction.
    val cities = if (theta >= PI) emptyList() else {
        val endBearing = bearing
        val tol = reachTol(km.toDouble())
        val near = Known.map { it to kmBetween(start, it.second) }.filter { abs(it.second - km) < tol && it.first.first != startName && it.first.first != title }
            .sortedBy { abs(it.second - km) }
        val picked = mutableListOf<ReachSpot>()
        val used = mutableListOf(endBearing)
        for ((c, _) in near) {
            if (picked.size >= 8) break
            val b = bearingTo(start, c.second)
            if (used.any { abs(wrap180(it - b)) < 32 }) continue
            // On the circle itself, in the city's direction: a few per cent off, it read as a dot beside the line (Mark).
            val code = countryAt(context, c.second)?.lowercase()
            picked += ReachSpot(c.first, destination(start, b, theta), b, code, code?.let(::countryName))
            used += b
        }
        picked
    }
    return ReachPlan(km, start, bearing, theta, from, to, end, startName, title, sub, country?.lowercase(), cities, city != null)
}

/** The land and the borders between countries, as one flat world with the start's meridian in the middle. */
private class World(val land: Path, val borders: Path, val minX: Double, val maxX: Double)

private fun buildWorld(context: Context, lon0: Double): World {
    val land = Path().apply { fillType = PathFillType.NonZero }
    var minX = -0.51
    var maxX = 0.51
    for (ring in land(context, "land50.json")) {
        val pts = ring.pts
        val n = pts.size / 2
        if (n < 3) continue
        // Unrolled from its first point, then moved by whole worlds so its middle is on this one: Eurasia started past
        // the far edge from Reykjavik, sat a world off and only showed with the next copy in view (Mark).
        val xs = DoubleArray(n)
        xs[0] = wrap180(pts[0] - lon0) / 360.0
        var lo = xs[0]
        var hi = xs[0]
        for (i in 1 until n) {
            xs[i] = xs[i - 1] + wrap180(pts[2 * i] - pts[2 * i - 2]) / 360.0
            lo = min(lo, xs[i]); hi = max(hi, xs[i])
        }
        val shift = -kotlin.math.round((lo + hi) / 2)
        minX = min(minX, lo + shift); maxX = max(maxX, hi + shift)
        val x0 = xs[0] + shift
        val x = xs[n - 1] + shift
        land.moveTo(x0.toFloat(), mercY(pts[1]).toFloat())
        var meanLat = pts[1]
        for (i in 1 until n) {
            land.lineTo((xs[i] + shift).toFloat(), mercY(pts[2 * i + 1]).toFloat())
            meanLat += pts[2 * i + 1]
        }
        // A ring all the way round (Antarctica) closes over its pole, not straight back across the map.
        if (abs(x - x0) > 0.5) {
            val py = if (meanLat > 0) 3f else -3f
            land.lineTo(x.toFloat(), py)
            land.lineTo(x0.toFloat(), py)
        }
        land.close()
    }
    // Borders: the edges two countries share (the coast is the land's own edge already).
    val seen = HashMap<Long, Int>()
    val edges = ArrayList<DoubleArray>()
    fun key(a: Double, b: Double) = ((a * 100).roundToInt().toLong() + 20000) * 40000 + ((b * 100).roundToInt() + 20000)
    countries(context).forEachIndexed { ci, c ->
        for (poly in c.polys) for (r in poly) {
            val m = r.size / 2
            for (i in 0 until m - 1) {
                val ka = key(r[2 * i], r[2 * i + 1]); val kb = key(r[2 * i + 2], r[2 * i + 3])
                val k = if (ka < kb) ka * 31 + kb else kb * 31 + ka
                val other = seen[k]
                if (other == null) seen[k] = ci
                else if (other != ci) edges += doubleArrayOf(r[2 * i], r[2 * i + 1], r[2 * i + 2], r[2 * i + 3])
            }
        }
    }
    val borders = Path()
    for (e in edges) {
        if (abs(e[2] - e[0]) > 180) continue
        val xa = wrap180(e[0] - lon0) / 360.0
        val xb = xa + (e[2] - e[0]) / 360.0
        borders.moveTo(xa.toFloat(), mercY(e[1]).toFloat())
        borders.lineTo(xb.toFloat(), mercY(e[3]).toFloat())
    }
    return World(land, borders, minX, maxX)
}

/** A view of the flat world: its centre and pixels per world width. */
private class Cam(val x: Double, val y: Double, val s: Double)

private class Box2(val x0: Double, val y0: Double, val x1: Double, val y1: Double)

/** Map coordinates of a line, in pieces: x stays within reach of the middle copy, and the poles are left out. */
private fun pieces(n: Int, lon0: Double, at: (Int) -> LonLat): List<FloatArray> {
    val out = ArrayList<FloatArray>()
    var cur = ArrayList<Float>()
    var x = 0.0
    var prevLon = 0.0
    var px = Double.NaN; var py = Double.NaN
    fun flush() { if (cur.size >= 4) out += cur.toFloatArray(); cur = ArrayList() }
    for (i in 0 until n) {
        val p = at(i)
        x = if (i == 0) wrap180(p.first - lon0) / 360.0 else x + wrap180(p.first - prevLon) / 360.0
        prevLon = p.first
        val y = mercY(p.second)
        if (abs(y) > PEN_Y) { flush(); px = Double.NaN; continue }
        if (x > 0.75 || x < -0.75) {
            // Past the edge of the map: carry on from the other side, the last point with it so nothing breaks.
            val shift = if (x > 0.75) -1.0 else 1.0
            cur.add(x.toFloat()); cur.add(y.toFloat())
            flush()
            if (!px.isNaN()) { cur.add((px + shift).toFloat()); cur.add(py.toFloat()) }
            x += shift
        }
        cur.add(x.toFloat()); cur.add(y.toFloat())
        px = x; py = y
    }
    flush()
    return out
}

private fun boundsOf(ps: List<FloatArray>): Box2? {
    var x0 = Double.MAX_VALUE; var y0 = Double.MAX_VALUE; var x1 = -Double.MAX_VALUE; var y1 = -Double.MAX_VALUE
    for (p in ps) for (i in 0 until p.size / 2) {
        x0 = min(x0, p[2 * i].toDouble()); x1 = max(x1, p[2 * i].toDouble())
        y0 = min(y0, p[2 * i + 1].toDouble()); y1 = max(y1, p[2 * i + 1].toDouble())
    }
    return if (x0 > x1) null else Box2(x0, y0, x1, y1)
}

/** The rim as one continuous ring (x unbroken), for the filled circle. */
private fun rimRing(plan: ReachPlan, n: Int): DoubleArray {
    val out = DoubleArray((n + 1) * 2)
    var x = 0.0
    var prev = 0.0
    for (k in 0..n) {
        val p = destination(plan.start, plan.bearing + 360.0 * k / n, plan.theta)
        x = if (k == 0) wrap180(p.first - plan.start.first) / 360.0 else x + wrap180(p.first - prev) / 360.0
        prev = p.first
        out[2 * k] = x; out[2 * k + 1] = mercY(p.second)
    }
    return out
}

/** Everything the circle covers, as a path in map coordinates, for the copy [k] worlds over. */
private fun circleFill(plan: ReachPlan, ring: DoubleArray, k: Int): Path {
    val deg = plan.theta / DEG
    val capN = 90 - plan.start.second < deg
    val capS = 90 + plan.start.second < deg
    val n = ring.size / 2
    val wraps = abs(ring[2 * n - 2] - ring[0]) > 0.5
    fun Path.ring(pole: Float?) {
        moveTo((ring[0] + k).toFloat(), ring[1].toFloat())
        for (i in 1 until n) lineTo((ring[2 * i] + k).toFloat(), ring[2 * i + 1].toFloat())
        if (wraps && pole != null) { lineTo((ring[2 * n - 2] + k).toFloat(), pole); lineTo((ring[0] + k).toFloat(), pole) }
        close()
    }
    return Path().apply {
        if (deg <= 90) ring(if (capN) 3f else if (capS) -3f else null)
        else {
            // More than half the earth: all of it, less the cap round the far side.
            fillType = PathFillType.EvenOdd
            addRect(Rect(k - 0.5f, -3f, k + 0.5f, 3f))
            ring(if (!capN) 3f else if (!capS) -3f else null)
        }
    }
}

private fun lerpD(a: Double, b: Double, t: Double) = a + (b - a) * t

@Composable
internal fun ReachPage(trip: Trip, dark: Boolean, onBack: () -> Unit, ownBack: Boolean = false) {
    // The trip's own tint on its buttons, exactly as on the trip page (TripPage).
    val base = MaterialTheme.colorScheme
    val (tint, ink) = Vibe.pair(Vibe.toneOf(coverTone(trip), trip.color), base.background.luminance() < 0.5f)
    MaterialTheme(
        colorScheme = base.copy(primaryContainer = tint, onPrimaryContainer = ink),
        typography = MaterialTheme.typography, shapes = MaterialTheme.shapes, motionScheme = MaterialTheme.motionScheme,
    ) { ReachPageBody(trip, dark, onBack, ownBack) }
}

@Composable
private fun ReachPageBody(trip: Trip, dark: Boolean, onBack: () -> Unit, ownBack: Boolean) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    // From the home page the page goes back the way a trip does (HomeNew's predictive back); elsewhere on its own.
    if (ownBack) androidx.activity.compose.BackHandler(onBack = onBack)
    val plan = remember(trip) { Airports.loadNow(context); reachPlan(context, trip, ReachDebug.km) }
    if (plan == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val story = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val length = plan.endAt + 0.8f + 0.12f * plan.cities.size
    LaunchedEffect(Unit) { story.animateTo(length, tween((length * 1000).toInt(), easing = LinearEasing)) }
    var sheetTop by remember { mutableFloatStateOf(0f) }
    val sea = if (dark) Color(0xFF14181C) else Color(0xFFC8CBC8)
    // Swiped sideways the map goes on round the world, so the whole circle can be seen (Mark); in map widths.
    var pan by remember { mutableFloatStateOf(0f) }
    // The place the line points at: where it ended at first, or a city tapped on the map (Mark).
    var chosen by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val aim = remember { Animatable(plan.bearing.toFloat()) }
    val hits = remember { ArrayList<Pair<Rect, Int>>() }
    fun choose(i: Int) {
        if (i == chosen || i !in plan.spots.indices) return
        chosen = i
        val turn = reachTurn(plan, aim.value.toDouble(), plan.spots[i].bearing)
        val ms = (650 * max(1.0, abs(turn) / 180)).toInt()
        scope.launch { aim.animateTo(aim.value + turn.toFloat(), tween(ms, easing = Emphasized)) }
    }
    val scale = remember { floatArrayOf(1000f) }
    val decay = androidx.compose.animation.rememberSplineBasedDecay<Float>()
    fun move(dx: Float) { pan = (pan - dx / scale[0]).let { it - kotlin.math.round(it) } }
    Box(Modifier.fillMaxSize().background(sea)) {
        ReachMap(
            trip, plan, dark, story.value, sheetTop, pan, scale, chosen, aim.value, hits,
            Modifier.fillMaxSize()
                .draggable(
                    rememberDraggableState { move(it) },
                    Orientation.Horizontal,
                    onDragStopped = { v: Float ->
                        var last = 0f
                        AnimationState(0f, v).animateDecay(decay) { move(value - last); last = value }
                    },
                )
                .pointerInput(Unit) {
                    detectTapGestures { at -> hits.lastOrNull { it.first.contains(at) }?.let { choose(it.second) } }
                },
        )
        Box(
            Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(start = 16.dp, top = 8.dp)
                // Cream, not the trip's tint: over the tinted circle the tint melted into the map (Mark).
                .size(48.dp).mapLift(CircleShape, dark).clip(CircleShape).background(cs.background).dip { onBack() }
                .a11y(Lang.text(R.string.a11y_back)),
            contentAlignment = Alignment.Center,
        ) { LineIcon(listOf(P("M19 12H5"), P("m12 19-7-7 7-7")), cs.onPrimaryContainer, size = 22.dp, stroke = 2.2f) }
        ReachSheet(plan, plan.spots[chosen], Modifier.align(Alignment.BottomCenter).onGloballyPositioned { sheetTop = it.positionInRoot().y })
    }
}

@Composable
private fun ReachMap(
    trip: Trip, plan: ReachPlan, dark: Boolean, p: Float, sheetTop: Float, pan: Float, scale: FloatArray,
    chosen: Int, aim: Float, hits: MutableList<Pair<Rect, Int>>, modifier: Modifier,
) {
    // Which side of its dot each label went to (or -1: no room), worked out once on the settled map and kept: swiping
    // sideways moved them to the other side as they neared an edge (Mark).
    val sides = remember { HashMap<String, Int>() }
    val context = LocalContext.current
    val statusTop = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toFloat() }
    val lon0 = plan.start.first
    var world by remember { mutableStateOf<World?>(null) }
    LaunchedEffect(lon0) { world = withContext(Dispatchers.Default) { buildWorld(context, lon0) } }
    val measurer = rememberTextMeasurer()

    val landColor = if (dark) Color(0xFF262C33) else Color(0xFFF0EFE8)
    val borderColor = if (dark) Color(0xFF353D46) else Color(0xFFD9D5CA)
    val line = legibleColor(trip.color, dark)
    val ring = if (dark) Color(0xFF14181C) else Color.White
    val pillBg = if (dark) Color(0xFF232A31) else Color.White
    val pillInk = if (dark) Color(0xFFF2EDE4) else Color(0xFF1E2A33)
    val pillStyle = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 13.sp, color = pillInk)

    // Worked out once: the route and the circle in map coordinates, and what each camera has to show.
    val geo = remember(plan) {
        val route = pieces(plan.from.size, lon0) { plan.from[it] }
        val rim = if (plan.everywhere) null else rimRing(plan, 360)
        val rimPieces = if (plan.everywhere) emptyList() else pieces(361, lon0) { k -> destination(plan.start, plan.bearing + k.toDouble(), plan.theta) }
        val wraps = rim != null && abs(rim[rim.size - 2] - rim[0]) > 0.5
        val before = boundsOf(route) ?: Box2(-0.01, -0.01, 0.01, 0.01)
        val after = when {
            plan.everywhere -> {
                // Everything is in reach: as tall as the map, wide enough for where it starts and where it ends.
                val xe = wrap180(plan.end.first - lon0) / 360.0
                Box2(min(0.0, xe) - 0.15, -TOP_Y, max(0.0, xe) + 0.15, TOP_Y)
            }
            wraps || plan.theta > PI / 2 -> {
                // Round a pole or more than half the earth: the whole width, as much height as the circle needs.
                val ys = rimPieces.flatMap { pc -> List(pc.size / 2) { pc[2 * it + 1].toDouble() } }
                val deg = plan.theta / DEG
                val north = plan.everywhere || 90 - plan.start.second < deg
                val south = plan.everywhere || 90 + plan.start.second < deg
                Box2(-0.5, if (south) -TOP_Y else ys.minOrNull() ?: -TOP_Y, 0.5, if (north) TOP_Y else ys.maxOrNull() ?: TOP_Y)
            }
            else -> boundsOf(rimPieces)!!
        }
        val fills = rim?.let { r -> List(3) { k -> circleFill(plan, r, k - 1) } }
        // The sweep's own wedge only where the circle does not go round a pole; there it fills once closed.
        Triple(Triple(route, rimPieces, fills), Pair(before, after), wraps)
    }
    val (shapes, frames, wraps) = geo
    val (route, rimPieces, fills) = shapes

    fun phase(start: Float, length: Float, easing: CubicBezierEasing = Standard) = easing.transform(((p - start) / length).coerceIn(0f, 1f))
    // Out to the whole circle while the route straightens (most of the way together), then the compasses go round.
    val camera = phase(0.4f, 1.2f, Emphasized)
    val straighten = phase(0.7f, 1.1f)
    val sweepAt = 1.95f
    val sweep = if (plan.everywhere) 0f else phase(sweepAt, 1.5f)
    val fill = ((p - (sweepAt + 1.35f)) / 0.45f).coerceIn(0f, 1f)
    val endAt = plan.endAt
    val endPop = ((p - endAt) / 0.35f).coerceIn(0f, 1f)
    val run = if (plan.everywhere) ((p - sweepAt) / plan.runSeconds).coerceIn(0f, 1f) else 0f

    // Drawn once into a layer of its own: sliding or shrinking the page then moves a picture instead of drawing every coast again.
    Canvas(modifier.graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }) {
        val d = density
        val w = size.width
        val mapBottom = if (sheetTop > 0f) sheetTop else size.height * 0.6f
        val focus = Rect(28f * d, statusTop + 72f * d, w - 28f * d, mapBottom - 28f * d)
        val fx = focus.center.x
        val fy = focus.center.y

        fun fit(b: Box2, maxS: Double): Cam {
            val bw = max(b.x1 - b.x0, 1e-6)
            val bh = max(b.y1 - b.y0, 1e-6)
            // At least as tall as the map, so the world never ends above or below it.
            val s = min(min(focus.width / bw, focus.height / bh), maxS).coerceAtLeast(mapBottom / (2 * TOP_Y))
            var cy = (b.y0 + b.y1) / 2
            val top = cy + fy / s
            val bottom = cy - (mapBottom - fy) / s
            if (top > TOP_Y) cy -= top - TOP_Y else if (bottom < -TOP_Y) cy += -TOP_Y - bottom
            return Cam((b.x0 + b.x1) / 2, cy, s)
        }
        val a = fit(frames.first, focus.width / 0.004)
        val b = fit(frames.second, focus.width / 0.004)
        val s = exp(lerpD(ln(a.s), ln(b.s), camera.toDouble()))
        // The centre moves with the zoom, so what is in view stays put on the way out.
        val wt = if (abs(a.s - b.s) < 1e-6) camera.toDouble() else (1 / a.s - 1 / s) / (1 / a.s - 1 / b.s)
        val cam = Cam(lerpD(a.x, b.x, wt) + pan, lerpD(a.y, b.y, wt), s)
        scale[0] = s.toFloat()
        fun sx(x: Double) = ((x - cam.x) * cam.s + fx).toFloat()
        fun sy(y: Double) = ((cam.y - y) * cam.s + fy).toFloat()
        val left = cam.x - fx / cam.s
        val right = cam.x + (w - fx) / cam.s
        val copies = (-2..2).filter { k -> k + 0.75 > left && k - 0.75 < right }

        fun inWorld(k: Int, block: DrawScope.() -> Unit) = withTransform({
            translate(sx(k.toDouble()), sy(0.0))
            scale(cam.s.toFloat(), -cam.s.toFloat(), Offset.Zero)
        }, block)

        world?.let { wd ->
            for (k in -2..2) if (k + wd.minX < right && k + wd.maxX > left) inWorld(k) {
                drawPath(wd.land, landColor)
                drawPath(wd.borders, borderColor, style = Stroke((0.8f * d / cam.s).toFloat()))
            }
        }

        fun stroke(ps: List<FloatArray>, color: Color, width: Float) {
            for (k in copies) for (pc in ps) {
                val path = Path()
                for (i in 0 until pc.size / 2) {
                    val x = sx(pc[2 * i] + k.toDouble()); val y = sy(pc[2 * i + 1].toDouble())
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }

        // The circle: filled as the leg goes round (or once closed, round a pole), the rim its tip draws.
        if (fills != null && sweep > 0f) {
            if (!wraps && sweep < 1f) {
                val steps = max(2, ceil(360 * sweep).toInt())
                val wedge = pieces(steps + 1 + 2 * 48, lon0) { i ->
                    when {
                        i < 48 -> destination(plan.start, plan.bearing, plan.theta * i / 48)
                        i <= 48 + steps -> destination(plan.start, plan.bearing + 360.0 * sweep * (i - 48) / steps, plan.theta)
                        else -> destination(plan.start, plan.bearing + 360.0 * sweep, plan.theta * (1 - (i - 48 - steps).toDouble() / 48))
                    }
                }
                for (k in copies) for (pc in wedge) {
                    val path = Path()
                    for (i in 0 until pc.size / 2) {
                        val x = sx(pc[2 * i] + k.toDouble()); val y = sy(pc[2 * i + 1].toDouble())
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    path.close()
                    drawPath(path, line.copy(alpha = 0.16f))
                }
            }
            val f = if (wraps) fill else if (sweep >= 1f) 1f else 0f
            if (f > 0f) for (k in copies) if (k in -1..1) inWorld(0) { drawPath(fills[k + 1], line.copy(alpha = 0.16f * f)) }
            val drawn = (360 * sweep).toInt().coerceIn(1, 360)
            val rimNow = pieces(drawn + 1, lon0) { i -> destination(plan.start, plan.bearing + 360.0 * sweep * i / drawn, plan.theta) }
            stroke(rimNow, line.copy(alpha = 0.95f), 2.4f * d)
        }
        if (plan.everywhere && run > 0f) drawRect(line.copy(alpha = 0.12f * min(1f, run * 3f)))

        // The line: the route straightening, then the leg of the compasses going round.
        val n = plan.from.size
        val lineNow = if (sweep >= 1f && !plan.everywhere) {
            val steps = max(48, min(600, (plan.theta / DEG / 1.5).toInt()))
            pieces(steps + 1, lon0) { i -> destination(plan.start, aim.toDouble(), plan.theta * i / steps) }
        } else if (sweep <= 0f) {
            val us = plan.from.map(::unit)
            val vs = plan.to.map(::unit)
            pieces(n, lon0) { i -> if (straighten >= 1f) plan.to[i] else lonLatOf(slerp(us[i], vs[i], straighten.toDouble())) }
        } else {
            val bNow = plan.bearing + 360.0 * sweep
            val steps = max(48, min(600, (plan.theta / DEG / 1.5).toInt()))
            pieces(steps + 1, lon0) { i -> destination(plan.start, bNow, plan.theta * i / steps) }
        }
        stroke(lineNow, line, 3.4f * d)

        // Labels: kept apart, on the map's free side of their dot, nothing over another.
        val placed = ArrayList<Rect>()
        // The dots themselves: no label over one, but a label may sit right beside it.
        val dots = ArrayList<Rect>()
        val bounds = Rect(8f * d, statusTop + 64f * d, w - 8f * d, mapBottom - 10f * d)
        // Every copy of the world in view, nearest the middle first; a little past the edges too, so a label slides out
        // with the map. Only the nearest one, and a label jumped to the next copy or went as a dot neared the seam (Mark).
        fun screensOf(ll: LonLat): List<Offset> {
            val x = wrap180(ll.first - lon0) / 360.0
            val y = mercY(ll.second)
            val margin = 220f * d
            return (-2..2).map { Offset(sx(x + it), sy(y)) }.filter { it.x in (bounds.left - margin)..(bounds.right + margin) && it.y in bounds.top..bounds.bottom }
                .sortedBy { abs(it.x - bounds.center.x) }
        }
        fun screenOf(ll: LonLat): Offset? = screensOf(ll).firstOrNull()
        fun label(text: String, at: Offset, grow: Float, outward: Boolean, dot: Float, east: Boolean, crowd: Boolean = false, home: Boolean = false, place: Int? = null) {
            if (grow <= 0f) return
            val kept = sides[text]
            if (kept == -1) return
            // Decided once, as soon as it is fully there, swiped or not; after that every label keeps its side.
            val decide = kept == null && grow >= 1f && p >= 1.8f
            // A city only where there is room for it: not on top of another dot or under a label.
            if (kept == null && crowd && (dots.any { (it.center - at).getDistance() < 44f * d } || placed.any { it.inflate(dot).contains(at) })) {
                if (decide) sides[text] = -1
                return
            }
            // Home, where the line starts, in the trip's own colour: not one of the places round the circle (Mark).
            val homeInk = if (contrast(line, Color.White) >= contrast(line, Color(0xFF1E2A33))) Color.White else Color(0xFF1E2A33)
            val m = measurer.measure(text, if (home) pillStyle.copy(color = homeInk, fontWeight = FontWeight(700)) else pillStyle)
            val pw = m.size.width + 20f * d
            val ph = m.size.height + 10f * d
            val gap = 10f * d
            // East or west of the start on the map with the start in the middle, wherever the map is swiped to.
            val rightFirst = east == outward
            val tries = listOf(
                Offset(at.x + gap, at.y - ph / 2), Offset(at.x - gap - pw, at.y - ph / 2),
                Offset(at.x - pw / 2, at.y - gap - ph), Offset(at.x - pw / 2, at.y + gap),
            )
            // Home always above its dot (Mark).
            val order = if (home) listOf(2) else if (rightFirst) listOf(0, 1, 2, 3) else listOf(1, 0, 2, 3)
            // Within the screen's sides first, if the dot is on screen; with no room there, the usual side anyway, to
            // slide in with the map. Only nothing free at all keeps a label away: a dot at the edge was given no room
            // and so stayed hidden once swiped into view (Ulaanbaatar).
            fun fits(i: Int, edges: Boolean): Boolean {
                val r = Rect(tries[i], Size(pw, ph))
                return (!edges || pan != 0f || at.x !in bounds.left..bounds.right || (r.left >= bounds.left && r.right <= bounds.right)) &&
                    r.top >= bounds.top && r.bottom <= bounds.bottom &&
                    placed.none { it.inflate(4f * d).overlaps(r) } && dots.none { it.overlaps(r) }
            }
            val side = kept ?: order.firstOrNull { fits(it, true) } ?: order.firstOrNull { fits(it, false) } ?: (if (home) 2 else null)
            if (decide) sides[text] = side ?: -1
            if (side == null) return
            val r = Rect(tries[side], Size(pw, ph))
            placed += r
            if (dot > 0f) dots += Rect(at, dot)
            if (place != null && grow >= 1f) hits.add(Pair(Rect(min(r.left, at.x - dot), min(r.top, at.y - dot), max(r.right, at.x + dot), max(r.bottom, at.y + dot)).inflate(6f * d), place))
            val g = popOut(grow)
            if (dot > 0f) {
                drawCircle(ring, dot * g, at)
                drawCircle(line, (dot - 2f * d) * g, at)
            }
            withTransform({ scale(0.7f + 0.3f * g, 0.7f + 0.3f * g, Offset(if (r.center.x > at.x) r.left else r.right, r.center.y)) }) {
                drawRoundRect((if (home) line else pillBg).copy(alpha = min(1f, grow * 1.6f)), r.topLeft, r.size, CornerRadius(ph / 2))
                drawText(m, topLeft = Offset(r.left + 10f * d, r.top + 5f * d), alpha = min(1f, grow * 1.6f))
            }
        }
        fun east(ll: LonLat) = wrap180(ll.first - lon0) >= 0
        // The start, where the line begins.
        for (it in screensOf(plan.start)) {
            drawCircle(ring, 7f * d, it)
            drawCircle(line, 5f * d, it)
            dots += Rect(it, 7f * d)
            plan.startName?.let { name -> label(name, it, 1f, outward = false, dot = 0f, east = false, home = true) }
        }
        // Round the world: a dot runs the line, lap after lap, to where it ends.
        if (plan.everywhere && run > 0f && run < 1f) screenOf(destination(plan.start, plan.bearing, plan.theta * Standard.transform(run)))?.let {
            drawCircle(ring, 8f * d, it)
            drawCircle(line, 6f * d, it)
        }
        hits.clear()
        // Where the line ends: the place it points at. Turning to another one the line just swings over to its dot,
        // with no dot of its own at the tip (Mark).
        val spots = plan.spots
        val target = spots[chosen]
        if (endPop > 0f) {
            screenOf(plan.end)?.let { at -> drawCircle(line.copy(alpha = 0.25f * (1f - endPop)), (8f + 20f * endPop) * d, at) }
            for (at in screensOf(target.at)) label(target.name, at, endPop, outward = true, dot = 8f * d, east = east(target.at), place = chosen)
        }
        // The other places round the circle, one after the other, each one to tap.
        spots.forEachIndexed { i, sp ->
            if (i == chosen) return@forEachIndexed
            val g = if (i == 0) endPop else ((p - (endAt + 0.25f + 0.12f * (i - 1))) / 0.35f).coerceIn(0f, 1f)
            for (at in screensOf(sp.at)) label(sp.name, at, g, outward = true, dot = 6f * d, east = east(sp.at), crowd = true, place = i)
        }
    }
}

/** 0 to 1 with a little overshoot, for something that pops into place. */
private fun popOut(t: Float): Float {
    val c = 1.7f
    val x = t - 1f
    return 1f + (c + 1f) * x * x * x + c * x * x
}


@Composable
private fun ReachSheet(plan: ReachPlan, spot: ReachSpot, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val number = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(700), fontSize = 26.sp, letterSpacing = (-0.02).em, color = cs.onSurface)
    val small = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 14.sp, color = cs.onSurfaceVariant)
    Column(
        modifier.fillMaxWidth()
            .background(cs.background, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(horizontal = 16.dp),
    ) {
        Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp).size(width = 36.dp, height = 4.dp).clip(CircleShape).background(cs.outlineVariant))
        Column(Modifier.padding(top = 16.dp, bottom = 16.dp)) {
            Text(
                "${"%,d".format(Lang.locale, plan.km)} " + if (plan.fromHome) Lang.text(R.string.trip_fact_km_home) else "km in één rechte lijn",
                style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(700), fontSize = 28.sp, letterSpacing = (-0.02).em, color = cs.onSurface),
            )
            plan.startName?.let { Text("Vanaf $it", style = small.copy(fontSize = 15.sp)) }
        }
        // Where the line ends.
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainer).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            spot.code?.let {
                FlagIcon(it, 33.dp)
                Spacer(Modifier.width(14.dp))
            }
            Column {
                Text(spot.name, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(650), fontSize = 20.sp, color = cs.onSurface), maxLines = 1)
                spot.sub?.let { Text(it, style = small, maxLines = 1) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val round = plan.km / ROUND_KM
            val area = if (plan.everywhere) 1.0 else (1 - cos(plan.theta)) / 2
            if (round >= 1) Fact("%.1f×".format(Lang.locale, round), "rond de aarde", number, small, Modifier.weight(1f))
            // One a distance, the other an area: said so, or the two read as the same (Mark).
            else Fact(percent(round), "van de omtrek\nvan de aarde", number, small, Modifier.weight(1f))
            Fact(percent(area), "van de oppervlakte\nvan de aarde", number, small, Modifier.weight(1f))
        }
        Spacer(Modifier.height(16.dp))
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
    }
}

private fun contrast(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f
    val lb = b.luminance() + 0.05f
    return max(la, lb) / min(la, lb)
}

private fun percent(f: Double): String = when {
    f < 0.01 -> "<1%"
    else -> "${(f * 100).roundToInt()}%"
}

@Composable
private fun Fact(value: String, label: String, number: TextStyle, small: TextStyle, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp)) {
        Text(value, style = number, maxLines = 1)
        // Two lines each, so the tiles stand the same height.
        Text(label, style = small, maxLines = 2, minLines = 2)
    }
}
