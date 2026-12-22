// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data.ski

import app.waywake.model.SkiLift
import app.waywake.model.SkiLiftType
import app.waywake.model.SkiResort

/**
 * Curated offline catalog of 30 popular Alpine ski resorts
 * (Austria, Germany, Switzerland, South Tyrol/Italy).
 * Each top resort ships 2-3 real, well-known lifts so the
 * ski mode works immediately without any network access.
 */
object SkiResortCatalog {

    private fun lift(
        id: String,
        name: String,
        type: SkiLiftType,
        bottomLat: Double,
        bottomLon: Double,
        topLat: Double,
        topLon: Double,
        bottomEle: Double? = null,
        topEle: Double? = null
    ): SkiLift = SkiLift(
        id = id,
        name = name,
        type = type,
        bottomLat = bottomLat,
        bottomLon = bottomLon,
        topLat = topLat,
        topLon = topLon,
        bottomEleMeters = bottomEle,
        topEleMeters = topEle
    )

    private fun resort(
        id: String,
        name: String,
        region: String,
        country: String,
        centerLat: Double,
        centerLon: Double,
        dLat: Double = 0.10,
        dLon: Double = 0.16,
        lifts: List<SkiLift>
    ): SkiResort = SkiResort(
        id = id,
        name = name,
        region = region,
        country = country,
        centerLat = centerLat,
        centerLon = centerLon,
        southLat = centerLat - dLat,
        westLon = centerLon - dLon,
        northLat = centerLat + dLat,
        eastLon = centerLon + dLon,
        lifts = lifts
    )

