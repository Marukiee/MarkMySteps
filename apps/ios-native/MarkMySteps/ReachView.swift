import SwiftUI
import UIKit

/*
 * How far the trip would have taken you in one straight line, after Reach.kt on Android (Mark, December 2026). A tap
 * on the kilometres under the cover opens this page the way a trip opens. The trip's own route straightens out into
 * one great circle from where it started, aimed at a real city about as far away as the trip was long; the map
 * zooms out; then the line sweeps round once like the leg of a pair of compasses and its tip draws the circle of
 * every place the same distance could have reached. Well-known cities on that circle get a label, and a tap on one
 * turns the line to it.
 *
 * On a flat map: on a globe a circle of thousands of kilometres hugs the edge and looks like nearly the whole earth
 * (Mark). Drawn here rather than with MapKit, so line, circle and camera move as one. Longer than half the earth
 * round, every place is in reach: then the line simply goes round, lap after lap.
 */

// MARK: Geometry, worked out off the main thread

/// A point as longitude and latitude, free of the main actor so the plan can be worked out in the background.
nonisolated struct ReachPt: Sendable, Hashable {
    var lon: Double
    var lat: Double
}

nonisolated enum ReachGeoMath {
    static let earthKm = 6371.0
    static let roundKm = 40075.0
    static let deg = Double.pi / 180
    static let maxLat = 85.0
    /// Lines stop short of the poles, where a flat map stretches them out of all proportion.
    static let penY = mercY(84)
    static let topY = mercY(maxLat)

    static func wrap180(_ d: Double) -> Double { (d.truncatingRemainder(dividingBy: 360) + 540).truncatingRemainder(dividingBy: 360) - 180 }

    /// How far off a place may lie and still count as where the line ends or as on the circle: 2.5% of the
    /// distance, at least 15 km and at most 150 (Mark: 170 km off on a 500 km trip is too much). As reachTol on Android.
    static func tol(_ km: Double) -> Double { min(150, max(15, km * 0.025)) }

    /// How far the line turns from one place to the next, in degrees. The short way round, unless that swings it over
    /// the pole on the start's side while it reaches up there: the flat map stretches that without end, so the line
    /// seemed to grow and its tip left the map (Mark). Then it goes the other way, along the circle past the places.
    static func turn(_ plan: ReachPlan, from: Double, to: Double) -> Double {
        let turn = wrap180(to - from)
        let lat = plan.start.lat
        guard plan.theta / deg + abs(lat) >= 75 else { return turn }
        let pole = wrap180((lat >= 0 ? 0 : 180) - from)
        let crosses = turn > 0 ? (pole > 0 && pole < turn) : (pole < 0 && pole > turn)
        return crosses ? turn - 360 * (turn > 0 ? 1 : -1) : turn
    }

    static func mercY(_ lat: Double) -> Double {
        let f = min(max(lat, -maxLat), maxLat) * deg
        return log(tan(Double.pi / 4 + f / 2)) / (2 * Double.pi)
    }

    static func destination(_ from: ReachPt, _ bearing: Double, _ theta: Double) -> ReachPt {
        let l1 = from.lon * deg, p1 = from.lat * deg, b = bearing * deg
        let p2 = asin(min(1, max(-1, sin(p1) * cos(theta) + cos(p1) * sin(theta) * cos(b))))
        let l2 = l1 + atan2(sin(b) * sin(theta) * cos(p1), cos(theta) - sin(p1) * sin(p2))
        return ReachPt(lon: wrap180(l2 / deg), lat: p2 / deg)
    }

    static func bearing(_ a: ReachPt, _ b: ReachPt) -> Double {
        let p1 = a.lat * deg, p2 = b.lat * deg, dl = (b.lon - a.lon) * deg
        return atan2(sin(dl) * cos(p2), cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)) / deg
    }

    /// The angle between two points on the globe, in degrees.
    static func angle(_ a: ReachPt, _ b: ReachPt) -> Double {
        let p1 = a.lat * deg, p2 = b.lat * deg
        let d = sin(p1) * sin(p2) + cos(p1) * cos(p2) * cos((b.lon - a.lon) * deg)
        return acos(min(1, max(-1, d))) / deg
    }

    static func km(_ a: ReachPt, _ b: ReachPt) -> Double { angle(a, b) * deg * earthKm }

    static func unit(_ p: ReachPt) -> SIMD3<Double> {
        let l = p.lon * deg, f = p.lat * deg
        return SIMD3(cos(f) * cos(l), cos(f) * sin(l), sin(f))
    }

    static func lonLat(_ v: SIMD3<Double>) -> ReachPt {
        ReachPt(lon: atan2(v.y, v.x) / deg, lat: atan2(v.z, (v.x * v.x + v.y * v.y).squareRoot()) / deg)
    }

    /// The point `t` of the way from `a` to `b` along the globe.
    static func slerp(_ a: SIMD3<Double>, _ b: SIMD3<Double>, _ t: Double) -> SIMD3<Double> {
        let dot = min(1, max(-1, (a * b).sum()))
        let w = acos(dot)
        if w < 1e-9 { return a }
        let s = sin(w)
        if s < 1e-6 {
            // Almost opposite: go straight through, then push back out to the surface.
            let v = a + (b - a) * t
            let n = max(1e-9, (v * v).sum().squareRoot())
            return v / n
        }
        return a * (sin((1 - t) * w) / s) + b * (sin(t * w) / s)
    }

    static func grouped(_ km: Double) -> String {
        (Int((km / 10).rounded()) * 10).formatted(.number.locale(Locale(identifier: "nl_NL")))
    }

    static func countryName(_ code: String) -> String {
        Format.country(code)
    }
}

/// The curves of the Android page: Material's emphasized and standard easing.
nonisolated struct ReachEase: Sendable {
    let x1: Double, y1: Double, x2: Double, y2: Double

    func callAsFunction(_ x: Double) -> Double {
        if x <= 0 { return 0 }
        if x >= 1 { return 1 }
        // x(t) only rises, so halving the interval finds t safely.
        var lo = 0.0, hi = 1.0, t = x
        for _ in 0..<24 {
            t = (lo + hi) / 2
            if Self.bez(t, x1, x2) < x { lo = t } else { hi = t }
        }
        return Self.bez(t, y1, y2)
    }

    private static func bez(_ t: Double, _ a: Double, _ b: Double) -> Double {
        let u = 1 - t
        return 3 * u * u * t * a + 3 * u * t * t * b + t * t * t
    }

    static let emphasized = ReachEase(x1: 0.2, y1: 0, x2: 0, y2: 1)
    static let standard = ReachEase(x1: 0.4, y1: 0, x2: 0.2, y2: 1)
}

/*
 * Cities people know, to name the places on the circle and where the line ends. Airports are too many and too
 * small for that ("Cat Hill"), so a short list by hand: name, latitude, longitude. The same list as Android.
 */
