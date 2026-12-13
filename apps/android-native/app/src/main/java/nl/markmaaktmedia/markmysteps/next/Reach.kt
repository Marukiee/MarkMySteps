package nl.markmaaktmedia.markmysteps.next

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import kotlin.math.pow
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
 * small for that ("Cat Hill"), so a list by hand: name, latitude, longitude and country. Many, so that a circle
 * finds one in most directions within its narrow margin (Mark: the north stood empty); the country is written
 * with each, as the rough borders here gave Aachen a Belgian flag and Geneva a French one.
 */
private class KnownCity(val name: String, val at: LonLat, val code: String?, val big: Boolean)

private val Known: List<KnownCity> by lazy {
    var big = true
    """
        Londen|51.507|-0.128|GB;Parijs|48.857|2.352|FR;Madrid|40.417|-3.704|ES;Lissabon|38.722|-9.139|PT;Rome|41.902|12.496|IT;Berlijn|52.520|13.405|DE
        Wenen|48.208|16.373|AT;Praag|50.075|14.438|CZ;Warschau|52.230|21.012|PL;Stockholm|59.329|18.069|SE;Oslo|59.914|10.752|NO;Kopenhagen|55.676|12.568|DK
        Helsinki|60.170|24.938|FI;Dublin|53.350|-6.260|IE;Edinburgh|55.953|-3.189|GB;Reykjavik|64.147|-21.943|IS;Athene|37.984|23.728|GR;Istanbul|41.008|28.978|TR
        Boedapest|47.498|19.040|HU;Boekarest|44.427|26.103|RO;Kyiv|50.450|30.523|UA;Moskou|55.756|37.617|RU;Sint-Petersburg|59.931|30.360|RU;Barcelona|41.385|2.173|ES
        Milaan|45.464|9.190|IT;Amsterdam|52.370|4.895|NL;Brussel|50.850|4.352|BE;Zürich|47.377|8.541|CH;Sevilla|37.389|-5.984|ES;Murmansk|68.970|33.075|RU
        Tromsø|69.649|18.956|NO;Marrakesh|31.630|-7.990|MA;Casablanca|33.573|-7.590|MA;Tunis|36.806|10.181|TN;Algiers|36.754|3.059|DZ;Caïro|30.044|31.236|EG
        Dakar|14.716|-17.467|SN;Accra|5.604|-0.187|GH;Lagos|6.524|3.379|NG;Kinshasa|-4.441|15.266|CD;Luanda|-8.839|13.289|AO;Nairobi|-1.292|36.822|KE
        Addis Abeba|9.030|38.740|ET;Kampala|0.348|32.582|UG;Dar es Salaam|-6.792|39.208|TZ;Zanzibar|-6.165|39.199|TZ;Johannesburg|-26.204|28.047|ZA;Kaapstad|-33.925|18.424|ZA
        Windhoek|-22.560|17.066|NA;Antananarivo|-18.879|47.508|MG;Khartoem|15.501|32.560|SD;Timboektoe|16.766|-3.003|ML;Praia|14.933|-23.513|CV;Las Palmas|28.124|-15.430|ES
        Port Louis|-20.161|57.499|MU;Harare|-17.829|31.052|ZW;Maputo|-25.969|32.573|MZ;Jeruzalem|31.769|35.216;Beiroet|33.894|35.502|LB;Riyad|24.713|46.675|SA
        Dubai|25.205|55.271|AE;Doha|25.285|51.531|QA;Teheran|35.689|51.389|IR;Bagdad|33.315|44.366|IQ;Bakoe|40.409|49.867|AZ;Tbilisi|41.715|44.827|GE
        Tasjkent|41.299|69.240|UZ;Almaty|43.222|76.851|KZ;Kabul|34.555|69.207|AF;Karachi|24.861|67.010|PK;Delhi|28.614|77.209|IN;Mumbai|19.076|72.878|IN
        Bangalore|12.972|77.595|IN;Chennai|13.083|80.270|IN;Kolkata|22.573|88.364|IN;Colombo|6.927|79.861|LK;Malé|4.175|73.509|MV;Kathmandu|27.717|85.324|NP
        Dhaka|23.810|90.413|BD;Bangkok|13.756|100.502|TH;Hanoi|21.028|105.854|VN;Ho Chi Minhstad|10.823|106.630|VN;Kuala Lumpur|3.139|101.687|MY;Singapore|1.352|103.820|SG
        Jakarta|-6.209|106.846|ID;Bali|-8.650|115.217|ID;Manilla|14.600|120.984|PH;Hongkong|22.320|114.170|HK;Taipei|25.033|121.565|TW;Shanghai|31.230|121.474|CN
        Peking|39.904|116.407|CN;Seoul|37.567|126.978|KR;Tokio|35.676|139.650|JP;Ulaanbaatar|47.886|106.906|MN;Novosibirsk|55.008|82.935|RU;Irkoetsk|52.287|104.305|RU
        Jakoetsk|62.035|129.676|RU;Vladivostok|43.115|131.886|RU;Jekaterinenburg|56.838|60.597|RU;Lhasa|29.652|91.172|CN;Chengdu|30.573|104.066|CN;Perth|-31.950|115.860|AU
        Darwin|-12.463|130.842|AU;Sydney|-33.869|151.209|AU;Melbourne|-37.814|144.963|AU;Brisbane|-27.470|153.026|AU;Auckland|-36.848|174.763|NZ;Christchurch|-43.532|172.636|NZ
        Port Moresby|-9.443|147.180|PG;Fiji|-18.124|178.450|FJ;Tahiti|-17.535|-149.570|PF;Honolulu|21.307|-157.858|US;Guam|13.444|144.794|GU;New York|40.713|-74.006|US
        Washington|38.907|-77.037|US;Boston|42.360|-71.059|US;Chicago|41.878|-87.630|US;Toronto|43.653|-79.383|CA;Montreal|45.502|-73.567|CA;Atlanta|33.749|-84.388|US
        Miami|25.762|-80.192|US;Houston|29.760|-95.370|US;Dallas|32.777|-96.797|US;Denver|39.739|-104.990|US;Las Vegas|36.170|-115.140|US;Los Angeles|34.052|-118.244|US
        San Francisco|37.775|-122.419|US;Seattle|47.606|-122.332|US;Vancouver|49.283|-123.121|CA;Calgary|51.045|-114.072|CA;Anchorage|61.218|-149.900|US;Mexico-Stad|19.433|-99.133|MX
        Cancún|21.162|-86.851|MX;Havana|23.114|-82.367|CU;Curaçao|12.110|-68.932|CW;Panama-Stad|8.983|-79.517|PA;Bogotá|4.711|-74.072|CO;Caracas|10.481|-66.904|VE
        Quito|-0.180|-78.468|EC;Lima|-12.046|-77.043|PE;La Paz|-16.490|-68.119|BO;Santiago|-33.449|-70.669|CL;Buenos Aires|-34.604|-58.382|AR;Montevideo|-34.901|-56.164|UY
        São Paulo|-23.551|-46.633|BR;Rio de Janeiro|-22.907|-43.173|BR;Salvador|-12.978|-38.501|BR;Recife|-8.048|-34.877|BR;Manaus|-3.119|-60.022|BR;Paramaribo|5.852|-55.204|SR
        Nuuk|64.181|-51.694|GL;Ushuaia|-54.801|-68.303|AR;Paaseiland|-27.113|-109.350|CL;Bermuda|32.299|-64.790|BM;Azoren|37.741|-25.676|PT;Longyearbyen|78.223|15.627|NO
        Iqaluit|63.749|-68.522|CA;New Orleans|29.951|-90.072|US;Halifax|44.649|-63.575|CA;St. John's|47.562|-52.713|CA;Kaapverdië|16.000|-24.000|CV;Rotterdam|51.922|4.479|NL
        Antwerpen|51.219|4.402|BE;Gent|51.054|3.717|BE;Brugge|51.209|3.225|BE;Luik|50.633|5.567|BE;Luxemburg|49.612|6.130|LU;Keulen|50.938|6.960|DE
        Düsseldorf|51.227|6.773|DE;Aken|50.776|6.084|DE;Hamburg|53.551|9.994|DE;Bremen|53.079|8.802|DE;Hannover|52.376|9.732|DE;Frankfurt|50.110|8.682|DE
        Stuttgart|48.776|9.183|DE;München|48.137|11.576|DE;Neurenberg|49.452|11.077|DE;Dresden|51.050|13.738|DE;Leipzig|51.340|12.375|DE;Kiel|54.323|10.123|DE
        Rostock|54.092|12.099|DE;Freiburg|47.999|7.842|DE;Straatsburg|48.573|7.752|FR;Lille|50.629|3.057|FR;Calais|50.951|1.858|FR;Reims|49.258|4.032|FR
        Rouen|49.443|1.099|FR;Rennes|48.117|-1.678|FR;Nantes|47.218|-1.554|FR;Tours|47.394|0.685|FR;Dijon|47.322|5.041|FR;Lyon|45.764|4.836|FR
        Grenoble|45.188|5.724|FR;Bordeaux|44.838|-0.579|FR;Toulouse|43.605|1.444|FR;Montpellier|43.611|3.877|FR;Marseille|43.296|5.370|FR;Nice|43.710|7.262|FR
        Monaco|43.738|7.425|MC;Biarritz|43.483|-1.559|FR;Perpignan|42.699|2.895|FR;Andorra|42.507|1.522|AD;Ajaccio|41.919|8.739|FR;Genève|46.204|6.143|CH
        Bern|46.948|7.447|CH;Bazel|47.560|7.589|CH;Innsbruck|47.269|11.404|AT;Salzburg|47.810|13.055|AT;Graz|47.071|15.440|AT;Linz|48.306|14.286|AT
        Turijn|45.070|7.687|IT;Genua|44.405|8.946|IT;Verona|45.438|10.992|IT;Venetië|45.441|12.316|IT;Bologna|44.494|11.343|IT;Florence|43.770|11.256|IT
        Pisa|43.723|10.402|IT;Napels|40.852|14.268|IT;Bari|41.117|16.872|IT;Palermo|38.116|13.361|IT;Catania|37.502|15.087|IT;Cagliari|39.223|9.122|IT
        Valletta|35.899|14.514|MT;Valencia|39.470|-0.376|ES;Málaga|36.721|-4.421|ES;Granada|37.177|-3.599|ES;Bilbao|43.263|-2.935|ES;Zaragoza|41.649|-0.889|ES
        Alicante|38.345|-0.481|ES;Palma|39.570|2.650|ES;Ibiza|38.907|1.421|ES;Santiago de Compostela|42.878|-8.545|ES;Porto|41.158|-8.629|PT;Faro|37.019|-7.930|PT
        Gibraltar|36.140|-5.354|GI;Tenerife|28.469|-16.255|ES;Funchal|32.650|-16.908|PT;Manchester|53.481|-2.243|GB;Liverpool|53.408|-2.991|GB;Birmingham|52.486|-1.890|GB
        Newcastle|54.978|-1.618|GB;Glasgow|55.864|-4.252|GB;Inverness|57.478|-4.225|GB;Cardiff|51.481|-3.179|GB;Belfast|54.597|-5.930|GB;Cork|51.898|-8.470|IE
        Galway|53.271|-9.057|IE;Tórshavn|62.009|-6.772|FO;Bergen|60.391|5.322|NO;Stavanger|58.970|5.733|NO;Trondheim|63.430|10.395|NO;Bodø|67.280|14.405|NO
        Göteborg|57.709|11.975|SE;Malmö|55.605|13.004|SE;Kiruna|67.856|20.225|SE;Aarhus|56.163|10.204|DK;Odense|55.403|10.402|DK;Turku|60.452|22.267|FI
        Tampere|61.498|23.761|FI;Rovaniemi|66.503|25.729|FI;Tallinn|59.437|24.754|EE;Riga|56.950|24.105|LV;Vilnius|54.687|25.280|LT;Gdańsk|54.352|18.647|PL
        Poznań|52.406|16.925|PL;Wrocław|51.108|17.039|PL;Krakau|50.065|19.945|PL;Brno|49.195|16.607|CZ;Bratislava|48.149|17.107|SK;Ljubljana|46.056|14.506|SI
        Zagreb|45.815|15.982|HR;Split|43.508|16.440|HR;Dubrovnik|42.650|18.094|HR;Sarajevo|43.856|18.413|BA;Belgrado|44.787|20.457|RS;Podgorica|42.441|19.263|ME
        Tirana|41.328|19.819|AL;Skopje|41.998|21.425|MK;Sofia|42.698|23.322|BG;Thessaloniki|40.640|22.944|GR;Heraklion|35.339|25.144|GR;Rhodos|36.434|28.217|GR
        Korfoe|39.624|19.922|GR;Nicosia|35.186|33.382|CY;Antalya|36.897|30.713|TR;Izmir|38.424|27.143|TR;Ankara|39.934|32.860|TR;Lviv|49.839|24.030|UA
        Odesa|46.482|30.723|UA;Charkiv|49.994|36.230|UA;Chisinau|47.011|28.864|MD;Minsk|53.904|27.562|BY;Kazan|55.796|49.106|RU;Sotsji|43.585|39.723|RU
        Archangelsk|64.540|40.540|RU;Jerevan|40.179|44.499|AM;Samarkand|39.654|66.975|UZ;Bisjkek|42.875|74.570|KG;Asjchabad|37.960|58.326|TM;Tanger|35.759|-5.834|MA
        Fez|34.033|-5.000|MA;Agadir|30.427|-9.598|MA;Tripoli|32.887|13.191|LY;Alexandrië|31.200|29.918|EG;Luxor|25.687|32.640|EG;Hurghada|27.258|33.812|EG
        Abuja|9.077|7.399|NG;Bamako|12.639|-8.003|ML;Abidjan|5.360|-4.008|CI;Nouakchott|18.079|-15.965|MR;Kigali|-1.950|30.059|RW;Mombasa|-4.043|39.668|KE
        Lusaka|-15.387|28.322|ZM;Durban|-29.858|31.022|ZA;Mogadishu|2.047|45.318|SO;Djibouti|11.589|43.145|DJ;Victoria|-4.620|55.455|SC;Saint-Denis|-20.882|55.450|RE
        Amman|31.954|35.911|JO;Damascus|33.514|36.277|SY;Tel Aviv|32.085|34.782|IL;Muscat|23.588|58.383|OM;Abu Dhabi|24.454|54.377|AE;Koeweit|29.376|47.977|KW
        Jeddah|21.486|39.193|SA;Islamabad|33.684|73.048|PK;Lahore|31.520|74.359|PK;Jaipur|26.912|75.787|IN;Goa|15.491|73.828|IN;Hyderabad|17.385|78.487|IN
        Yangon|16.840|96.173|MM;Phnom Penh|11.556|104.928|KH;Vientiane|17.975|102.633|LA;Chiang Mai|18.788|98.985|TH;Phuket|7.880|98.392|TH;Penang|5.414|100.330|MY
        Cebu|10.316|123.885|PH;Yogyakarta|-7.796|110.369|ID;Guangzhou|23.129|113.264|CN;Xi'an|34.341|108.940|CN;Kunming|25.039|102.718|CN;Harbin|45.803|126.535|CN
        Busan|35.180|129.076|KR;Osaka|34.694|135.502|JP;Kyoto|35.012|135.768|JP;Sapporo|43.062|141.354|JP;Okinawa|26.212|127.681|JP;Macau|22.199|113.544|MO
        Ürümqi|43.825|87.617|CN;Omsk|54.989|73.368|RU;Krasnojarsk|56.015|92.893|RU;Petropavlovsk|53.025|158.650|RU;Magadan|59.568|150.808|RU;Adelaide|-34.929|138.601|AU
        Canberra|-35.281|149.129|AU;Hobart|-42.882|147.327|AU;Cairns|-16.919|145.771|AU;Alice Springs|-23.698|133.881|AU;Wellington|-41.286|174.776|NZ;Queenstown|-45.031|168.663|NZ
        Nouméa|-22.276|166.458|NC;Apia|-13.834|-171.770|WS;Rarotonga|-21.237|-159.778|CK;Philadelphia|39.953|-75.165|US;Detroit|42.331|-83.046|US;Minneapolis|44.978|-93.265|US
        Nashville|36.163|-86.781|US;Orlando|28.538|-81.379|US;Austin|30.267|-97.743|US;Phoenix|33.448|-112.074|US;Salt Lake City|40.761|-111.891|US;San Diego|32.716|-117.161|US
        Portland|45.515|-122.679|US;Ottawa|45.421|-75.697|CA;Quebec|46.813|-71.208|CA;Winnipeg|49.895|-97.138|CA;Edmonton|53.546|-113.494|CA;Yellowknife|62.454|-114.372|CA
        Whitehorse|60.721|-135.057|CA;Fairbanks|64.838|-147.716|US;Guadalajara|20.659|-103.349|MX;Monterrey|25.686|-100.316|MX;Guatemala-Stad|14.634|-90.507|GT;San José|9.928|-84.091|CR
        Kingston|17.971|-76.793|JM;Santo Domingo|18.486|-69.931|DO;San Juan|18.466|-66.106|PR;Nassau|25.048|-77.355|BS;Aruba|12.520|-70.035|AW;Barbados|13.098|-59.616|BB
        Trinidad|10.660|-61.508|TT;Martinique|14.616|-61.059|MQ;Medellín|6.244|-75.581|CO;Cartagena|10.391|-75.479|CO;Guayaquil|-2.170|-79.922|EC;Galápagos|-0.743|-90.313|EC
        Cusco|-13.532|-71.967|PE;Asunción|-25.264|-57.576|PY;Mendoza|-32.889|-68.845|AR;Bariloche|-41.133|-71.310|AR;Punta Arenas|-53.164|-70.917|CL;Brasília|-15.794|-47.882|BR
        Belo Horizonte|-19.917|-43.935|BR;Fortaleza|-3.732|-38.527|BR;Belém|-1.456|-48.490|BR;Porto Alegre|-30.035|-51.218|BR;Florianópolis|-27.595|-48.548|BR;Georgetown|6.801|-58.155|GY
        Cayenne|4.922|-52.313|GF;Stanley|-51.697|-57.852|FK;Ilulissat|69.217|-51.100|GL;Sint-Helena|-15.965|-5.711|SH;Tristan da Cunha|-37.067|-12.311|SH
    # Less known: they fill the circle, and the line ends on one only when no better known city fits
    Duinkerken|51.034|2.377|FR;Brest|48.390|-4.486|FR;Saint-Malo|48.649|-2.026|FR;Quimper|47.996|-4.102|FR;Caen|49.183|-0.370|FR;Le Havre|49.494|0.108|FR
    Amiens|49.894|2.296|FR;Metz|49.120|6.176|FR;Nancy|48.693|6.184|FR;Mulhouse|47.750|7.336|FR;Besançon|47.238|6.024|FR;Troyes|48.297|4.074|FR
    Orléans|47.903|1.909|FR;Le Mans|48.006|0.199|FR;Angers|47.478|-0.563|FR;Poitiers|46.580|0.340|FR;La Rochelle|46.160|-1.151|FR;Limoges|45.833|1.262|FR
    Clermont-Ferrand|45.778|3.087|FR;Saint-Étienne|45.440|4.387|FR;Annecy|45.899|6.129|FR;Chamonix|45.924|6.869|FR;Avignon|43.949|4.806|FR;Nîmes|43.837|4.360|FR
    Carcassonne|43.213|2.351|FR;Pau|43.295|-0.370|FR;Lourdes|43.095|-0.046|FR;Toulon|43.124|5.928|FR;Cannes|43.552|7.017|FR;Bastia|42.697|9.450|FR
    Bourges|47.081|2.399|FR;Vannes|47.658|-2.760|FR;Charleroi|50.411|4.444|BE;Namen|50.467|4.872|BE;Hasselt|50.930|5.338|BE;Oostende|51.230|2.920|BE
    Groningen|53.219|6.567|NL;Leeuwarden|53.201|5.800|NL;Zwolle|52.517|6.083|NL;Enschede|52.221|6.894|NL;Utrecht|52.091|5.122|NL;Den Haag|52.070|4.300|NL
    Nijmegen|51.842|5.853|NL;Eindhoven|51.441|5.470|NL;Maastricht|50.851|5.691|NL;Middelburg|51.499|3.610|NL;Münster|51.961|7.626|DE;Dortmund|51.514|7.468|DE
    Essen|51.456|7.012|DE;Bonn|50.737|7.098|DE;Kassel|51.312|9.479|DE;Erfurt|50.978|11.029|DE;Magdeburg|52.120|11.628|DE;Osnabrück|52.279|8.047|DE
    Bielefeld|52.022|8.532|DE;Göttingen|51.541|9.916|DE;Würzburg|49.792|9.954|DE;Mannheim|49.488|8.466|DE;Heidelberg|49.398|8.672|DE;Karlsruhe|49.007|8.404|DE
    Saarbrücken|49.240|6.997|DE;Trier|49.750|6.637|DE;Koblenz|50.356|7.594|DE;Regensburg|49.013|12.102|DE;Passau|48.574|13.461|DE;Augsburg|48.371|10.898|DE
    Ulm|48.401|9.988|DE;Konstanz|47.660|9.175|DE;Chemnitz|50.833|12.921|DE;Cottbus|51.756|14.333|DE;Potsdam|52.391|13.065|DE;Schwerin|53.635|11.401|DE
    Lübeck|53.866|10.687|DE;Flensburg|54.794|9.436|DE;Sylt|54.907|8.310|DE;Emden|53.367|7.207|DE;Oldenburg|53.143|8.214|DE;Braunschweig|52.269|10.521|DE
    Stralsund|54.309|13.082|DE;Görlitz|51.153|14.987|DE;Szczecin|53.429|14.553|PL;Łódź|51.759|19.456|PL;Lublin|51.246|22.568|PL;Białystok|53.133|23.168|PL
    Katowice|50.264|19.024|PL;Rzeszów|50.041|21.999|PL;Olsztyn|53.778|20.480|PL;Toruń|53.013|18.598|PL;Zakopane|49.299|19.950|PL;Pilsen|49.738|13.373|CZ
    Ostrava|49.820|18.262|CZ;Český Krumlov|48.811|14.315|CZ;Karlsbad|50.231|12.872|CZ;Košice|48.717|21.261|SK;Debrecen|47.532|21.627|HU;Szeged|46.253|20.141|HU
    Pécs|46.073|18.233|HU;Győr|47.687|17.650|HU;Klagenfurt|46.624|14.308|AT;Bregenz|47.503|9.747|AT;Lausanne|46.520|6.633|CH;Luzern|47.050|8.309|CH
    Lugano|46.004|8.951|CH;Sankt Moritz|46.498|9.838|CH;Zermatt|46.020|7.749|CH;Interlaken|46.686|7.863|CH;Sankt Gallen|47.424|9.377|CH;Chur|46.850|9.532|CH
    Como|45.810|9.085|IT;Bergamo|45.698|9.677|IT;Brescia|45.541|10.212|IT;Trento|46.067|11.121|IT;Bolzano|46.498|11.354|IT;Udine|46.063|13.236|IT
    Padua|45.406|11.877|IT;Parma|44.801|10.328|IT;Modena|44.647|10.925|IT;Ravenna|44.418|12.204|IT;Rimini|44.060|12.566|IT;Ancona|43.617|13.519|IT
    Perugia|43.111|12.389|IT;Siena|43.318|11.331|IT;Livorno|43.548|10.311|IT;La Spezia|44.102|9.824|IT;Sanremo|43.816|7.776|IT;Aosta|45.737|7.320|IT
    Pescara|42.461|14.214|IT;Foggia|41.462|15.544|IT;Lecce|40.352|18.170|IT;Brindisi|40.632|17.936|IT;Taranto|40.464|17.247|IT;Salerno|40.683|14.768|IT
    Cosenza|39.298|16.254|IT;Reggio Calabria|38.111|15.650|IT;Messina|38.193|15.554|IT;Siracusa|37.075|15.287|IT;Trapani|38.017|12.514|IT;Sassari|40.727|8.560|IT
    Olbia|40.923|9.498|IT;A Coruña|43.362|-8.411|ES;Vigo|42.240|-8.721|ES;Oviedo|43.362|-5.849|ES;Santander|43.462|-3.810|ES;San Sebastián|43.318|-1.981|ES
    Pamplona|42.812|-1.645|ES;Burgos|42.344|-3.697|ES;León|42.599|-5.567|ES;Valladolid|41.652|-4.725|ES;Salamanca|40.970|-5.664|ES;Toledo|39.863|-4.027|ES
    Cáceres|39.476|-6.372|ES;Badajoz|38.879|-6.970|ES;Córdoba|37.888|-4.779|ES;Cádiz|36.527|-6.289|ES;Almería|36.834|-2.464|ES;Murcia|37.992|-1.131|ES
    Tarragona|41.119|1.245|ES;Girona|41.979|2.821|ES;Lleida|41.618|0.620|ES;Castellón|39.986|-0.051|ES;Benidorm|38.541|-0.123|ES;Menorca|39.889|4.265|ES
    Lanzarote|28.963|-13.548|ES;Fuerteventura|28.500|-13.862|ES;Braga|41.545|-8.427|PT;Coimbra|40.203|-8.410|PT;Aveiro|40.641|-8.654|PT;Évora|38.571|-7.909|PT
    Aberdeen|57.150|-2.094|GB;Dundee|56.462|-2.971|GB;Leeds|53.801|-1.549|GB;Sheffield|53.381|-1.470|GB;Nottingham|52.954|-1.158|GB;Bristol|51.455|-2.588|GB
    Southampton|50.910|-1.404|GB;Brighton|50.823|-0.138|GB;Plymouth|50.376|-4.143|GB;Penzance|50.119|-5.537|GB;Norwich|52.630|1.297|GB;Cambridge|52.205|0.122|GB
    Oxford|51.752|-1.258|GB;York|53.960|-1.081|GB;Swansea|51.621|-3.944|GB;Isle of Man|54.150|-4.482|GB;Stornoway|58.209|-6.389|GB;Kirkwall|58.981|-2.960|GB
    Lerwick|60.155|-1.145|GB;Derry|54.997|-7.309|GB;Limerick|52.664|-8.627|IE;Killarney|52.059|-9.504|IE;Kristiansand|58.146|7.996|NO;Ålesund|62.472|6.150|NO
    Lillehammer|61.115|10.466|NO;Narvik|68.438|17.427|NO;Hammerfest|70.663|23.682|NO;Kirkenes|69.727|30.045|NO;Noordkaap|70.982|25.971|NO;Alta|69.969|23.272|NO
    Mo i Rana|66.313|14.142|NO;Uppsala|59.858|17.639|SE;Västerås|59.611|16.545|SE;Örebro|59.275|15.213|SE;Linköping|58.411|15.622|SE;Jönköping|57.783|14.161|SE
    Karlstad|59.402|13.511|SE;Gävle|60.675|17.141|SE;Sundsvall|62.391|17.307|SE;Östersund|63.179|14.636|SE;Umeå|63.826|20.263|SE;Luleå|65.584|22.155|SE
    Visby|57.634|18.294|SE;Helsingborg|56.047|12.694|SE;Falun|60.607|15.627|SE;Aalborg|57.048|9.919|DK;Esbjerg|55.476|8.459|DK;Bornholm|55.100|14.706|DK
    Skagen|57.721|10.583|DK;Oulu|65.012|25.465|FI;Kuopio|62.892|27.678|FI;Jyväskylä|62.242|25.747|FI;Joensuu|62.601|29.763|FI;Vaasa|63.096|21.616|FI
    Kajaani|64.227|27.729|FI;Savonlinna|61.869|28.879|FI;Ivalo|68.659|27.540|FI;Lappeenranta|61.058|28.188|FI;Mariehamn|60.097|19.935|FI;Akureyri|65.683|-18.091|IS
    Egilsstaðir|65.265|-14.395|IS;Höfn|64.254|-15.212|IS;Vík|63.419|-19.006|IS;Ísafjörður|66.075|-23.124|IS;Kangerlussuaq|67.010|-50.689|GL;Tasiilaq|65.614|-37.636|GL
    Qaanaaq|77.467|-69.230|GL;Ittoqqortoormiit|70.485|-21.962|GL;Tartu|58.378|26.729|EE;Pärnu|58.385|24.497|EE;Klaipėda|55.703|21.144|LT;Kaunas|54.899|23.904|LT
    Daugavpils|55.875|26.536|LV;Liepāja|56.505|21.011|LV;Kaliningrad|54.710|20.452|RU;Pskov|57.819|28.332|RU;Veliki Novgorod|58.522|31.270|RU;Petrozavodsk|61.785|34.346|RU
    Vologda|59.220|39.891|RU;Jaroslavl|57.626|39.894|RU;Tver|56.858|35.900|RU;Smolensk|54.782|32.045|RU;Brjansk|53.243|34.364|RU;Koersk|51.730|36.193|RU
    Orjol|52.970|36.063|RU;Toela|54.193|37.618|RU;Rjazan|54.629|39.736|RU;Voronezj|51.672|39.184|RU;Rostov aan de Don|47.236|39.714|RU;Krasnodar|45.035|38.975|RU
    Wolgograd|48.708|44.513|RU;Saratov|51.533|46.034|RU;Samara|53.195|50.101|RU;Nizjni Novgorod|56.296|43.936|RU;Kirov|58.604|49.668|RU;Perm|58.010|56.229|RU
    Oefa|54.735|55.958|RU;Orenburg|51.768|55.097|RU;Syktyvkar|61.669|50.836|RU;Vorkoeta|67.498|64.053|RU;Salechard|66.530|66.603|RU;Tsjeljabinsk|55.160|61.403|RU
    Tjoemen|57.153|65.534|RU;Astrachan|46.350|48.040|RU;Machatsjkala|42.983|47.504|RU;Vitebsk|55.191|30.205|BY;Homel|52.441|30.988|BY;Mahiljow|53.900|30.331|BY
    Hrodna|53.678|23.830|BY;Tsjernihiv|51.498|31.289|UA;Poltava|49.589|34.551|UA;Dnipro|48.465|35.046|UA;Zaporizja|47.839|35.139|UA;Vinnytsja|49.233|28.468|UA
    Oezjhorod|48.621|22.288|UA;Tsjernivtsi|48.292|25.936|UA;Mykolajiv|46.975|31.995|UA;Marioepol|47.097|37.543|UA;Donetsk|48.016|37.803|UA;Cluj-Napoca|46.771|23.624|RO
    Timișoara|45.749|21.209|RO;Iași|47.159|27.602|RO;Brașov|45.657|25.601|RO;Constanța|44.160|28.635|RO;Sibiu|45.793|24.152|RO;Craiova|44.330|23.795|RO
    Varna|43.214|27.915|BG;Burgas|42.504|27.462|BG;Plovdiv|42.136|24.743|BG;Patras|38.246|21.735|GR;Ioannina|39.665|20.854|GR;Kavala|40.937|24.413|GR
    Santorini|36.417|25.432|GR;Mykonos|37.446|25.329|GR;Chania|35.513|24.018|GR;Kos|36.893|27.288|GR;Zakynthos|37.787|20.899|GR;Larissa|39.639|22.419|GR
    Volos|39.362|22.942|GR;Bursa|40.188|29.061|TR;Edirne|41.677|26.556|TR;Çanakkale|40.155|26.414|TR;Bodrum|37.034|27.430|TR;Konya|37.874|32.493|TR
    Kayseri|38.734|35.467|TR;Samsun|41.287|36.330|TR;Trabzon|41.003|39.717|TR;Erzurum|39.904|41.268|TR;Van|38.501|43.372|TR;Diyarbakır|37.914|40.230|TR
    Gaziantep|37.066|37.383|TR;Adana|37.000|35.321|TR;Alanya|36.544|31.999|TR;Göreme|38.643|34.828|TR;Limassol|34.685|33.044|CY;Novi Sad|45.267|19.833|RS
    Niš|43.321|21.896|RS;Mostar|43.343|17.808|BA;Banja Luka|44.772|17.191|BA;Zadar|44.119|15.231|HR;Pula|44.867|13.850|HR;Rijeka|45.327|14.442|HR
    Kotor|42.424|18.771|ME;Ohrid|41.117|20.802|MK;Pristina|42.663|21.165|XK;Batoemi|41.643|41.634|GE;Atyrau|47.094|51.924|KZ;Aqtau|43.651|51.198|KZ
    Aktobe|50.283|57.167|KZ;Astana|51.169|71.449|KZ;Karaganda|49.807|73.088|KZ;Pavlodar|52.287|76.967|KZ;Semey|50.411|80.227|KZ;Shymkent|42.342|69.590|KZ
    Kyzylorda|44.853|65.509|KZ;Nukus|42.460|59.603|UZ;Buchara|39.768|64.421|UZ;Chiva|41.378|60.364|UZ;Doesjanbe|38.559|68.787|TJ;Osj|40.514|72.809|KG
    Turkmenbashi|40.022|52.955|TM;Barnaul|53.348|83.780|RU;Tomsk|56.484|84.948|RU;Kemerovo|55.355|86.087|RU;Oelan-Oede|51.834|107.584|RU;Tsjita|52.034|113.500|RU
    Chabarovsk|48.480|135.072|RU;Blagovesjtsjensk|50.290|127.527|RU;Joezjno-Sachalinsk|46.959|142.738|RU;Norilsk|69.349|88.201|RU;Tiksi|71.638|128.866|RU;Anadyr|64.734|177.514|RU
    Soergoet|61.254|73.396|RU;Chanty-Mansiejsk|61.003|69.019|RU;Bratsk|56.152|101.634|RU;Mirny|62.535|113.961|RU;Tianjin|39.343|117.362|CN;Shenyang|41.806|123.432|CN
    Dalian|38.914|121.615|CN;Changchun|43.817|125.324|CN;Qingdao|36.067|120.383|CN;Nanjing|32.060|118.797|CN;Hangzhou|30.274|120.155|CN;Wuhan|30.593|114.305|CN
    Changsha|28.228|112.939|CN;Chongqing|29.563|106.551|CN;Guiyang|26.647|106.630|CN;Nanning|22.817|108.366|CN;Xiamen|24.480|118.089|CN;Fuzhou|26.074|119.296|CN
    Shenzhen|22.543|114.058|CN;Haikou|20.044|110.199|CN;Sanya|18.253|109.512|CN;Zhengzhou|34.747|113.625|CN;Taiyuan|37.871|112.549|CN;Lanzhou|36.061|103.834|CN
    Xining|36.617|101.778|CN;Yinchuan|38.487|106.231|CN;Hohhot|40.842|111.749|CN;Dunhuang|40.142|94.662|CN;Kashgar|39.470|75.990|CN;Hovd|48.005|91.642|MN
    Pyongyang|39.039|125.762|KP;Jeju|33.500|126.531|KR;Nagoya|35.181|136.906|JP;Hiroshima|34.385|132.455|JP;Fukuoka|33.590|130.402|JP;Sendai|38.268|140.870|JP
    Kagoshima|31.597|130.557|JP;Kaohsiung|22.627|120.301|TW;Peshawar|34.015|71.524|PK;Quetta|30.183|66.996|PK;Amritsar|31.634|74.873|IN;Srinagar|34.084|74.797|IN
    Leh|34.153|77.577|IN;Agra|27.177|78.008|IN;Varanasi|25.318|82.974|IN;Lucknow|26.847|80.947|IN;Patna|25.594|85.138|IN;Ahmedabad|23.023|72.571|IN
    Udaipur|24.585|73.712|IN;Jodhpur|26.238|73.024|IN;Pune|18.520|73.857|IN;Nagpur|21.146|79.088|IN;Bhopal|23.260|77.413|IN;Visakhapatnam|17.687|83.218|IN
    Bhubaneswar|20.296|85.825|IN;Kochi|9.931|76.267|IN;Madurai|9.925|78.120|IN;Guwahati|26.144|91.736|IN;Darjeeling|27.036|88.263|IN;Pokhara|28.210|83.986|NP
    Thimphu|27.472|89.639|BT;Chittagong|22.357|91.784|BD;Mandalay|21.958|96.089|MM;Luang Prabang|19.886|102.135|LA;Hué|16.464|107.596|VN;Da Nang|16.054|108.202|VN
    Nha Trang|12.239|109.197|VN;Siem Reap|13.362|103.860|KH;Krabi|8.086|98.906|TH;Medan|3.595|98.672|ID;Kuching|1.553|110.359|MY;Kota Kinabalu|5.980|116.073|MY
    Brunei|4.903|114.940|BN;Makassar|-5.147|119.432|ID;Surabaya|-7.257|112.752|ID;Lombok|-8.583|116.117|ID;Davao|7.190|125.455|PH;Palawan|9.740|118.735|PH
    Ambon|-3.695|128.181|ID;Jayapura|-2.533|140.718|ID;Dili|-8.556|125.560|TL;Basra|30.508|47.783|IQ;Mosoel|36.341|43.130|IQ;Erbil|36.191|44.009|IQ
    Aleppo|36.202|37.134|SY;Tabriz|38.080|46.292|IR;Isfahan|32.655|51.668|IR;Shiraz|29.592|52.584|IR;Masjhad|36.297|59.606|IR;Bandar Abbas|27.183|56.267|IR
    Medina|24.524|39.569|SA;Mekka|21.389|39.858|SA;Dammam|26.392|49.978|SA;Tabuk|28.383|36.567|SA;Bahrein|26.229|50.586|BH;Salalah|17.019|54.090|OM
    Sanaa|15.369|44.191|YE;Aden|12.785|45.019|YE;Eilat|29.558|34.952|IL;Petra|30.320|35.479|JO;Oran|35.697|-0.633|DZ;Constantine|36.365|6.615|DZ
    Ghardaïa|32.491|3.673|DZ;Tamanrasset|22.785|5.523|DZ;Béchar|31.617|-2.217|DZ;Sfax|34.740|10.760|TN;Djerba|33.876|10.857|TN;Benghazi|32.117|20.067|LY
    Sebha|27.038|14.426|LY;Aswan|24.089|32.899|EG;Sharm-el-Sheikh|27.915|34.330|EG;Siwa|29.203|25.519|EG;Port Soedan|19.616|37.216|SD;Ouarzazate|30.920|-6.893|MA
    Rabat|34.021|-6.841|MA;Nouadhibou|20.942|-17.038|MR;Saint-Louis|16.026|-16.489|SN;Banjul|13.454|-16.579|GM;Bissau|11.864|-15.598|GW;Conakry|9.641|-13.578|GN
    Freetown|8.484|-13.234|SL;Monrovia|6.300|-10.797|LR;Kumasi|6.688|-1.624|GH;Lomé|6.131|1.223|TG;Cotonou|6.366|2.418|BJ;Ouagadougou|12.371|-1.520|BF
    Niamey|13.512|2.112|NE;Agadez|16.974|7.991|NE;Kano|12.002|8.592|NG;Port Harcourt|4.816|7.049|NG;Douala|4.051|9.768|CM;Yaoundé|3.848|11.502|CM
    N'Djamena|12.134|15.056|TD;Bangui|4.394|18.558|CF;Libreville|0.416|9.468|GA;Brazzaville|-4.263|15.242|CG;Kisangani|0.515|25.191|CD;Lubumbashi|-11.661|27.479|CD
    Goma|-1.679|29.222|CD;Juba|4.859|31.571|SS;Asmara|15.322|38.925|ER;Bujumbura|-3.383|29.364|BI;Arusha|-3.387|36.683|TZ;Lilongwe|-13.963|33.787|MW
    Victoria Falls|-17.932|25.831|ZW;Gaborone|-24.628|25.923|BW;Maun|-19.983|23.417|BW;Walvisbaai|-22.957|14.505|NA;Bloemfontein|-29.087|26.160|ZA;Pretoria|-25.747|28.229|ZA
    Port Elizabeth|-33.961|25.602|ZA;Maseru|-29.310|27.478|LS;Beira|-19.844|34.839|MZ;Toliara|-23.351|43.669|MG;Moroni|-11.704|43.240|KM;Hargeisa|9.560|44.065|SO
    Lubango|-14.917|13.492|AO;São Tomé|0.336|6.731|ST;Malabo|3.750|8.783|GQ;Goose Bay|53.302|-60.326|CA;Kuujjuaq|58.104|-68.399|CA;Thunder Bay|48.381|-89.247|CA
    Regina|50.445|-104.619|CA;Saskatoon|52.131|-106.660|CA;Churchill|58.768|-94.165|CA;Inuvik|68.360|-133.723|CA;Banff|51.178|-115.571|CA;Pittsburgh|40.441|-79.996|US
    Cleveland|41.499|-81.694|US;Buffalo|42.886|-78.878|US;Indianapolis|39.768|-86.158|US;St. Louis|38.627|-90.199|US;Kansas City|39.100|-94.579|US;Omaha|41.257|-95.935|US
    Memphis|35.150|-90.049|US;Charlotte|35.227|-80.843|US;Jacksonville|30.332|-81.656|US;Tampa|27.951|-82.458|US;Key West|24.556|-81.780|US;San Antonio|29.425|-98.495|US
    El Paso|31.762|-106.485|US;Albuquerque|35.084|-106.651|US;Oklahoma City|35.468|-97.516|US;Fargo|46.877|-96.790|US;Mount Rushmore|44.080|-103.231|US;Boise|43.615|-116.202|US
    Reno|39.530|-119.814|US;Sacramento|38.582|-121.494|US;Flagstaff|35.198|-111.651|US;Juneau|58.302|-134.420|US;Nome|64.501|-165.406|US;Utqiaġvik|71.290|-156.789|US
    Chihuahua|28.632|-106.069|MX;Cabo San Lucas|22.890|-109.912|MX;Mazatlán|23.249|-106.411|MX;Puerto Vallarta|20.653|-105.225|MX;Acapulco|16.853|-99.823|MX;Oaxaca|17.073|-96.726|MX
    Veracruz|19.173|-96.134|MX;Mérida|20.968|-89.623|MX;Belize|17.505|-88.197|BZ;San Salvador|13.692|-89.218|SV;Tegucigalpa|14.072|-87.192|HN;Managua|12.114|-86.236|NI
    Port-au-Prince|18.594|-72.307|HT;Punta Cana|18.582|-68.405|DO;Guadeloupe|16.241|-61.533|GP;Sint Maarten|18.026|-63.046|SX;Bonaire|12.150|-68.277|BQ;Maracaibo|10.654|-71.650|VE
    Cali|3.452|-76.532|CO;Iquitos|-3.749|-73.254|PE;Arequipa|-16.409|-71.537|PE;Santa Cruz|-17.784|-63.182|BO;Sucre|-19.048|-65.260|BO;Uyuni|-20.460|-66.825|BO
    Antofagasta|-23.650|-70.400|CL;Valparaíso|-33.047|-71.613|CL;Puerto Montt|-41.469|-72.942|CL;Rosario|-32.947|-60.639|AR;Salta|-24.783|-65.412|AR;Mar del Plata|-38.005|-57.543|AR
    Comodoro Rivadavia|-45.864|-67.497|AR;El Calafate|-50.338|-72.265|AR;Iguazú|-25.598|-54.578|AR;Campo Grande|-20.469|-54.620|BR;Cuiabá|-15.601|-56.097|BR;Porto Velho|-8.762|-63.904|BR
    Santarém|-2.443|-54.708|BR;São Luís|-2.530|-44.303|BR;Natal|-5.795|-35.209|BR;Curitiba|-25.429|-49.271|BR;Boa Vista|2.820|-60.672|BR;Townsville|-19.259|146.817|AU
    Gold Coast|-28.017|153.400|AU;Broome|-17.961|122.236|AU;Kalgoorlie|-30.749|121.466|AU;Uluru|-25.240|130.985|AU;Mount Isa|-20.725|139.497|AU;Dunedin|-45.879|170.503|NZ
    Port Vila|-17.734|168.322|VU;Honiara|-9.433|159.950|SB;Tonga|-21.139|-175.204|TO;Palau|7.341|134.479|PW;Saipan|15.185|145.745|MP;Lofoten|68.234|14.568|NO
    Skellefteå|64.750|20.950|SE;Kuusamo|65.966|29.188|FI;Hammamet|36.400|10.616|TN;Sousse|35.826|10.637|TN;Batna|35.556|6.174|DZ
    """.trimIndent().split(';', '\n').mapNotNull { e ->
        val f = e.trim().split('|')
        // The cities after the # line are less known: they fill the circle, after the ones above.
        if (f[0].startsWith("#")) big = false
        if (f.size < 3) null else KnownCity(f[0], f[2].toDouble() to f[1].toDouble(), f.getOrNull(3), big)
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
    val nearestKnown = { p: LonLat -> Known.minBy { angle(p, it.at) }.let { it to kmBetween(p, it.at) } }
    val startKnown = nearestKnown(start).takeIf { it.second < 50 }?.first?.name
    val startName = startKnown ?: Airports.nearest(start.first, start.second)?.takeIf { it.second < 120 }?.first?.city

    // The line ends at a real place (Mark: an ocean is no place): a city about as far away as the trip was long,
    // as close as can be to the way the trip went. Round the world, it is where the laps leave off.
    val lap = theta % (2 * PI)
    val back = lap > PI
    val reachKm = (if (back) 2 * PI - lap else lap) * EARTH_KM
    val tol = reachTol(reachKm)
    class Place(val name: String, val at: LonLat, val country: String?, val known: Boolean, val big: Boolean = false)
    val places = Known.map { Place(it.name, it.at, it.code, true, it.big) } +
        Airports.all().map { Place(it.city, it.lon to it.lat, it.country, false) }
    fun best(from: List<Place>) = from.asSequence()
        .filter { it.name != startName }
        .map { it to kmBetween(start, it.at) }
        .filter { abs(it.second - reachKm) <= tol && it.second > 0.5 }
        .minByOrNull { (pl, dist) ->
            val way = bearingTo(start, pl.at) + if (back) 180.0 else 0.0
            abs(wrap180(way - tripBearing)) / 30.0 + abs(dist - reachKm) / tol
        }?.first
    // A city people know first, in whatever direction, the best known of all first (Riga before Tartu); only
    // without one a big airport's town, then a smaller one.
    val target = if (city != null) Place(city.name, city.at, null, true)
        else best(places.filter { it.big }) ?: best(places.filter { it.known }) ?: best(Airports.all("L").map { Place(it.city, it.lon to it.lat, it.country, false) })
        ?: best(places.filter { !it.known })
    val bearing = target?.let { bearingTo(start, it.at) + if (back) 180.0 else 0.0 } ?: tripBearing
    val to = List(n) { k -> destination(start, bearing, theta * k / (n - 1)) }
    val end = destination(start, bearing, theta)
    val country = target?.country ?: countryAt(context, target?.at ?: end)
    val (title, sub) = if (target != null) target.name to country?.let(::countryName) else {
        val (city, cityKm) = nearestKnown(end)
        when {
            cityKm < 60 -> city.name to country?.let(::countryName)
            country != null -> countryName(country) to "${groupKm(cityKm)} km van ${city.name}"
            else -> seaAt(end.first, end.second) to "${groupKm(cityKm)} km van ${city.name}"
        }
    }

    // Cities close to the circle, spread round it: the best known and nearest first, none in nearly the same direction.
    val cities = if (theta >= PI) emptyList() else {
        val endBearing = bearing
        val tol = reachTol(km.toDouble())
        val near = Known.map { it to kmBetween(start, it.at) }.filter { abs(it.second - km) < tol && it.first.name != startName && it.first.name != title }
            .sortedWith(compareBy({ !it.first.big }, { abs(it.second - km) }))
        val picked = mutableListOf<ReachSpot>()
        val used = mutableListOf(endBearing)
        for ((c, _) in near) {
            // Up to ten, a little over a quarter of a right angle apart: with fewer the north stood empty (Mark).
            if (picked.size >= 10) break
            val b = bearingTo(start, c.at)
            if (used.any { abs(wrap180(it - b)) < 26 }) continue
            // On the circle itself, in the city's direction: a few per cent off, it read as a dot beside the line (Mark).
            val code = (c.code ?: countryAt(context, c.at))?.lowercase()
            picked += ReachSpot(c.name, destination(start, b, theta), b, code, code?.let(::countryName))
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
    // And up and down, as far as the world goes (Mark: the map would not move up or down); in map widths too.
    var panY by remember { mutableFloatStateOf(0f) }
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
    // The map's scale, then how far down and up it may be moved, as the drawing works them out.
    val scale = remember { floatArrayOf(1000f, 0f, 0f) }
    val decay = androidx.compose.animation.rememberSplineBasedDecay<Float>()
    fun move(dx: Float) { pan = (pan - dx / scale[0]).let { it - kotlin.math.round(it) } }
    fun moveY(dy: Float) { panY = (panY + dy / scale[0]).coerceIn(min(scale[1], scale[2]), max(scale[1], scale[2])) }
    var fling by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    Box(Modifier.fillMaxSize().background(sea)) {
        ReachMap(
            trip, plan, dark, story.value, sheetTop, pan, panY, scale, chosen, aim.value, hits,
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    detectDragGestures(
                        onDragStart = { fling?.cancel(); tracker.resetTracking() },
                        onDragEnd = {
                            // Let go while moving, it glides on and slows down, sideways and up or down alike.
                            val v = tracker.calculateVelocity()
                            fling = scope.launch {
                                launch { var last = 0f; AnimationState(0f, v.x).animateDecay(decay) { move(value - last); last = value } }
                                launch { var last = 0f; AnimationState(0f, v.y).animateDecay(decay) { moveY(value - last); last = value } }
                            }
                        },
                    ) { change, drag ->
                        tracker.addPosition(change.uptimeMillis, change.position)
                        change.consume()
                        move(drag.x)
                        moveY(drag.y)
                    }
                }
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
    trip: Trip, plan: ReachPlan, dark: Boolean, p: Float, sheetTop: Float, pan: Float, panY: Float, scale: FloatArray,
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
        // Up and down only as far as the world goes, as in fit: no grey above the top of the map or below its foot.
        val baseY = lerpD(a.y, b.y, wt)
        val downTo = -TOP_Y + (mapBottom - fy) / s - baseY
        val upTo = max(downTo, TOP_Y - fy / s - baseY)
        val cam = Cam(lerpD(a.x, b.x, wt) + pan, baseY + panY.toDouble().coerceIn(downTo, upTo), s)
        scale[0] = s.toFloat()
        scale[1] = downTo.toFloat()
        scale[2] = upTo.toFloat()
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
            return (-2..2).map { Offset(sx(x + it), sy(y)) }
                .filter { it.x in (bounds.left - margin)..(bounds.right + margin) && it.y in (bounds.top - margin)..(bounds.bottom + margin) }
                .sortedBy { abs(it.x - bounds.center.x) }
        }
        fun screenOf(ll: LonLat): Offset? = screensOf(ll).firstOrNull()
        fun label(text: String, at: Offset, grow: Float, outward: Boolean, dot: Float, east: Boolean, crowd: Boolean = false, home: Boolean = false, place: Int? = null) {
            if (grow <= 0f) return
            val kept = sides[text]
            if (kept == -1) return
            // Above or below the map, swiped up or down: its side is worked out once it comes into view, and one that
            // has its side slides out with the map.
            if (kept == null && at.y !in bounds.top..bounds.bottom) return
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
            else Fact(reachPercent(round), "van de omtrek\nvan de aarde", number, small, Modifier.weight(1f))
            Fact(reachPercent(area), "van de oppervlakte\nvan de aarde", number, small, Modifier.weight(1f))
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

/**
 * Whole per cents from 1% up; below that one figure that counts, so a short trip reads 0,5% or 0,02% rather than
 * "<1%" (Mark: that is just the fun of it).
 */
internal fun reachPercent(f: Double, locale: java.util.Locale = Lang.locale): String {
    val pc = f * 100
    if (pc >= 0.995) return "${pc.roundToInt()}%"
    if (pc <= 0) return "0%"
    if (pc < 0.0005) return "<" + String.format(locale, "%.3f%%", 0.001)
    val e = kotlin.math.floor(kotlin.math.log10(pc))
    val step = 10.0.pow(e)
    val one = kotlin.math.round(pc / step) * step
    if (one >= 0.995) return "1%"
    val decimals = (-kotlin.math.floor(kotlin.math.log10(one) + 1e-9)).toInt().coerceIn(1, 3)
    return String.format(locale, "%.${decimals}f%%", one)
}

@Composable
private fun Fact(value: String, label: String, number: TextStyle, small: TextStyle, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp)) {
        Text(value, style = number, maxLines = 1)
        // Two lines each, so the tiles stand the same height.
        Text(label, style = small, maxLines = 2, minLines = 2)
    }
}