    val curated: List<SkiResort> = listOf(
        // ---------------- Österreich ----------------
        resort(
            id = "arlberg",
            name = "Ski Arlberg (St. Anton)",
            region = "Arlberg · Tirol",
            country = "Österreich",
            centerLat = 47.1300, centerLon = 10.2620,
            lifts = listOf(
                lift("arlberg-galzigbahn", "Galzigbahn", SkiLiftType.GONDOLA, 47.1295, 10.2629, 47.1247, 10.2523, 1303.0, 2085.0),
                lift("arlberg-vallugabahn", "Vallugabahn", SkiLiftType.CABLE_CAR, 47.1298, 10.2635, 47.1444, 10.2276, 1304.0, 2811.0),
                lift("arlberg-rendlbahn", "Rendlbahn", SkiLiftType.GONDOLA, 47.1296, 10.2650, 47.1387, 10.2782, 1305.0, 2166.0)
            )
        ),
        resort(
            id = "ischgl",
            name = "Ischgl / Silvretta Arena",
            region = "Silvretta Arena · Tirol",
            country = "Österreich",
            centerLat = 47.0120, centerLon = 10.5700,
            lifts = listOf(
                lift("ischgl-silvrettabahn", "Silvrettabahn", SkiLiftType.GONDOLA, 47.0097, 10.5661, 47.0118, 10.5534, 1377.0, 2320.0),
                lift("ischgl-pardatschgratbahn", "Pardatschgratbahn", SkiLiftType.GONDOLA, 47.0111, 10.5712, 47.0358, 10.5658, 1377.0, 2624.0),
                lift("ischgl-flimjochbahn", "Flimjochbahn", SkiLiftType.CHAIR_LIFT, 47.0118, 10.5534, 46.9975, 10.5683, 2320.0, 2530.0)
            )
        ),
        resort(
            id = "soelden",
            name = "Sölden",
            region = "Ötztal · Tirol",
            country = "Österreich",
            centerLat = 46.9670, centerLon = 10.9900,
            lifts = listOf(
                lift("soelden-gaislachkoglbahn", "Gaislachkoglbahn", SkiLiftType.GONDOLA, 46.9676, 10.9905, 46.9594, 10.9703, 1377.0, 3040.0),
                lift("soelden-tiefenbachbahn", "Tiefenbachbahn", SkiLiftType.GONDOLA, 46.9599, 10.9833, 46.9439, 10.9639, 1382.0, 2796.0),
                lift("soelden-schwarze-schneid", "Schwarze Schneid", SkiLiftType.CABLE_CAR, 46.9639, 10.9647, 46.9753, 10.9919, 2050.0, 3250.0)
            )
        ),
        resort(
            id = "skiwelt",
            name = "SkiWelt Wilder Kaiser-Brixental",
            region = "Wilder Kaiser · Tirol",
            country = "Österreich",
            centerLat = 47.4450, centerLon = 12.3300,
            lifts = listOf(
                lift("skiwelt-kogelbahn", "Kogelbahn (Scheffau)", SkiLiftType.GONDOLA, 47.4806, 12.2415, 47.4656, 12.2318, 654.0, 1650.0),
                lift("skiwelt-sonnenbahn", "Sonnenbahn (Brixen)", SkiLiftType.GONDOLA, 47.4512, 12.3338, 47.4565, 12.3208, 790.0, 1336.0),
                lift("skiwelt-choralmbahn", "Choralmbahn (Westendorf)", SkiLiftType.GONDOLA, 47.4234, 12.2098, 47.4389, 12.2282, 645.0, 1770.0)
            )
        ),
        resort(
            id = "saalbach",
            name = "Saalbach-Hinterglemm-Leogang-Fieberbrunn",
            region = "Salzburger Land",
            country = "Österreich",
            centerLat = 47.3950, centerLon = 12.7000,
            lifts = listOf(
                lift("saalbach-kohlmaisbahn", "Kohlmaisbahn", SkiLiftType.GONDOLA, 47.3918, 12.7092, 47.3998, 12.6978, 1015.0, 1670.0),
                lift("saalbach-schattberg-xpress", "Schattberg X-press", SkiLiftType.CHAIR_LIFT, 47.3953, 12.7315, 47.4073, 12.7479, 1050.0, 2101.0),
                lift("saalbach-reiterkogelbahn", "Reiterkogelbahn (Hinterglemm)", SkiLiftType.GONDOLA, 47.3877, 12.6087, 47.4022, 12.6198, 1050.0, 1985.0)
            )
        ),
        resort(
            id = "kitzski",
            name = "KitzSki (Kitzbühel)",
            region = "Kitzbüheler Alpen · Tirol",
            country = "Österreich",
            centerLat = 47.4500, centerLon = 12.3900,
            lifts = listOf(
                lift("kitzski-hahnenkammbahn", "Hahnenkammbahn", SkiLiftType.GONDOLA, 47.4447, 12.3824, 47.4518, 12.3635, 800.0, 1665.0),
                lift("kitzski-hornbahn", "Kitzbüheler Hornbahn", SkiLiftType.CABLE_CAR, 47.4520, 12.3916, 47.4583, 12.3855, 805.0, 1996.0),
                lift("kitzski-pengelsteinbahn", "Pengelsteinbahn", SkiLiftType.CHAIR_LIFT, 47.4461, 12.3790, 47.4395, 12.3640, 800.0, 1610.0)
            )
        ),
        resort(
            id = "zillertalarena",
            name = "Zillertal Arena",
            region = "Zillertal · Tirol",
            country = "Österreich",
            centerLat = 47.2500, centerLon = 11.8600,
            lifts = listOf(
                lift("zillertalarena-arenabahn", "Arenabahn (Zell am Ziller)", SkiLiftType.GONDOLA, 47.2331, 11.8686, 47.2654, 11.8697, 575.0, 1744.0),
                lift("zillertalarena-karspitzbahn", "Karspitzbahn", SkiLiftType.CABLE_CAR, 47.2654, 11.8697, 47.2975, 11.8508, 1744.0, 2264.0),
                lift("zillertalarena-isskogelbahn", "Isskogelbahn", SkiLiftType.CHAIR_LIFT, 47.2331, 11.8686, 47.2415, 11.8552, 575.0, 1512.0)
            )
        ),
        resort(
            id = "mayrhofen",
            name = "Mayrhofen (Penkenbahn)",
            region = "Zillertal · Tirol",
            country = "Österreich",
            centerLat = 47.1650, centerLon = 11.8650,
            lifts = listOf(
                lift("mayrhofen-penkenbahn", "Penkenbahn", SkiLiftType.GONDOLA, 47.1622, 11.8626, 47.1765, 11.8742, 655.0, 1760.0),
                lift("mayrhofen-ahornbahn", "Ahornbahn", SkiLiftType.CABLE_CAR, 47.1662, 11.8642, 47.1958, 11.8458, 655.0, 2960.0),
                lift("mayrhofen-horbergbahn", "Horbergbahn", SkiLiftType.GONDOLA, 47.1605, 11.8708, 47.1742, 11.8865, 655.0, 1500.0)
            )
        ),
        resort(
            id = "serfaus",
            name = "Serfaus-Fiss-Ladis",
            region = "Oberes Inntal · Tirol",
            country = "Österreich",
            centerLat = 47.0600, centerLon = 10.6300,
            lifts = listOf(
                lift("serfaus-moeseralmbahn", "Möseralmbahn (Serfaus)", SkiLiftType.GONDOLA, 47.0384, 10.6521, 47.0456, 10.6578, 1220.0, 1600.0),
                lift("serfaus-komperdellbahn", "Komperdellbahn (Fiss)", SkiLiftType.GONDOLA, 47.0724, 10.6128, 47.0803, 10.6065, 1450.0, 2070.0),
                lift("serfaus-schoenjochbahn", "Schönjochbahn (Fiss)", SkiLiftType.CABLE_CAR, 47.0803, 10.6065, 47.0897, 10.5975, 2070.0, 2436.0)
            )
        ),
        resort(
            id = "flachau",
            name = "Snow Space Salzburg (Flachau)",
            region = "Salzburger Land",
            country = "Österreich",
            centerLat = 47.3600, centerLon = 13.3600,
            lifts = listOf(
                lift("flachau-spacejet", "Space Jet", SkiLiftType.GONDOLA, 47.3648, 13.3648, 47.3532, 13.3455, 910.0, 1770.0),
                lift("flachau-grafenberg-express", "Grafenberg-Express (Wagrain)", SkiLiftType.GONDOLA, 47.3305, 13.3062, 47.3198, 13.2898, 950.0, 1730.0),
                lift("flachau-winklbahn", "Winklbahn", SkiLiftType.CHAIR_LIFT, 47.3612, 13.3682, 47.3555, 13.3592, 940.0, 1350.0)
            )
        ),
        resort(
            id = "schladming",
            name = "Schladming-Dachstein (4 Berge)",
            region = "Ennstal · Steiermark",
            country = "Österreich",
            centerLat = 47.3900, centerLon = 13.6900,
            lifts = listOf(
                lift("schladming-golden-jet", "Golden Jet (Rohrmoos)", SkiLiftType.GONDOLA, 47.3831, 13.6948, 47.3698, 13.6845, 1070.0, 1900.0),
                lift("schladming-planai-west", "Planai West", SkiLiftType.GONDOLA, 47.3936, 13.6919, 47.3895, 13.7005, 730.0, 1600.0),
                lift("schladming-dsb-kreuzkogel", "DSB Kreuzkogel", SkiLiftType.CHAIR_LIFT, 47.3762, 13.7088, 47.3698, 13.7138, 1470.0, 1870.0)
            )
        ),
        resort(
            id = "obertauern",
            name = "Obertauern",
            region = "Salzburger Land",
            country = "Österreich",
            centerLat = 47.2500, centerLon = 13.5600,
            lifts = listOf(
                lift("obertauern-panoramabahn", "Panoramabahn", SkiLiftType.GONDOLA, 47.2548, 13.5652, 47.2612, 13.5798, 1170.0, 2080.0),
                lift("obertauern-gruenwaldkopfbahn", "Grünwaldkopfbahn", SkiLiftType.CHAIR_LIFT, 47.2502, 13.5688, 47.2588, 13.5822, 1170.0, 1840.0),
                lift("obertauern-zehnerseekopfbahn", "Zehnerseekopfbahn", SkiLiftType.CHAIR_LIFT, 47.2565, 13.5612, 47.2645, 13.5735, 1160.0, 1910.0)
            )
        ),
        resort(
            id = "stubaier-gletscher",
            name = "Stubaier Gletscher",
            region = "Stubaital · Tirol",
            country = "Österreich",
            centerLat = 46.9950, centerLon = 11.1450,
            lifts = listOf(
                lift("stubaier-eisgratbahn", "Eisgratbahn (3S, Mutterberg)", SkiLiftType.GONDOLA, 46.9936, 11.1432, 46.9781, 11.1378, 1732.0, 2880.0),
                lift("stubaier-daunkopf", "Daunkopf", SkiLiftType.CHAIR_LIFT, 46.9905, 11.1405, 46.9842, 11.1325, 1950.0, 2350.0),
                lift("stubaier-schaufelfernerbahn", "Schaufelfernerbahn", SkiLiftType.CHAIR_LIFT, 46.9795, 11.1390, 46.9742, 11.1342, 2600.0, 2900.0)
            )
        ),
        resort(
            id = "hintertuxer-gletscher",
            name = "Hintertuxer Gletscher",
            region = "Zillertal · Tirol",
            country = "Österreich",
            centerLat = 47.0880, centerLon = 11.6860,
            lifts = listOf(
                lift("hintertux-geforene-wand", "Gefrorene Wand (3S)", SkiLiftType.CABLE_CAR, 47.0853, 11.6863, 47.0997, 11.6703, 1507.0, 2700.0),
                lift("hintertux-sommbergbahn", "Sommbergbahn", SkiLiftType.CABLE_CAR, 47.0842, 11.6818, 47.0959, 11.6925, 1480.0, 2030.0)
            )
        ),
        resort(
            id = "kitzsteinhorn",
            name = "Kitzsteinhorn (Zell am See-Kaprun)",
            region = "Pinzgau · Salzburg",
            country = "Österreich",
            centerLat = 47.2000, centerLon = 12.7000,
            lifts = listOf(
                lift("kitzsteinhorn-maiskogelbahn", "Maiskogelbahn (Kaprun)", SkiLiftType.GONDOLA, 47.2062, 12.6853, 47.1995, 12.6988, 911.0, 1580.0),
                lift("kitzsteinhorn-3k", "3K K-onnection", SkiLiftType.GONDOLA, 47.1995, 12.6988, 47.2142, 12.7312, 1580.0, 2451.0),
                lift("kitzsteinhorn-gletscherjet", "Gletscherjet", SkiLiftType.CABLE_CAR, 47.1908, 12.7018, 47.2015, 12.7052, 2451.0, 3029.0)
            )
        ),
        resort(
            id = "nassfeld",
            name = "Nassfeld (Hermagor)",
            region = "Kärnten",
            country = "Österreich",
            centerLat = 46.6100, centerLon = 13.2850,
            lifts = listOf(
                lift("nassfeld-millennium-express", "Millennium Express (Tröpolach)", SkiLiftType.GONDOLA, 46.6078, 13.2817, 46.6055, 13.2968, 640.0, 1930.0),
                lift("nassfeld-trogkofelbahn", "Trogkofelbahn", SkiLiftType.CABLE_CAR, 46.6125, 13.2875, 46.6058, 13.2968, 1750.0, 2145.0)
            )
        ),
        resort(
            id = "badgastein",
            name = "Bad Gastein / Bad Hofgastein",
            region = "Gasteinertal · Salzburg",
            country = "Österreich",
            centerLat = 47.1150, centerLon = 13.1050,
            lifts = listOf(
                lift("badgastein-stubnerkogelbahn", "Stubnerkogelbahn", SkiLiftType.GONDOLA, 47.1128, 13.1055, 47.1205, 13.1218, 1090.0, 2060.0),
                lift("badgastein-schlossalmbahn", "Schlossalmbahn (Bad Hofgastein)", SkiLiftType.GONDOLA, 47.1738, 13.0952, 47.1862, 13.1032, 860.0, 1300.0),
                lift("badgastein-kasereckbahn", "Kasereckbahn", SkiLiftType.CHAIR_LIFT, 47.1215, 13.1228, 47.1278, 13.1342, 2060.0, 2280.0)
            )
        ),
        resort(
            id = "gurgl",
            name = "Gurgl (Obergurgl-Hochgurgl)",
            region = "Ötztal · Tirol",
            country = "Österreich",
            centerLat = 46.8700, centerLon = 10.9850,
            lifts = listOf(
                lift("gurgl-hochgurglbahn", "Hochgurglbahn", SkiLiftType.GONDOLA, 46.8693, 10.9825, 46.8781, 10.9958, 1900.0, 2600.0),
                lift("gurgl-festkogelbahn", "Festkogelbahn (3S)", SkiLiftType.CABLE_CAR, 46.8695, 10.9838, 46.8978, 10.9792, 1900.0, 3035.0),
                lift("gurgl-karlesjochbahn", "Karlesjochbahn", SkiLiftType.CHAIR_LIFT, 46.8712, 10.9862, 46.8845, 10.9905, 1920.0, 2450.0)
            )
        ),
        resort(
            id = "hochkoenig",
            name = "Hochkönig (Mühlbach am Hochkönig)",
            region = "Salzburger Land",
            country = "Österreich",
            centerLat = 47.4100, centerLon = 13.1300,
            lifts = listOf(
                lift("hochkoenig-kabinenbahn-muehlbach", "Kabinenbahn Mühlbach", SkiLiftType.GONDOLA, 47.4025, 13.1258, 47.4178, 13.1382, 850.0, 1840.0),
                lift("hochkoenig-koenigsjochbahn", "Königsjochbahn", SkiLiftType.CABLE_CAR, 47.4178, 13.1382, 47.4265, 13.1468, 1840.0, 2300.0),
                lift("hochkoenig-aukopf", "Aukopf-Sessellift", SkiLiftType.CHAIR_LIFT, 47.4052, 13.1298, 47.4132, 13.1408, 900.0, 1600.0)
            )
        ),
        resort(
            id = "silvretta-montafon",
            name = "Silvretta Montafon (Schruns)",
            region = "Montafon · Vorarlberg",
            country = "Österreich",
            centerLat = 47.0900, centerLon = 9.9350,
            lifts = listOf(
                lift("montafon-zamangbahn", "Zamangbahn", SkiLiftType.GONDOLA, 47.0858, 9.9218, 47.0965, 9.9408, 990.0, 1750.0),
                lift("montafon-sennigratbahn", "Sennigratbahn", SkiLiftType.CABLE_CAR, 47.0965, 9.9408, 47.1178, 9.9532, 1750.0, 2310.0),
                lift("montafon-kapellbahn", "Kapellbahn", SkiLiftType.GONDOLA, 47.0795, 9.9245, 47.0898, 9.9495, 1000.0, 1980.0)
            )
        ),
        resort(
            id = "damuels-mellau",
            name = "Damüls-Mellau",
            region = "Bregenzerwald · Vorarlberg",
            country = "Österreich",
            centerLat = 47.3500, centerLon = 9.8850,
            lifts = listOf(
                lift("damuels-mellaubahn", "Mellaubahn", SkiLiftType.GONDOLA, 47.3468, 9.8818, 47.3572, 9.8905, 710.0, 1400.0),
                lift("damuels-damuelserhornbahn", "Damülserhornbahn", SkiLiftType.CABLE_CAR, 47.3572, 9.8905, 47.3698, 9.8982, 1400.0, 2090.0),
                lift("damuels-rievlerbahn", "Rievlerbahn", SkiLiftType.CHAIR_LIFT, 47.3485, 9.8835, 47.3558, 9.8922, 750.0, 1210.0)
            )
        ),
        resort(
            id = "hochzillertal",
            name = "Hochzillertal (Kaltenbach)",
            region = "Zillertal · Tirol",
            country = "Österreich",
            centerLat = 47.3100, centerLon = 11.9350,
            lifts = listOf(
                lift("hochzillertal-gondel", "Hochzillertal Gondel (8er)", SkiLiftType.GONDOLA, 47.3102, 11.9298, 47.3188, 11.9368, 620.0, 1500.0),
                lift("hochzillertal-wiedersberghornbahn", "Wiedersberghornbahn", SkiLiftType.CABLE_CAR, 47.3095, 11.9305, 47.3368, 11.9482, 620.0, 1750.0),
                lift("hochzillertal-arzjochbahn", "Arzjochbahn", SkiLiftType.CHAIR_LIFT, 47.3188, 11.9368, 47.3298, 11.9452, 1500.0, 1900.0)
            )
        ),
        resort(
            id = "planai-reiteralm",
            name = "Planai (Schladming) & Reiteralm",
            region = "Ennstal · Steiermark",
            country = "Österreich",
            centerLat = 47.3800, centerLon = 13.7700, dLon = 0.20,
            lifts = listOf(
                lift("planai-gondel", "Planai Gondel (8er)", SkiLiftType.GONDOLA, 47.3936, 13.6919, 47.3812, 13.7042, 730.0, 1894.0),
                lift("planai-reiteralmbahn", "Reiteralmbahn (Winkl)", SkiLiftType.GONDOLA, 47.0912, 13.8328, 47.0825, 13.8218, 1180.0, 1950.0),
                lift("planai-maerchenwiesenbahn", "Märchenwiesenbahn", SkiLiftType.CHAIR_LIFT, 47.3908, 13.6952, 47.3862, 13.7018, 740.0, 1100.0)
            )
        ),
        // ---------------- Italien (Südtirol) ----------------
        resort(
            id = "kronplatz",
            name = "Kronplatz",
            region = "Südtirol · Italien",
            country = "Italien",
            centerLat = 46.7650, centerLon = 11.9500,
            lifts = listOf(
                lift("kronplatz-2000", "Kronplatz 2000 (Reischach)", SkiLiftType.GONDOLA, 46.7608, 11.9272, 46.7645, 11.9615, 1070.0, 2275.0),
                lift("kronplatz-olang", "Olang I/II", SkiLiftType.GONDOLA, 46.7702, 11.9392, 46.7558, 11.9692, 1080.0, 2070.0),
                lift("kronplatz-korerbahn", "Korerbahn", SkiLiftType.CHAIR_LIFT, 46.7655, 11.9505, 46.7602, 11.9642, 1570.0, 2030.0)
            )
        ),
        resort(
            id = "groeden",
            name = "Gröden / Val Gardena (Sella Ronda)",
            region = "Südtirol · Italien",
            country = "Italien",
            centerLat = 46.5750, centerLon = 11.7550,
            lifts = listOf(
                lift("groeden-secedabahn", "Secedabahn (St. Ulrich)", SkiLiftType.CABLE_CAR, 46.5835, 11.7582, 46.5775, 11.7428, 1250.0, 2510.0),
                lift("groeden-dantercepiesbahn", "Dantercepiesbahn (Wolkenstein)", SkiLiftType.GONDOLA, 46.5742, 11.7568, 46.5688, 11.7392, 1480.0, 2300.0),
                lift("groeden-ciampinoi", "Ciampinoi", SkiLiftType.CHAIR_LIFT, 46.5758, 11.7598, 46.5725, 11.7512, 1480.0, 1820.0)
            )
        ),
        // ---------------- Schweiz ----------------
        resort(
            id = "zermatt",
            name = "Zermatt",
            region = "Wallis · Schweiz",
            country = "Schweiz",
            centerLat = 46.0200, centerLon = 7.7500, dLat = 0.12, dLon = 0.14,
            lifts = listOf(
                lift("zermatt-klein-matterhorn", "Klein Matterhorn (3S)", SkiLiftType.CABLE_CAR, 46.0207, 7.7292, 46.0155, 7.7497, 2939.0, 3883.0),
                lift("zermatt-gornergratbahn", "Gornergratbahn", SkiLiftType.CABLE_CAR, 46.0173, 7.7322, 46.0207, 7.7858, 1604.0, 3089.0),
                lift("zermatt-sunnegga", "Sunnegga Express", SkiLiftType.GONDOLA, 46.0167, 7.7333, 46.0228, 7.7352, 1770.0, 2288.0)
            )
        ),
        resort(
            id = "verbier",
            name = "Verbier (4 Vallées)",
            region = "Wallis · Schweiz",
            country = "Schweiz",
            centerLat = 46.0950, centerLon = 7.2280, dLat = 0.12, dLon = 0.14,
            lifts = listOf(
                lift("verbier-attelas", "Téléphérique des Attelas", SkiLiftType.GONDOLA, 46.0975, 7.2265, 46.1042, 7.2195, 1600.0, 2210.0),
                lift("verbier-mont-fort", "Mont Fort (3S)", SkiLiftType.CABLE_CAR, 46.1042, 7.2195, 46.1165, 7.2305, 2210.0, 3330.0),
                lift("verbier-savoleyres", "Savoleyres", SkiLiftType.GONDOLA, 46.1028, 7.1988, 46.1128, 7.1908, 1590.0, 2340.0)
            )
        ),
        resort(
            id = "laax",
            name = "Laax (Flims)",
            region = "Graubünden · Schweiz",
            country = "Schweiz",
            centerLat = 46.8550, centerLon = 9.2400,
            lifts = listOf(
                lift("laax-crap-sogn-gion", "Crap Sogn Gion", SkiLiftType.GONDOLA, 46.8662, 9.2378, 46.8488, 9.2372, 1100.0, 2228.0),
                lift("laax-crap-masegn", "Crap Masegn", SkiLiftType.CABLE_CAR, 46.8488, 9.2372, 46.8332, 9.2392, 2228.0, 2765.0),
                lift("laax-nagens", "Nagens", SkiLiftType.CHAIR_LIFT, 46.8408, 9.1988, 46.8512, 9.1922, 1375.0, 2060.0)
            )
        ),
        // ---------------- Deutschland ----------------
        resort(
            id = "garmisch",
            name = "Garmisch-Classic / Zugspitze",
            region = "Bayern · Deutschland",
            country = "Deutschland",
            centerLat = 47.4800, centerLon = 11.0750,
            lifts = listOf(
                lift("garmisch-hausbergbahn", "Hausbergbahn", SkiLiftType.GONDOLA, 47.4802, 11.0708, 47.4885, 11.0798, 730.0, 1320.0),
                lift("garmisch-kreuzeckbahn", "Kreuzeckbahn", SkiLiftType.CABLE_CAR, 47.4812, 11.0698, 47.4942, 11.0872, 730.0, 1650.0),
                lift("garmisch-wankbahn", "Wankbahn", SkiLiftType.CABLE_CAR, 47.4805, 11.0875, 47.4882, 11.1138, 730.0, 1780.0)
            )
        ),
        resort(
            id = "oberstdorf",
            name = "Oberstdorf (Fellhorn / Nebelhorn)",
            region = "Allgäu · Bayern",
            country = "Deutschland",
            centerLat = 47.4050, centerLon = 10.3000,
            lifts = listOf(
                lift("oberstdorf-fellhornbahn", "Fellhornbahn", SkiLiftType.CABLE_CAR, 47.4095, 10.2792, 47.4312, 10.2988, 912.0, 2224.0),
                lift("oberstdorf-soellereckbahn", "Söllereckbahn", SkiLiftType.GONDOLA, 47.3872, 10.3532, 47.3698, 10.3602, 890.0, 1970.0),
                lift("oberstdorf-nebelhornbahn", "Nebelhornbahn", SkiLiftType.CABLE_CAR, 47.4132, 10.3245, 47.4208, 10.3362, 1224.0, 2224.0)
            )
        )
    )

    fun findById(id: String): SkiResort? = curated.firstOrNull { it.id == id }

    fun search(query: String, resorts: List<SkiResort> = curated): List<SkiResort> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return resorts
        return resorts.filter {
            it.name.lowercase().contains(q) ||
                it.region.lowercase().contains(q) ||
                it.country.lowercase().contains(q) ||
                it.id.lowercase().contains(q)
        }
    }
}