nonisolated enum ReachKnown {
    static let all: [(name: String, at: ReachPt)] = {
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
        """
        .split(whereSeparator: { $0 == ";" || $0 == "\n" })
        .compactMap { entry in
            let f = entry.trimmingCharacters(in: .whitespaces).split(separator: "|")
            guard f.count == 3, let lat = Double(f[1]), let lon = Double(f[2]) else { return nil }
            return (name: String(f[0]), at: ReachPt(lon: lon, lat: lat))
        }
    }()

    /// Seas by rough boxes: enough to say where out on the water a line ends.
    static func sea(_ lon: Double, _ lat: Double) -> String {
        let atlanticWest: Double = lat < -55 ? -65 : lat < 8 ? -70 : lat < 18 ? -84 : lat < 31 ? -98 : -100
        switch true {
        case lat > 66: return "Noordelijke IJszee"
        case lat < -60: return "Zuidelijke Oceaan"
        case (30...46).contains(lat) && (-6...36.5).contains(lon): return "Middellandse Zee"
        case (40.5...47).contains(lat) && (27...42).contains(lon): return "Zwarte Zee"
        case (53.5...66).contains(lat) && (9.5...30.5).contains(lon): return "Oostzee"
        case (51...61).contains(lat) && (-4...9.5).contains(lon): return "Noordzee"
        case (18...31).contains(lat) && (-98 ... -81).contains(lon): return "Golf van Mexico"
        case (8...18).contains(lat) && (atlanticWest ... -60).contains(lon): return "Caribische Zee"
        case (12...30).contains(lat) && (32...43.5).contains(lon): return "Rode Zee"
        case (24...30.5).contains(lat) && (47.5...56.5).contains(lon): return "Perzische Golf"
        case (atlanticWest...20).contains(lon): return "Atlantische Oceaan"
        case (0...23).contains(lat) && (105...121).contains(lon): return "Zuid-Chinese Zee"
        case lat < 30 && (20...120).contains(lon): return "Indische Oceaan"
        case lat < -10 && (120...147).contains(lon): return "Indische Oceaan"
        default: return "Stille Oceaan"
        }
    }
}

/// The countries with their holes (countries110.json), to say which country a point lies in and to draw borders.
nonisolated enum ReachCountries {
    struct Country: Sendable {
        let code: String
        /// Polygons, each its outer ring then its holes, every ring as flat lon, lat pairs.
        let polys: [[[Double]]]
    }

    static let all: [Country] = {
        guard let url = Bundle.main.url(forResource: "countries110", withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let list = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else { return [] }
        return list.compactMap { o in
            guard let code = o["c"] as? String, let polys = o["p"] as? [[[[Double]]]] else { return nil }
            return Country(code: code, polys: polys.map { poly in poly.map { ring in ring.flatMap { $0 } } })
        }
    }()

    private static func inRing(_ r: [Double], _ x: Double, _ y: Double) -> Bool {
        var inside = false
        let n = r.count / 2
        guard n > 2 else { return false }
        var j = n - 1
        for i in 0..<n {
            let xi = r[2 * i], yi = r[2 * i + 1], xj = r[2 * j], yj = r[2 * j + 1]
            if (yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi { inside.toggle() }
            j = i
        }
        return inside
    }

    /// The country code (lower case) of the country a point lies in.
    static func at(_ p: ReachPt) -> String? {
        all.first { c in
            c.polys.contains { poly in
                guard let outer = poly.first, inRing(outer, p.lon, p.lat) else { return false }
                return !poly.dropFirst().contains { inRing($0, p.lon, p.lat) }
            }
        }?.code.lowercased()
    }
}

// MARK: The plan

/// A place on the circle: its name, where the line would end there, the way to it, its flag and the line under it.
nonisolated struct ReachSpot: Sendable {
    let name: String
    let at: ReachPt
    let bearing: Double
    let code: String?
    let sub: String?
}

/// A city trip: every place slept at lies within `spreadKm` of the main one (the one with the most nights), and home,
/// the first home airport, at least `homeKm` away. What it is worth then is how far it is from home, not the few
/// kilometres walked there (Mark, 13 Dec 2026): the km tile says "km van huis" and the page draws the line from home.
/// The way there and back are no stops and a day trip sits inside its stop, so neither breaks a city trip. As CityTrip on Android.
enum CityTrip {
    static let spreadKm = 60.0
    static let homeKm = 100.0

    nonisolated struct City: Sendable {
        let name: String
        let at: ReachPt
        let home: ReachPt
        let km: Int
    }

    static func of(_ trip: Trip) -> City? {
        // First on a tie, like maxByOrNull on Android (max(by:) alone would keep the last).
        guard var main = trip.stops.first else { return nil }
        for s in trip.stops.dropFirst() where s.nights > main.nights { main = s }
        func pt(_ p: LonLat) -> ReachPt { ReachPt(lon: p.lon, lat: p.lat) }
        let at = pt(main.at)
        if trip.stops.contains(where: { ReachGeoMath.km(at, pt($0.at)) > spreadKm }) { return nil }
        let home = pt(HomeAirports.points.first ?? Demo.homeAirport)
        let km = ReachGeoMath.km(home, at)
        return km < homeKm ? nil : City(name: main.name, at: at, home: home, km: Int(km.rounded()))
    }
}

/// What the straight line works out to, for one trip.
nonisolated struct ReachPlan: Sendable {
    let km: Int
    let start: ReachPt
    /// Compass direction of the line, in degrees from north.
    let bearing: Double
    /// The line's length as an angle on the globe, in radians.
    let theta: Double
    /// The route, evenly spaced, and where each of its points lands on the straight line.
    let from: [ReachPt]
    let to: [ReachPt]
    let end: ReachPt
    let startName: String?
    /// Where the line ends: a city, or failing that a country or a sea with how far that is from a city people know.
    let endTitle: String
    let endSub: String?
    let endCode: String?
    /// Well-known cities about as far from the start as the line is long, on the circle in their direction.
    let cities: [ReachSpot]
    /// A city trip: the line runs from home to the city, as long as it is from home (see `CityTrip`).
    var fromHome = false

    /// Where the line ends first, then the cities: tapping one turns the line to it.
    var spots: [ReachSpot] { [ReachSpot(name: endTitle, at: end, bearing: bearing, code: endCode, sub: endSub)] + cities }
    /// Past half the earth round, the circle is everything: no circle, the line goes round instead.
    var everywhere: Bool { theta >= .pi }
    var laps: Double { Double(km) / ReachGeoMath.roundKm }
    /// Round the world: a dot runs the line, a little longer for more laps.
    var runSeconds: Double { min(max(laps * 1.2, 1.5), 4.0) }
    /// When the map gets to where the line ends (seconds into the story).
    var endAt: Double { everywhere ? 1.95 + runSeconds : 3.45 }
    /// The whole story, the cities popping in one after the other at its end.
    var length: Double { endAt + 0.8 + 0.12 * Double(cities.count) }

    /// The plan for a route of `km` kilometres, or nil without kilometres or a route to start from.
    static func make(km: Int, raw: [ReachPt], airports: [FlightAirports.Airport], city: CityTrip.City? = nil) -> ReachPlan? {
        typealias M = ReachGeoMath
        guard km > 0, let first = raw.first else { return nil }
        // The route at even steps along its own length, so each point lands an even step along the line.
        var cum = [Double](repeating: 0, count: raw.count)
        for i in raw.indices.dropFirst() { cum[i] = cum[i - 1] + M.angle(raw[i - 1], raw[i]) }
        let total = cum.last ?? 0
        let n = 400
        // A city trip starts on the city and the line grows from there back home; otherwise the route straightens out.
        let from: [ReachPt] = (0..<n).map { k in
            if let city { return city.at }
            guard total > 0, raw.count > 1 else { return first }
            let at = total * Double(k) / Double(n - 1)
            var lo = 0, hi = raw.count - 1
            while hi - lo > 1 { let mid = (lo + hi) / 2; if cum[mid] <= at { lo = mid } else { hi = mid } }
            let span = cum[hi] - cum[lo]
            let t = span > 0 ? (at - cum[lo]) / span : 0
            return M.lonLat(M.slerp(M.unit(raw[lo]), M.unit(raw[hi]), t))
        }
        let start = first
        let far = raw.max { M.angle(start, $0) < M.angle(start, $1) } ?? start
        let tripBearing = M.angle(start, far) < 0.01 ? 90 : M.bearing(start, far)
        let theta = Double(km) / M.earthKm
        func nearestKnown(_ p: ReachPt) -> (name: String, km: Double) {
            let best = ReachKnown.all.min { M.angle(p, $0.at) < M.angle(p, $1.at) }!
            return (best.name, M.km(p, best.at))
        }
        let startKnown = nearestKnown(start)
        let startAirport = airports.map { ($0, M.km(start, ReachPt(lon: $0.lon, lat: $0.lat))) }.min { $0.1 < $1.1 }
        let startName: String? = startKnown.km < 50 ? startKnown.name : startAirport.flatMap { $0.1 < 120 ? $0.0.city : nil }

        // The line ends at a real place (Mark: an ocean is no place): a city about as far away as the trip was long,
        // as close as can be to the way the trip went. Round the world, it is where the laps leave off.
        let lap = theta.truncatingRemainder(dividingBy: 2 * .pi)
        let back = lap > .pi
        let reachKm = (back ? 2 * .pi - lap : lap) * M.earthKm
        let tol = ReachGeoMath.tol(reachKm)
        struct Place { let name: String; let at: ReachPt; let country: String?; let large: Bool }
        let known = ReachKnown.all.map { Place(name: $0.name, at: $0.at, country: nil, large: true) }
        let fields = airports.map { Place(name: $0.city, at: ReachPt(lon: $0.lon, lat: $0.lat), country: $0.country, large: $0.size == "L") }
        func best(_ list: [Place]) -> Place? {
            var pick: Place?
            var score = Double.greatestFiniteMagnitude
            for pl in list where pl.name != startName {
                let dist = M.km(start, pl.at)
                guard abs(dist - reachKm) <= tol, dist > 0.5 else { continue }
                let way = M.bearing(start, pl.at) + (back ? 180 : 0)
                let s = abs(M.wrap180(way - tripBearing)) / 30 + abs(dist - reachKm) / tol
                if s < score { score = s; pick = pl }
            }
            return pick
        }
        // A city people know first, in whatever direction; only without one a big airport's town, then a smaller one.
        let target = city.map { Place(name: $0.name, at: $0.at, country: nil, large: true) } ?? best(known) ?? best(fields.filter(\.large)) ?? best(fields)
        let bearing = target.map { M.bearing(start, $0.at) + (back ? 180 : 0) } ?? tripBearing
        let to = (0..<n).map { k in M.destination(start, bearing, theta * Double(k) / Double(n - 1)) }
        let end = M.destination(start, bearing, theta)
        let country = target?.country?.lowercased() ?? ReachCountries.at(target?.at ?? end)
        let title: String
        let sub: String?
        if let target {
            title = target.name
            sub = country.map(M.countryName)
        } else {
            let city = nearestKnown(end)
            if city.km < 60 { title = city.name; sub = country.map(M.countryName) }
            else if let country { title = M.countryName(country); sub = "\(M.grouped(city.km)) km van \(city.name)" }
            else { title = ReachKnown.sea(end.lon, end.lat); sub = "\(M.grouped(city.km)) km van \(city.name)" }
        }

        // Cities close to the circle, spread round it: the nearest first, none in nearly the same direction.
        var cities: [ReachSpot] = []
        if theta < .pi {
            let near = ReachKnown.all.map { ($0, M.km(start, $0.at)) }
                .filter { abs($0.1 - Double(km)) < ReachGeoMath.tol(Double(km)) && $0.0.name != startName && $0.0.name != title }
                .sorted { abs($0.1 - Double(km)) < abs($1.1 - Double(km)) }
            var used = [bearing]
            for (c, _) in near {
                if cities.count >= 8 { break }
                let b = M.bearing(start, c.at)
                if used.contains(where: { abs(M.wrap180($0 - b)) < 32 }) { continue }
                // On the circle itself, in the city's direction: a few per cent off, it read as a dot beside the line (Mark).
                let code = ReachCountries.at(c.at)
                cities.append(ReachSpot(name: c.name, at: M.destination(start, b, theta), bearing: b, code: code, sub: code.map(M.countryName)))
                used.append(b)
            }
        }
        return ReachPlan(km: km, start: start, bearing: bearing, theta: theta, from: from, to: to, end: end, startName: startName,
                         endTitle: title, endSub: sub, endCode: country, cities: cities, fromHome: city != nil)
    }
}

// MARK: The flat world

/// Map coordinates: x in world widths with the start's meridian at 0, y as Mercator.
nonisolated struct ReachBox2: Sendable {
    let x0: Double, y0: Double, x1: Double, y1: Double
}

/// The land and the borders between countries, as one flat world with the start's meridian in the middle. The
/// detailed coast for a close view, the light one once zoomed out (the same look, far less to draw).
nonisolated struct ReachWorld: @unchecked Sendable {
    let land50: Path
    let land110: Path
    let borders: Path
    /// How far the land reaches either side of this world, in map widths: which copies of it are in view.
    let minX: Double
    let maxX: Double

    private static func rings(_ name: String) -> [[Double]] {
        guard let url = Bundle.main.url(forResource: name, withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let raw = try? JSONSerialization.jsonObject(with: data) as? [[[Double]]] else { return [] }
        return raw.map { ring in ring.flatMap { $0 } }
    }

    private static func land(_ name: String, lon0: Double) -> (path: Path, minX: Double, maxX: Double) {
        typealias M = ReachGeoMath
        var path = Path()
        var minX = -0.51, maxX = 0.51
        for pts in rings(name) {
            let n = pts.count / 2
            guard n >= 3 else { continue }
            // Unrolled from its first point, then moved by whole worlds so its middle is on this one: Eurasia started
            // past the far edge from Reykjavik, sat a world off and only showed with the next copy in view (Mark).
            var xs = [Double](repeating: 0, count: n)
            xs[0] = M.wrap180(pts[0] - lon0) / 360
            var lo = xs[0], hi = xs[0]
            for i in 1..<n {
                xs[i] = xs[i - 1] + M.wrap180(pts[2 * i] - pts[2 * i - 2]) / 360
                lo = min(lo, xs[i]); hi = max(hi, xs[i])
            }
            let shift = -((lo + hi) / 2).rounded()
            minX = min(minX, lo + shift); maxX = max(maxX, hi + shift)
            let x0 = xs[0] + shift, x = xs[n - 1] + shift
            path.move(to: CGPoint(x: x0, y: M.mercY(pts[1])))
            var meanLat = pts[1]
            for i in 1..<n {
                path.addLine(to: CGPoint(x: xs[i] + shift, y: M.mercY(pts[2 * i + 1])))
                meanLat += pts[2 * i + 1]
            }
            // A ring all the way round (Antarctica) closes over its pole, not straight back across the map.
            if abs(x - x0) > 0.5 {
                let py: Double = meanLat > 0 ? 3 : -3
                path.addLine(to: CGPoint(x: x, y: py))
                path.addLine(to: CGPoint(x: x0, y: py))
            }
            path.closeSubpath()
        }
        return (path, minX, maxX)
    }

    static func build(lon0: Double) -> ReachWorld {
        typealias M = ReachGeoMath
        // Borders: the edges two countries share (the coast is the land's own edge already).
        var seen: [Int64: Int] = [:]
        var edges: [(Double, Double, Double, Double)] = []
        func key(_ a: Double, _ b: Double) -> Int64 { (Int64((a * 100).rounded()) + 20000) * 40000 + (Int64((b * 100).rounded()) + 20000) }
        for (ci, c) in ReachCountries.all.enumerated() {
            for poly in c.polys { for r in poly {
                let m = r.count / 2
                guard m > 1 else { continue }
                for i in 0..<(m - 1) {
                    let ka = key(r[2 * i], r[2 * i + 1]), kb = key(r[2 * i + 2], r[2 * i + 3])
                    let k = ka < kb ? ka &* 31 &+ kb : kb &* 31 &+ ka
                    if let other = seen[k] {
                        if other != ci { edges.append((r[2 * i], r[2 * i + 1], r[2 * i + 2], r[2 * i + 3])) }
                    } else {
                        seen[k] = ci
                    }
                }
            } }
        }
        var borders = Path()
        for e in edges where abs(e.2 - e.0) <= 180 {
            let xa = M.wrap180(e.0 - lon0) / 360
            let xb = xa + (e.2 - e.0) / 360
            borders.move(to: CGPoint(x: xa, y: M.mercY(e.1)))
            borders.addLine(to: CGPoint(x: xb, y: M.mercY(e.3)))
        }
        let l50 = land("land50", lon0: lon0), l110 = land("land110", lon0: lon0)
        return ReachWorld(land50: l50.path, land110: l110.path, borders: borders, minX: min(l50.minX, l110.minX), maxX: max(l50.maxX, l110.maxX))
    }
}

/// Map coordinates of a line, in pieces: x stays within reach of the middle copy, and the poles are left out.
nonisolated func reachPieces(_ n: Int, _ lon0: Double, _ at: (Int) -> ReachPt) -> [[CGPoint]] {
    typealias M = ReachGeoMath
    var out: [[CGPoint]] = []
    var cur: [CGPoint] = []
    var x = 0.0, prevLon = 0.0
    var prev: CGPoint?
    func flush() { if cur.count >= 2 { out.append(cur) }; cur = [] }
    for i in 0..<n {
        let p = at(i)
        x = i == 0 ? M.wrap180(p.lon - lon0) / 360 : x + M.wrap180(p.lon - prevLon) / 360
        prevLon = p.lon
        let y = M.mercY(p.lat)
        if abs(y) > M.penY { flush(); prev = nil; continue }
        if x > 0.75 || x < -0.75 {
            // Past the edge of the map: carry on from the other side, the last point with it so nothing breaks.
            let shift: Double = x > 0.75 ? -1 : 1
            cur.append(CGPoint(x: x, y: y))
            flush()
            if let prev { cur.append(CGPoint(x: prev.x + shift, y: prev.y)) }
            x += shift
        }
        cur.append(CGPoint(x: x, y: y))
        prev = CGPoint(x: x, y: y)
    }
    flush()
    return out
}

nonisolated private func reachBounds(_ ps: [[CGPoint]]) -> ReachBox2? {
    var x0 = Double.greatestFiniteMagnitude, y0 = Double.greatestFiniteMagnitude
    var x1 = -Double.greatestFiniteMagnitude, y1 = -Double.greatestFiniteMagnitude
    for p in ps { for q in p { x0 = min(x0, q.x); x1 = max(x1, q.x); y0 = min(y0, q.y); y1 = max(y1, q.y) } }
    return x0 > x1 ? nil : ReachBox2(x0: x0, y0: y0, x1: x1, y1: y1)
}

/// Everything worked out once for a plan: the route and the circle in map coordinates, and what each camera shows.
nonisolated struct ReachShapes: @unchecked Sendable {
    let route: [[CGPoint]]
    let rimPieces: [[CGPoint]]
    /// The filled circle for the copies one world left, here and one world right; nil round the world.
    let fills: [(path: Path, eo: Bool)]?
    let wraps: Bool
    let before: ReachBox2
    let after: ReachBox2

    init(_ plan: ReachPlan) {
        typealias M = ReachGeoMath
        let lon0 = plan.start.lon
        let route = reachPieces(plan.from.count, lon0) { plan.from[$0] }
        self.route = route
        // The rim as one continuous ring (x unbroken), for the filled circle.
        var rim: [CGPoint]? = nil
        if !plan.everywhere {
            var ring: [CGPoint] = []
            var x = 0.0, prev = 0.0
            for k in 0...360 {
                let p = M.destination(plan.start, plan.bearing + Double(k), plan.theta)
                x = k == 0 ? M.wrap180(p.lon - lon0) / 360 : x + M.wrap180(p.lon - prev) / 360
                prev = p.lon
                ring.append(CGPoint(x: x, y: M.mercY(p.lat)))
            }
            rim = ring
        }
        let rimPieces = plan.everywhere ? [] : reachPieces(361, lon0) { M.destination(plan.start, plan.bearing + Double($0), plan.theta) }
        self.rimPieces = rimPieces
        let wraps = rim.map { abs($0[$0.count - 1].x - $0[0].x) > 0.5 } ?? false
        self.wraps = wraps
        let before = reachBounds(route) ?? ReachBox2(x0: -0.01, y0: -0.01, x1: 0.01, y1: 0.01)
        self.before = before
        if plan.everywhere {
            // Everything is in reach: as tall as the map, wide enough for where it starts and where it ends.
            let xe = M.wrap180(plan.end.lon - lon0) / 360
            after = ReachBox2(x0: min(0, xe) - 0.15, y0: -M.topY, x1: max(0, xe) + 0.15, y1: M.topY)
        } else if wraps || plan.theta > .pi / 2 {
            // Round a pole or more than half the earth: the whole width, as much height as the circle needs.
            let ys = rimPieces.flatMap { $0.map(\.y) }
            let degs = plan.theta / M.deg
            let north = 90 - plan.start.lat < degs
            let south = 90 + plan.start.lat < degs
            after = ReachBox2(x0: -0.5, y0: south ? -M.topY : (ys.min() ?? -M.topY), x1: 0.5, y1: north ? M.topY : (ys.max() ?? M.topY))
        } else {
            after = reachBounds(rimPieces) ?? before
        }
        fills = rim.map { r in (-1...1).map { k in ReachShapes.fill(plan, r, k) } }
    }

    /// Everything the circle covers, as a path in map coordinates, for the copy `k` worlds over.
    private static func fill(_ plan: ReachPlan, _ ring: [CGPoint], _ k: Int) -> (path: Path, eo: Bool) {
        let degs = plan.theta / ReachGeoMath.deg
        let capN = 90 - plan.start.lat < degs
        let capS = 90 + plan.start.lat < degs
        let wraps = abs(ring[ring.count - 1].x - ring[0].x) > 0.5
        let dk = Double(k)
        func add(_ path: inout Path, pole: Double?) {
            path.move(to: CGPoint(x: ring[0].x + dk, y: ring[0].y))
            for q in ring.dropFirst() { path.addLine(to: CGPoint(x: q.x + dk, y: q.y)) }
            if wraps, let pole {
                path.addLine(to: CGPoint(x: ring[ring.count - 1].x + dk, y: pole))
                path.addLine(to: CGPoint(x: ring[0].x + dk, y: pole))
            }
            path.closeSubpath()
        }
        var path = Path()
        if degs <= 90 {
            add(&path, pole: capN ? 3 : capS ? -3 : nil)
            return (path, false)
        }
        // More than half the earth: all of it, less the cap round the far side.
        path.addRect(CGRect(x: dk - 0.5, y: -3, width: 1, height: 6))
        add(&path, pole: !capN ? 3 : !capS ? -3 : nil)
        return (path, true)
    }
}

/// The built worlds, kept for the app's life: opening the page again draws at once.
@MainActor private var reachWorlds: [Double: ReachWorld] = [:]

/// A trip's plan and shapes, worked out while its page is open (ReachView.prepare), so the km page draws its map
/// from the first frame of the zoom instead of a grey page for half a second.
struct ReachReady {
    let plan: ReachPlan
    let shapes: ReachShapes
}

@MainActor private var reachReady: [String: ReachReady] = [:]

/// What the drawing hands back to the page: where the labels are (to tap) and which side each one took.
final class ReachMarks {
    var hits: [(rect: CGRect, spot: Int)] = []
    /// Which side of its dot each label went to (-1: no room), decided once on the settled map and kept: swiping
    /// sideways moved them to the other side as they neared an edge (Mark).
    var sides: [String: Int] = [:]
    var scale: Double = 1000
    var panned = false
}

// MARK: The page

struct ReachView: View {
    let trip: Trip
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var scheme
    @State private var plan: ReachPlan?
    @State private var shapes: ReachShapes?
    @State private var world: ReachWorld?
    @State private var started: Date?
    /// The place the line points at: where it ended at first, or a city tapped on the map (Mark).
    @State private var chosen = 0
    @State private var aimFrom = 0.0
    @State private var aimTo = 0.0
    @State private var aimAt = Date.distantPast
    /// Swiped sideways the map goes on round the world, so the whole circle can be seen (Mark); in world widths.
    @State private var panBase = 0.0
    @State private var flingSpeed = 0.0
    @State private var flingAt = Date.distantPast
    @State private var ticking = true
    @State private var tickUntil = Date.distantPast
    @State private var sheetTop: CGFloat = 0
    @State private var topInset: CGFloat = 0
    @State private var marks = ReachMarks()

    private static let flingTau = 0.35

    init(trip: Trip) {
        self.trip = trip
        if let ready = reachReady[Self.key(trip)] {
            _plan = State(initialValue: ready.plan)
            _shapes = State(initialValue: ready.shapes)
            _world = State(initialValue: reachWorlds[ready.plan.start.lon])
            _aimFrom = State(initialValue: ready.plan.bearing)
            _aimTo = State(initialValue: ready.plan.bearing)
        }
    }

    private static func raw(_ trip: Trip) -> [ReachPt] {
        let segments = trip.segments.flatMap { $0 }
        return (segments.isEmpty ? (trip.route.isEmpty ? trip.stopDots : trip.route) : segments).map { ReachPt(lon: $0.lon, lat: $0.lat) }
    }

    /// A city trip goes from home to the city (a test's own kilometres still go the trip's way).
    private static func city(_ trip: Trip) -> CityTrip.City? { Launch.reachKm == nil ? CityTrip.of(trip) : nil }

    private static func km(_ trip: Trip) -> Int { city(trip)?.km ?? Launch.reachKm ?? trip.km ?? 0 }

    private static func key(_ trip: Trip) -> String { "\(trip.id)|\(km(trip))|\(raw(trip).count)|\(city(trip) != nil)" }

    /// Works the page out ahead, from the trip page, so opening it is instant. Nil when there is no line to draw.
    @discardableResult
    static func prepare(_ trip: Trip, priority: TaskPriority = .utility) async -> ReachReady? {
        let id = Self.key(trip)
        if let ready = reachReady[id] { return ready }
        let city = Self.city(trip)
        let points = city.map { [$0.home, $0.at] } ?? Self.raw(trip), length = Self.km(trip)
        let airports = await FlightAirports.shared.all("LM")
        guard let made = await Task.detached(priority: priority, operation: { ReachPlan.make(km: length, raw: points, airports: airports, city: city) }).value
        else { return nil }
        let built = await Task.detached(priority: priority, operation: { ReachShapes(made) }).value
        let ready = ReachReady(plan: made, shapes: built)
        reachReady[id] = ready
        _ = await Self.world(made.start.lon, priority: priority)
        return ready
    }

    /// The land and borders around a start, kept for the app's life; at most a few, they are not small.
    private static func world(_ lon0: Double, priority: TaskPriority) async -> ReachWorld {
        if let ready = reachWorlds[lon0] { return ready }
        let built = await Task.detached(priority: priority, operation: { ReachWorld.build(lon0: lon0) }).value
        if reachWorlds.count >= 3, let old = reachWorlds.keys.first(where: { $0 != lon0 }) { reachWorlds[old] = nil }
        reachWorlds[lon0] = built
        return built
    }

    var body: some View {
        ZStack(alignment: .bottom) {
            TimelineView(.animation(paused: !ticking)) { tl in
                Canvas(opaque: true) { ctx, size in
                    render(&ctx, size, now: ticking ? tl.date : .now)
                }
            }
            .ignoresSafeArea()
            .gesture(ReachPan(onBegin: beginPan, onChange: { dx in panBase -= Double(dx) / marks.scale }, onEnd: endPan))
            .onTapGesture(coordinateSpace: .global) { at in
                if let hit = marks.hits.last(where: { $0.rect.contains(at) }) { choose(hit.spot) }
            }
            .accessibilityRepresentation {
                VStack {
                    ForEach(Array((plan?.spots ?? []).enumerated()), id: \.offset) { i, spot in
                        Button(spot.name) { choose(i) }
                    }
                }
            }
            if let plan {
                ReachSheet(plan: plan, spot: plan.spots[min(chosen, plan.spots.count - 1)])
                    .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).minY } action: { sheetTop = $0 }
            }
        }
        .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.top } action: { if $0 > 0 { topInset = $0 } }
        .background(scheme == .dark ? Color(hex: 0x14181C) : Color(hex: 0xC8CBC8))
        .navigationTitle("")
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
        // The whole screen is the map and its panel, as on Android: the tab bar steps aside while it is open.
        .toolbar(.hidden, for: .tabBar)
        .task { await load() }
    }

    private func load() async {
        if plan == nil {
            // Not worked out ahead (opened straight away, or a debug start): now, at full speed.
            guard let ready = await Self.prepare(trip, priority: .userInitiated) else {
                dismiss()
                return
            }
            plan = ready.plan
            shapes = ready.shapes
            aimFrom = ready.plan.bearing
            aimTo = ready.plan.bearing
        }
        guard let plan else { return }
        if started == nil {
            started = .now
            keepTicking(for: plan.length + 0.2)
        }
        if world == nil { world = await Self.world(plan.start.lon, priority: .userInitiated) }
    }

    /// The timeline runs while something moves, and rests once everything stands still.
    private func keepTicking(for seconds: Double) {
        let until = Date.now.addingTimeInterval(seconds)
        if until > tickUntil { tickUntil = until }
        ticking = true
        Task {
            try? await Task.sleep(for: .seconds(seconds + 0.05))
            if Date.now >= tickUntil { ticking = false }
        }
    }

    /// How long the line takes to turn: as before up to half a circle, longer the further it goes round.
    private var aimSeconds: Double { 0.65 * max(1, abs(aimTo - aimFrom) / 180) }

    private func aim(_ now: Date) -> Double {
        let t = min(max(now.timeIntervalSince(aimAt) / aimSeconds, 0), 1)
        return aimFrom + (aimTo - aimFrom) * ReachEase.emphasized(t)
    }

    private func flingOffset(_ now: Date) -> Double {
        let dt = max(0, now.timeIntervalSince(flingAt))
        return flingSpeed * Self.flingTau * (1 - exp(-dt / Self.flingTau))
    }

    private func choose(_ i: Int) {
        guard let plan, i != chosen, plan.spots.indices.contains(i) else { return }
        Haptic.tap()
        let now = Date.now
        let from = aim(now)
        chosen = i
        aimFrom = from
        aimTo = from + ReachGeoMath.turn(plan, from: from, to: plan.spots[i].bearing)
        aimAt = now
        keepTicking(for: aimSeconds + 0.05)
    }

    private func beginPan() {
        panBase += flingOffset(.now)
        flingSpeed = 0
        marks.panned = true
    }

    private func endPan(_ velocity: CGFloat) {
        flingSpeed = -Double(velocity) / marks.scale
        flingAt = .now
        keepTicking(for: Self.flingTau * 6)
    }

    // MARK: Drawing

    private func render(_ ctx: inout GraphicsContext, _ size: CGSize, now: Date) {
        typealias M = ReachGeoMath
        let dark = scheme == .dark
        ctx.fill(Path(CGRect(origin: .zero, size: size)), with: .color(dark ? Color(hex: 0x14181C) : Color(hex: 0xC8CBC8)))
        guard let plan, let shapes else { return }
        let p = started.map { min(now.timeIntervalSince($0), plan.length) } ?? 0
        let lon0 = plan.start.lon
        let landColor = dark ? Color(hex: 0x262C33) : Color(hex: 0xF0EFE8)
        let borderColor = dark ? Color(hex: 0x353D46) : Color(hex: 0xD9D5CA)
        let line = Geo.legible(trip.color, dark: dark)
        let ring = dark ? Color(hex: 0x14181C) : .white
        let pillBg = dark ? Color(hex: 0x232A31) : .white
        let pillInk = dark ? Color(hex: 0xF2EDE4) : Color(hex: 0x1E2A33)

        func phase(_ start: Double, _ length: Double, _ ease: ReachEase = .standard) -> Double { ease(min(max((p - start) / length, 0), 1)) }
        // Out to the whole circle while the route straightens (most of the way together), then the compasses go round.
        let camera = phase(0.4, 1.2, .emphasized)
        let straighten = phase(0.7, 1.1)
        let sweepAt = 1.95
        let sweep = plan.everywhere ? 0 : phase(sweepAt, 1.5)
        let fill = min(max((p - (sweepAt + 1.35)) / 0.45, 0), 1)
        let endPop = min(max((p - plan.endAt) / 0.35, 0), 1)
        let run = plan.everywhere ? min(max((p - sweepAt) / plan.runSeconds, 0), 1) : 0
        let aimNow = aim(now)
        let rawPan = panBase + flingOffset(now)
        let pan = rawPan - rawPan.rounded()

        let w = size.width
        let mapBottom = sheetTop > 0 ? sheetTop : size.height * 0.6
        let focusTop = topInset + 16
        let focus = CGRect(x: 28, y: focusTop, width: w - 56, height: max(40, mapBottom - 28 - focusTop))
        let fx = focus.midX, fy = focus.midY

        func fit(_ b: ReachBox2) -> (x: Double, y: Double, s: Double) {
            let bw = max(b.x1 - b.x0, 1e-6), bh = max(b.y1 - b.y0, 1e-6)
            // At least as tall as the map, so the world never ends above or below it.
            let s = max(min(min(focus.width / bw, focus.height / bh), focus.width / 0.004), mapBottom / (2 * M.topY))
            var cy = (b.y0 + b.y1) / 2
            let top = cy + fy / s
            let bottom = cy - (mapBottom - fy) / s
            if top > M.topY { cy -= top - M.topY } else if bottom < -M.topY { cy += -M.topY - bottom }
            return ((b.x0 + b.x1) / 2, cy, s)
        }
        let a = fit(shapes.before), b = fit(shapes.after)
        let s = exp(log(a.s) + (log(b.s) - log(a.s)) * camera)
        // The centre moves with the zoom, so what is in view stays put on the way out.
        let wt = abs(a.s - b.s) < 1e-6 ? camera : (1 / a.s - 1 / s) / (1 / a.s - 1 / b.s)
        let camX = a.x + (b.x - a.x) * wt + pan
        let camY = a.y + (b.y - a.y) * wt
        marks.scale = s
        func sx(_ x: Double) -> CGFloat { (x - camX) * s + fx }
        func sy(_ y: Double) -> CGFloat { (camY - y) * s + fy }
        let left = camX - fx / s, right = camX + (w - fx) / s
        let copies = (-2...2).filter { k in Double(k) + 0.75 > left && Double(k) - 0.75 < right }

        func inWorld(_ k: Int, _ draw: (inout GraphicsContext) -> Void) {
            var c = ctx
            c.translateBy(x: sx(Double(k)), y: sy(0))
            c.scaleBy(x: s, y: -s)
            draw(&c)
        }

        if let world {
            let land = s > 2600 ? world.land50 : world.land110
            for k in -2...2 where Double(k) + world.minX < right && Double(k) + world.maxX > left {
                inWorld(k) { c in
                    c.fill(land, with: .color(landColor))
                    c.stroke(world.borders, with: .color(borderColor), lineWidth: 0.8 / s)
                }
            }
        }

        func screenPath(_ ps: [[CGPoint]], close: Bool = false) -> Path {
            var path = Path()
            for k in copies {
                for pc in ps {
                    for (i, q) in pc.enumerated() {
                        let pt = CGPoint(x: sx(q.x + Double(k)), y: sy(q.y))
                        if i == 0 { path.move(to: pt) } else { path.addLine(to: pt) }
                    }
                    if close { path.closeSubpath() }
                }
            }
            return path
        }
        func stroke(_ ps: [[CGPoint]], _ color: Color, _ width: CGFloat) {
            ctx.stroke(screenPath(ps), with: .color(color), style: StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round))
        }

        // The circle: filled as the leg goes round (or once closed, round a pole), the rim its tip draws.
        if let fills = shapes.fills, sweep > 0 {
            if !shapes.wraps && sweep < 1 {
                let steps = max(2, Int(ceil(360 * sweep)))
                let wedge = reachPieces(steps + 1 + 2 * 48, lon0) { i in
                    if i < 48 { return M.destination(plan.start, plan.bearing, plan.theta * Double(i) / 48) }
                    if i <= 48 + steps { return M.destination(plan.start, plan.bearing + 360 * sweep * Double(i - 48) / Double(steps), plan.theta) }
                    return M.destination(plan.start, plan.bearing + 360 * sweep, plan.theta * (1 - Double(i - 48 - steps) / 48))
                }
                for k in copies {
                    for pc in wedge {
                        var path = Path()
                        for (i, q) in pc.enumerated() {
                            let pt = CGPoint(x: sx(q.x + Double(k)), y: sy(q.y))
                            if i == 0 { path.move(to: pt) } else { path.addLine(to: pt) }
                        }
                        path.closeSubpath()
                        ctx.fill(path, with: .color(line.opacity(0.16)))
                    }
                }
            }
            let f = shapes.wraps ? fill : (sweep >= 1 ? 1 : 0)
            if f > 0 {
                for k in copies where (-1...1).contains(k) {
                    let shape = fills[k + 1]
                    inWorld(0) { c in c.fill(shape.path, with: .color(line.opacity(0.16 * f)), style: FillStyle(eoFill: shape.eo)) }
                }
            }
            let drawn = min(max(Int(360 * sweep), 1), 360)
            let rimNow = reachPieces(drawn + 1, lon0) { i in M.destination(plan.start, plan.bearing + 360 * sweep * Double(i) / Double(drawn), plan.theta) }
            stroke(rimNow, line.opacity(0.95), 2.4)
        }
        if plan.everywhere && run > 0 {
            ctx.fill(Path(CGRect(origin: .zero, size: size)), with: .color(line.opacity(0.12 * min(1, run * 3))))
        }

        // The line: the route straightening, then the leg of the compasses going round, then aimed at the chosen place.
        let lineNow: [[CGPoint]]
        if sweep >= 1 && !plan.everywhere {
            let steps = max(48, min(600, Int(plan.theta / M.deg / 1.5)))
            lineNow = reachPieces(steps + 1, lon0) { M.destination(plan.start, aimNow, plan.theta * Double($0) / Double(steps)) }
        } else if sweep <= 0 {
            if straighten >= 1 {
                lineNow = reachPieces(plan.to.count, lon0) { plan.to[$0] }
            } else {
                lineNow = reachPieces(plan.from.count, lon0) { i in M.lonLat(M.slerp(M.unit(plan.from[i]), M.unit(plan.to[i]), straighten)) }
            }
        } else {
            let bNow = plan.bearing + 360 * sweep
            let steps = max(48, min(600, Int(plan.theta / M.deg / 1.5)))
            lineNow = reachPieces(steps + 1, lon0) { M.destination(plan.start, bNow, plan.theta * Double($0) / Double(steps)) }
        }
        stroke(lineNow, line, 3.4)

        // Labels: kept apart, on the map's free side of their dot, nothing over another.
        var placed: [CGRect] = []
        // The dots themselves: no label over one, but a label may sit right beside it.
        var dots: [CGRect] = []
        let bounds = CGRect(x: 8, y: topInset + 6, width: w - 16, height: max(10, mapBottom - 10 - (topInset + 6)))
        // Every copy of the world in view, nearest the middle first; a little past the edges too, so a label slides out
        // with the map. Only the nearest one, and a label jumped to the next copy or went as a dot neared the seam (Mark).
        func screensOf(_ ll: ReachPt) -> [CGPoint] {
            let x = M.wrap180(ll.lon - lon0) / 360
            let y = M.mercY(ll.lat)
            let margin: CGFloat = 220
            return (-2...2).map { CGPoint(x: sx(x + Double($0)), y: sy(y)) }
                .filter { $0.x >= bounds.minX - margin && $0.x <= bounds.maxX + margin && $0.y >= bounds.minY && $0.y <= bounds.maxY }
                .sorted { abs($0.x - bounds.midX) < abs($1.x - bounds.midX) }
        }
        func screenOf(_ ll: ReachPt) -> CGPoint? { screensOf(ll).first }
        // East or west of the start on the map with the start in the middle, wherever the map is swiped to.
        func east(_ ll: ReachPt) -> Bool { M.wrap180(ll.lon - lon0) >= 0 }
        func dotRect(_ at: CGPoint, _ r: CGFloat) -> CGRect { CGRect(x: at.x - r, y: at.y - r, width: 2 * r, height: 2 * r) }
        // Home, where the line starts, in the trip's own colour: not one of the places round the circle (Mark).
        let homeInk: Color = Self.contrast(line, .white) >= Self.contrast(line, Color(hex: 0x1E2A33)) ? .white : Color(hex: 0x1E2A33)
        var hits: [(rect: CGRect, spot: Int)] = []

        func label(_ text: String, _ at: CGPoint, grow: Double, outward: Bool, dot: CGFloat, east: Bool, crowd: Bool = false, home: Bool = false, place: Int? = nil) {
            guard grow > 0 else { return }
            let kept = marks.sides[text]
            if kept == -1 { return }
            // Decided once, as soon as it is fully there, swiped or not; after that every label keeps its side.
            let decide = kept == nil && grow >= 1 && p >= 1.8
            // A city only where there is room for it: not on top of another dot or under a label.
            if kept == nil && crowd && (dots.contains { hypot($0.midX - at.x, $0.midY - at.y) < 44 } || placed.contains { $0.insetBy(dx: -dot, dy: -dot).contains(at) }) {
                if decide { marks.sides[text] = -1 }
                return
            }
            let resolved = ctx.resolve(Text(text).font(.outfit(13, home ? 700 : 600)).foregroundStyle(home ? homeInk : pillInk))
            let m = resolved.measure(in: CGSize(width: 1000, height: 100))
            let pw = m.width + 20, ph = m.height + 10, gap: CGFloat = 10
            let rightFirst = east == outward
            let tries = [
                CGPoint(x: at.x + gap, y: at.y - ph / 2), CGPoint(x: at.x - gap - pw, y: at.y - ph / 2),
                CGPoint(x: at.x - pw / 2, y: at.y - gap - ph), CGPoint(x: at.x - pw / 2, y: at.y + gap),
            ]
            // Home always above its dot (Mark).
            let order = home ? [2] : rightFirst ? [0, 1, 2, 3] : [1, 0, 2, 3]
            // Within the screen's sides first, if the dot is on screen; with no room there, the usual side anyway, to
            // slide in with the map. Only nothing free at all keeps a label away: a dot at the edge was given no room
            // and so stayed hidden once swiped into view (Ulaanbaatar).
            let onScreen = at.x >= bounds.minX && at.x <= bounds.maxX
            let fits: (Int, Bool) -> Bool = { i, edges in
                let r = CGRect(origin: tries[i], size: CGSize(width: pw, height: ph))
                let across = !edges || marks.panned || !onScreen || (r.minX >= bounds.minX && r.maxX <= bounds.maxX)
                let free = !placed.contains(where: { $0.insetBy(dx: -4, dy: -4).intersects(r) }) && !dots.contains(where: { $0.intersects(r) })
                return across && r.minY >= bounds.minY && r.maxY <= bounds.maxY && free
            }
            let side: Int? = kept ?? order.first(where: { fits($0, true) }) ?? order.first(where: { fits($0, false) }) ?? (home ? 2 : nil)
            if decide { marks.sides[text] = side ?? -1 }
            guard let side else { return }
            let r = CGRect(origin: tries[side], size: CGSize(width: pw, height: ph))
            placed.append(r)
            if dot > 0 { dots.append(dotRect(at, dot)) }
            if let place, grow >= 1 { hits.append((rect: r.union(dotRect(at, dot)).insetBy(dx: -6, dy: -6), spot: place)) }
            let g = Self.popOut(grow)
            if dot > 0 {
                ctx.fill(Path(ellipseIn: dotRect(at, dot * g)), with: .color(ring))
                ctx.fill(Path(ellipseIn: dotRect(at, (dot - 2) * g)), with: .color(line))
            }
            var c = ctx
            let anchor = CGPoint(x: r.midX > at.x ? r.minX : r.maxX, y: r.midY)
            let k = 0.7 + 0.3 * g
            c.translateBy(x: anchor.x, y: anchor.y)
            c.scaleBy(x: k, y: k)
            c.translateBy(x: -anchor.x, y: -anchor.y)
            c.opacity = min(1, grow * 1.6)
            c.fill(Path(roundedRect: r, cornerRadius: ph / 2), with: .color(home ? line : pillBg))
            c.draw(resolved, at: CGPoint(x: r.minX + 10, y: r.minY + 5), anchor: .topLeading)
        }

        // The start, where the line begins.
        for startAt in screensOf(plan.start) {
            ctx.fill(Path(ellipseIn: dotRect(startAt, 7)), with: .color(ring))
            ctx.fill(Path(ellipseIn: dotRect(startAt, 5)), with: .color(line))
            dots.append(dotRect(startAt, 7))
            if let name = plan.startName { label(name, startAt, grow: 1, outward: false, dot: 0, east: false, home: true) }
        }
        // Round the world: a dot runs the line, lap after lap, to where it ends.
        if plan.everywhere && run > 0 && run < 1,
           let at = screenOf(M.destination(plan.start, plan.bearing, plan.theta * ReachEase.standard(run))) {
            ctx.fill(Path(ellipseIn: dotRect(at, 8)), with: .color(ring))
            ctx.fill(Path(ellipseIn: dotRect(at, 6)), with: .color(line))
        }
        // Where the line ends: the place it points at. Turning to another one the line just swings over to its dot,
        // with no dot of its own at the tip (Mark).
        let spots = plan.spots
        let target = spots[min(chosen, spots.count - 1)]
        if endPop > 0 {
            if let at = screenOf(plan.end) {
                ctx.fill(Path(ellipseIn: dotRect(at, 8 + 20 * endPop)), with: .color(line.opacity(0.25 * (1 - endPop))))
            }
            for at in screensOf(target.at) { label(target.name, at, grow: endPop, outward: true, dot: 8, east: east(target.at), place: chosen) }
        }
        // The other places round the circle, one after the other, each one to tap.
        for (i, spot) in spots.enumerated() where i != chosen {
            let g = i == 0 ? endPop : min(max((p - (plan.endAt + 0.25 + 0.12 * Double(i - 1))) / 0.35, 0), 1)
            for at in screensOf(spot.at) { label(spot.name, at, grow: g, outward: true, dot: 6, east: east(spot.at), crowd: true, place: i) }
        }
        marks.hits = hits
    }

    /// 0 to 1 with a little overshoot, for something that pops into place.
    private static func popOut(_ t: Double) -> Double {
        let c = 1.7, x = t - 1
        return 1 + (c + 1) * x * x * x + c * x * x
    }

    private static func contrast(_ a: Color, _ b: Color) -> Double {
        func lum(_ c: Color) -> Double {
            var r: CGFloat = 0, g: CGFloat = 0, bl: CGFloat = 0, al: CGFloat = 0
            UIColor(c).getRed(&r, green: &g, blue: &bl, alpha: &al)
            func lin(_ v: CGFloat) -> Double { v <= 0.03928 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4) }
            return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(bl)
        }
        let la = lum(a) + 0.05, lb = lum(b) + 0.05
        return max(la, lb) / min(la, lb)
    }
}

/// A sideways pan over the map that leaves the screen's left edge to the system's swipe back.
struct ReachPan: UIGestureRecognizerRepresentable {
    var onBegin: () -> Void
    var onChange: (CGFloat) -> Void
    var onEnd: (CGFloat) -> Void

    func makeCoordinator(converter: CoordinateSpaceConverter) -> Coordinator { Coordinator() }

    func makeUIGestureRecognizer(context: Context) -> UIPanGestureRecognizer {
        let pan = UIPanGestureRecognizer()
        pan.delegate = context.coordinator
        return pan
    }

    func handleUIGestureRecognizerAction(_ pan: UIPanGestureRecognizer, context: Context) {
        switch pan.state {
        case .began:
            onBegin()
            let t = pan.translation(in: pan.view)
            pan.setTranslation(.zero, in: pan.view)
            onChange(t.x)
        case .changed:
            let t = pan.translation(in: pan.view)
            pan.setTranslation(.zero, in: pan.view)
            onChange(t.x)
        case .ended, .cancelled:
            onEnd(pan.velocity(in: pan.view).x)
        default:
            break
        }
    }

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool {
            guard let pan = g as? UIPanGestureRecognizer else { return true }
            // From the very edge it is the swipe back, not a pan of the map.
            if pan.location(in: pan.view).x < 24 { return false }
            let v = pan.velocity(in: pan.view)
            return abs(v.x) > abs(v.y) * 1.2
        }
    }
}

/// The panel under the map: the distance, where it goes and what that is of the earth.
private struct ReachSheet: View {
    let plan: ReachPlan
    let spot: ReachSpot

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Capsule().fill(Brand.line).frame(width: 36, height: 4).frame(maxWidth: .infinity).padding(.top, 10)
            VStack(alignment: .leading, spacing: 2) {
                Text("\(Format.number(plan.km)) " + (plan.fromHome ? "km van huis" : "km in één rechte lijn"))
                    .font(.outfit(28, 700))
                    .tracking(-0.5)
                    .foregroundStyle(Brand.ink)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                if let name = plan.startName {
                    Text("Vanaf \(name)").font(.inter(15, 500)).foregroundStyle(Brand.inkSoft)
                }
            }
            .padding(.vertical, 16)
            // Where the line ends.
            HStack(spacing: 14) {
                if let code = spot.code { FlagView(flag: code, height: 33) }
                VStack(alignment: .leading, spacing: 1) {
                    Text(spot.name).font(.outfit(20, 650)).foregroundStyle(Brand.ink).lineLimit(1)
                    if let sub = spot.sub { Text(sub).font(.inter(14, 500)).foregroundStyle(Brand.inkSoft).lineLimit(1) }
                }
                Spacer(minLength: 0)
            }
            .padding(16)
            .background(Brand.raised, in: .rect(cornerRadius: 24))
            .animation(nil, value: spot.name)
            HStack(spacing: 8) {
                let round = Double(plan.km) / ReachGeoMath.roundKm
                let area = plan.everywhere ? 1 : (1 - cos(plan.theta)) / 2
                if round >= 1 {
                    fact(round.formatted(.number.precision(.fractionLength(1)).locale(Format.dutch)) + "×", "rond de aarde")
                } else {
                    // One a distance, the other an area: said so, or the two read as the same (Mark).
                    fact(Self.percent(round), "van de omtrek\nvan de aarde")
                }
                fact(Self.percent(area), "van de oppervlakte\nvan de aarde")
            }
            .padding(.top, 8)
            .padding(.bottom, 16)
        }
        .padding(.horizontal, 16)
        .background {
            UnevenRoundedRectangle(topLeadingRadius: 32, topTrailingRadius: 32)
                .fill(Brand.paper)
                .ignoresSafeArea(edges: .bottom)
        }
        // The panel is no part of the map: a tap or a pan on it does nothing there.
        .contentShape(.rect)
        .onTapGesture {}
    }

    private func fact(_ value: String, _ label: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(value).font(.outfit(26, 700)).tracking(-0.5).foregroundStyle(Brand.ink).lineLimit(1)
            // Two lines each, so the tiles stand the same height.
            Text(label).font(.inter(14, 500)).foregroundStyle(Brand.inkSoft).lineLimit(2, reservesSpace: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(16)
        .background(Brand.raised, in: .rect(cornerRadius: 24))
    }

    private static func percent(_ f: Double) -> String { f < 0.01 ? "<1%" : "\(Int((f * 100).rounded()))%" }
}
