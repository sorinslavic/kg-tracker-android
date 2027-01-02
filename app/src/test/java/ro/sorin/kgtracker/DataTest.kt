package ro.sorin.kgtracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.sorin.kgtracker.data.deduplicatedIcons
import ro.sorin.kgtracker.data.fmtDelta
import ro.sorin.kgtracker.data.fmtGeneratLa
import ro.sorin.kgtracker.data.fmtInt
import ro.sorin.kgtracker.data.fmtKg
import ro.sorin.kgtracker.data.fmtSleep
import ro.sorin.kgtracker.data.fmtSleepHalf
import ro.sorin.kgtracker.data.Update
import ro.sorin.kgtracker.data.chartFractions
import ro.sorin.kgtracker.widget.Nav
import ro.sorin.kgtracker.widget.TapZones
import ro.sorin.kgtracker.widget.ViewRange
import ro.sorin.kgtracker.widget.HtmlSource
import ro.sorin.kgtracker.widget.BitmapBudget
import ro.sorin.kgtracker.widget.RenderCheck
import ro.sorin.kgtracker.data.buildRenderPayload
import ro.sorin.kgtracker.data.isIstoric
import org.json.JSONObject
import java.time.LocalDate
import ro.sorin.kgtracker.data.parseDashboard
import ro.sorin.kgtracker.data.parseDump
import ro.sorin.kgtracker.data.dashboardFromDump
import ro.sorin.kgtracker.data.calendarFromDump
import ro.sorin.kgtracker.data.sleepToMinutes

class DataTest {
    private val sample = """
    {"azi":"2026-12-28","kcal":1246,"tinta_kcal":1770,"proteine":96.5,"tinta_prot":200,
     "mese":[
       {"masa":"mic_dejun","logata":true,"kcal":311,"proteine":39.2,"sumar":"iaurt"},
       {"masa":"pranz","logata":true,"kcal":542,"proteine":34.5,"sumar":"ciorba"},
       {"masa":"gustari","logata":true,"kcal":393,"proteine":22.8,"sumar":"alune"},
       {"masa":"cina","logata":false,"kcal":0,"proteine":0,"sumar":null}],
     "kg":99.8,"kg_data":"2026-12-28","dif_ieri":0.45,"dif_30":-2.3,
     "trend_7":[{"data":"2026-12-22","kg":99.6},{"data":"2026-12-28","kg":99.8}],
     "somn_azi":9,"somn_media_7":7.85,"zile_sala":1,
     "activitati_7":[
       {"data":"2026-12-22","activitati":[]},
       {"data":"2026-12-23","activitati":[{"tip":"sala - piept"},{"tip":"alergat"}]},
       {"data":"2026-12-28","activitati":[]}],
     "generat_la":"2026-12-28T16:13:12.056Z"}
    """.trimIndent()

    @Test fun parsesRpcPayload() {
        val d = parseDashboard(sample)!!
        assertEquals(1246, d.kcal)
        assertEquals(99.8, d.kg!!, 0.001)
        assertEquals(0.2, d.trend7Delta!!, 0.001)
        assertEquals(540, d.somnAziMin)
        assertEquals(471, d.somnMedia7Min)
        assertEquals(4, d.mese.size)
        assertEquals(3, d.activitati7.size)
        assertEquals(2, d.trend7.size)
        assertEquals(99.6, d.trend7.first().kg, 0.001)
        assertEquals("18:13:12", fmtGeneratLa(d.generatLa))
    }

    @Test fun nullPayloadIsWrongCode() {
        assertNull(parseDashboard("null"))
        assertNull(parseDashboard(""))
    }

    @Test fun romanianFormatting() {
        assertEquals("1.246", fmtInt(1246))
        assertEquals("99,8", fmtKg(99.8))
        assertEquals("+0,45", fmtDelta(0.45))
        assertEquals("\u22122,3", fmtDelta(-2.3))
        assertEquals("9h 00m", fmtSleep(540))
        assertEquals("9h", fmtSleepHalf(540))
        assertEquals("8h", fmtSleepHalf(471)) // 7h51 -> 8h
        assertEquals("8.5h", fmtSleepHalf(510))
        assertEquals("7.5h", fmtSleepHalf(450))
        assertEquals("—", fmtSleepHalf(null))
        assertEquals(480, sleepToMinutes(8.0))
        assertEquals(480, sleepToMinutes(480.0))
    }

    @Test fun activityDedup() {
        val icons = deduplicatedIcons(listOf("sala - banda", "sala - full body", "alergat"))
        assertEquals(2, icons.size)
        assertTrue(deduplicatedIcons(listOf("inot")).size == 1)
        assertTrue(deduplicatedIcons(emptyList()).isEmpty())
    }

    @Test fun versionComparison() {
        assertTrue(Update.compareVersions("1.1", "1.0") > 0)
        assertTrue(Update.compareVersions("v1.10", "1.9") > 0)
        assertTrue(Update.compareVersions("1.0", "1.0.0") == 0)
        assertTrue(Update.compareVersions("1.0", "1.1") < 0)
    }

    @Test fun releaseParsing() {
        val json = """{"tag_name":"v1.1","assets":[
          {"name":"notes.txt","browser_download_url":"https://example.com/n.txt"},
          {"name":"KG-Tracker.apk","browser_download_url":"https://example.com/KG-Tracker.apk"}]}"""
        val release = Update.parseRelease(json)!!
        assertEquals("1.1", release.version)
        assertEquals("KG-Tracker.apk", release.apkName)
        assertNull(Update.parseRelease("""{"tag_name":"v1.1","assets":[]}"""))
        assertNull(Update.parseRelease("not json"))
    }

    @Test fun navLogic() {
        val today = LocalDate.of(2026, 12, 29)
        // From today, prev pins yesterday; next at today is a no-op.
        assertEquals(true to LocalDate.of(2026, 12, 28), Nav.prev(null, today))
        assertEquals(false to null, Nav.next(null, today))
        // Stepping forward onto today returns to following today (null).
        assertEquals(true to null, Nav.next(LocalDate.of(2026, 12, 28), today))
        assertEquals(true to LocalDate.of(2026, 12, 28), Nav.next(LocalDate.of(2026, 12, 27), today))
        assertEquals(today, Nav.effective(null, today))
        assertEquals(LocalDate.of(2026, 12, 20), Nav.effective(LocalDate.of(2026, 12, 20), today))
    }

    @Test fun chartScaling() {
        assertTrue(chartFractions(emptyList()).isEmpty())
        assertEquals(listOf(0.5f), chartFractions(listOf(99.8)))
        val f = chartFractions(listOf(100.0, 99.5, 99.8))
        assertEquals(3, f.size)
        assertTrue(f[0] > f[2] && f[2] > f[1]) // order preserved
        assertTrue(f.all { it in 0f..1f })
        // Flat series stays mid-chart, not pinned to an edge.
        val flat = chartFractions(listOf(99.8, 99.8, 99.8))
        assertTrue(flat.all { it in 0.4f..0.6f })
    }

    @Test fun tapZones() {
        val h = TapZones.HEADER_FRACTION / 2
        assertEquals(TapZones.Zone.DATE, TapZones.zoneAt(0.05f, h))
        assertEquals(TapZones.Zone.PREV, TapZones.zoneAt(0.475f, h))
        assertEquals(TapZones.Zone.NEXT, TapZones.zoneAt(0.625f, h))
        assertEquals(TapZones.Zone.REFRESH, TapZones.zoneAt(0.775f, h))
        assertEquals(TapZones.Zone.CLAUDE, TapZones.zoneAt(0.95f, h))
        // Below the header everything is body, even under the buttons.
        assertEquals(TapZones.Zone.BODY, TapZones.zoneAt(0.05f, 0.5f))
        assertEquals(TapZones.Zone.BODY, TapZones.zoneAt(0.95f, 0.99f))
        // Comutatorul 7 | 30 | tot: colțul din stânga sus al tabelului.
        assertEquals(TapZones.Zone.RANGE, TapZones.zoneAt(0.10f, 0.42f))
        assertEquals(TapZones.Zone.RANGE, TapZones.zoneAt(0.44f, 0.34f))
        assertEquals(TapZones.Zone.RANGE, TapZones.zoneAt(0.20f, 0.49f))
        assertEquals(TapZones.Zone.BODY, TapZones.zoneAt(0.46f, 0.42f))
        assertEquals(TapZones.Zone.BODY, TapZones.zoneAt(0.10f, 0.30f))
        assertEquals(TapZones.Zone.BODY, TapZones.zoneAt(0.10f, 0.51f))
        // Header hitbox extends below the visual header row.
        assertEquals(TapZones.Zone.PREV, TapZones.zoneAt(0.475f, 0.14f))
    }

    @Test fun viewRangeCycles() {
        assertEquals(ViewRange.MONTH, ViewRange.WEEK.next())
        assertEquals(ViewRange.ALL, ViewRange.MONTH.next())
        assertEquals(ViewRange.WEEK, ViewRange.ALL.next())
        assertEquals(ViewRange.WEEK, ViewRange.fromKey(null))
        assertEquals(ViewRange.WEEK, ViewRange.fromKey("altceva"))
        assertEquals(ViewRange.ALL, ViewRange.fromKey("tot"))
    }

    @Test fun renderPayloadCarriesRangeAndIstoric() {
        val day = LocalDate.of(2026, 12, 29)
        val ist = "{\"tinta_kg\":75,\"zile\":[{\"data\":\"2026-12-28\",\"kg\":80.0}]}"
        val p = JSONObject(buildRenderPayload(
            null, day, day, darkTheme = true, loading = false, stale = false, error = null,
            dumpJson = dumpSample, range = "tot", istoricJson = ist,
        ))
        assertEquals("tot", p.getString("range"))
        assertEquals(1, p.getJSONObject("istoric").getJSONArray("zile").length())
        assertTrue(isIstoric(ist))
        assertTrue(!isIstoric("null"))
        assertTrue(!isIstoric("{\"code\":\"PGRST202\"}"))
    }

    @Test fun renderPayload() {
        val payload = JSONObject(buildRenderPayload(
            dashboardJson = sample,
            selectedDate = LocalDate.of(2026, 12, 28),
            today = LocalDate.of(2026, 12, 29),
            darkTheme = true, loading = true, stale = false, error = null,
        ))
        assertEquals("dark", payload.getString("theme"))
        assertEquals("2026-12-28", payload.getString("selectedDate"))
        assertTrue(payload.getBoolean("loading"))
        assertTrue(payload.isNull("error"))
        assertEquals(1246, payload.getJSONObject("dashboard").getInt("kcal"))
        // No data -> dashboard null, error carried through.
        val empty = JSONObject(buildRenderPayload(
            null, LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29),
            darkTheme = false, loading = false, stale = false, error = "x",
        ))
        assertTrue(empty.isNull("dashboard"))
        assertEquals("x", empty.getString("error"))
    }

    @Test fun hostedPageValidation() {
        assertTrue(HtmlSource.looksValid(
            "<script>function render(p){KG.ready();}</script>"))
        assertTrue(!HtmlSource.looksValid("<html>404 Not Found</html>"))
        assertTrue(!HtmlSource.looksValid(""))
    }

    @Test fun htmlVersionMarker() {
        assertEquals(214, HtmlSource.htmlVersion("<!-- KG_HTML_VERSION=214 -->"))
        assertEquals(0, HtmlSource.htmlVersion("<html>old page, no marker</html>"))
    }

    @Test fun bitmapSlicingKeepsEachTransactionSmall() {
        // v2.4: full-res render, horizontal slices, one Binder
        // transaction per slice. Every slice must stay in budget and
        // the render must stay sharp (near widget pixel size).
        for ((w, h) in listOf(960 to 1620, 1080 to 1920, 1008 to 1560,
                720 to 1280, 1440 to 2560, 360 to 560, 200 to 200,
                5000 to 5000)) {
            val plan = BitmapBudget.plan(w, h)
            assertTrue("$w x $h -> $plan", plan.slices in 1..BitmapBudget.MAX_SLICES)
            assertTrue("$plan sliceBytes", plan.sliceBytes <= BitmapBudget.SLICE_MAX_BYTES)
            assertTrue(plan.width <= BitmapBudget.MAX_WIDTH)
            assertTrue(plan.height <= BitmapBudget.MAX_HEIGHT + BitmapBudget.MAX_SLICES)
            assertEquals(0, plan.height % plan.slices)
            assertEquals(plan.height / plan.slices, plan.sliceHeight)
            // v2.8 seam overlap: duplicated rows in every slice bitmap,
            // still inside the per-transaction budget (asserted above).
            assertEquals(if (plan.slices > 1) BitmapBudget.OVERLAP_PX else 0,
                plan.overlapPx)
            assertEquals(plan.sliceHeight + plan.overlapPx,
                plan.sliceBitmapHeight)
        }
        // Sorin's tall widget: sharp, ~7 slices, not the old 449x756.
        val sorin = BitmapBudget.plan(960, 1620)
        assertEquals(960, sorin.width)
        assertTrue(sorin.height in 1620..1630)
        assertEquals(7, sorin.slices)
        assertTrue(sorin.sliceBytes <= 480_000)
        // Small widget: single slice, untouched size.
        val small = BitmapBudget.plan(360, 560)
        assertEquals(0, small.overlapPx)
        assertEquals(1, small.slices)
        assertEquals(360, small.width)
        assertEquals(560, small.height)
    }

    @Test fun blackRenderDetection() {
        // v2.1 regression: WebView draw produced a pure-black bitmap that
        // covered the placeholder. It must be detected and never sent.
        val black = IntArray(576) { 0xFF000000.toInt() }
        assertTrue(RenderCheck.isBlack(black))
        val light = IntArray(576) { 0xFFFFF6EA.toInt() }
        assertTrue(!RenderCheck.isBlack(light))
        // Dark theme page (#1d1712 bg + cards) is NOT "black".
        val dark = IntArray(576) { i ->
            if (i % 3 == 0) 0xFF261E18.toInt() else 0xFF1D1712.toInt()
        }
        assertTrue(!RenderCheck.isBlack(dark))
        assertTrue(RenderCheck.isBlack(IntArray(0)))
    }

    @Test fun emptyBlueRenderDetection() {
        // v2.5 regression (30 Dec): after a ‹/› tap the loading render
        // captured only the blue page background; black-detection passed
        // it and the widget went solid blue. A background-only gradient
        // must be detected as empty and never delivered.
        val cols = 48; val rows = 48
        fun argb(r: Int, g: Int, b: Int) =
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        // Smooth blue gradient #5b9fe8 -> #356fb4 (page background only).
        val gradient = IntArray(cols * rows) { i ->
            val t = (i / cols).toDouble() / (rows - 1)
            argb(
                (0x5b + (0x35 - 0x5b) * t).toInt(),
                (0x9f + (0x6f - 0x9f) * t).toInt(),
                (0xe8 + (0xb4 - 0xe8) * t).toInt(),
            )
        }
        assertTrue("gradient edges=${RenderCheck.edgeRatio(gradient, cols)}",
            RenderCheck.isEmpty(gradient, cols))
        assertTrue(RenderCheck.isUnusable(gradient, cols))
        assertTrue(!RenderCheck.isBlack(gradient)) // old check waved it through
        // Solid blue, exactly Sorin's screenshot.
        val solid = IntArray(cols * rows) { argb(0x3d, 0x7c, 0xcb) }
        assertTrue(RenderCheck.isEmpty(solid, cols))
        // Painted dashboard: blue bg, glass cards, white text blocks.
        val content = IntArray(cols * rows) { i ->
            val x = i % cols; val y = i / cols
            when {
                y % 12 == 0 -> argb(0xff, 0xff, 0xff)          // card borders
                x in 4..20 && y % 12 in 3..5 -> argb(0xff, 0xff, 0xff) // text
                x in 2..45 && y % 12 in 1..10 -> argb(0x6f, 0xab, 0xe9) // card
                else -> argb(0x3d, 0x7c, 0xcb)                 // background
            }
        }
        assertTrue("content edges=${RenderCheck.edgeRatio(content, cols)}",
            !RenderCheck.isEmpty(content, cols))
        assertTrue(!RenderCheck.isUnusable(content, cols))
        // Dark theme content likewise.
        val darkContent = IntArray(cols * rows) { i ->
            val x = i % cols; val y = i / cols
            if (x in 4..20 && y % 12 in 3..5) argb(0xff, 0xff, 0xff)
            else if (x in 2..45 && y % 12 in 1..10) argb(0x1b, 0x3a, 0x5c)
            else argb(0x0d, 0x21, 0x38)
        }
        assertTrue(!RenderCheck.isUnusable(darkContent, cols))
        // Degenerate input is unusable, never delivered.
        assertTrue(RenderCheck.isUnusable(IntArray(0), cols))
    }

    // --- v2.6 dump architecture ---
    private val dumpSample = """
    {"azi":"2026-12-29","tinta_kcal":1770,"tinta_prot":200,
     "generat_la":"2026-12-29T15:37:41Z",
     "mese":[
       {"data":"2026-12-28","masa":"cina","calorii_kcal":500,"proteine_g":40},
       {"data":"2026-12-29","masa":"mic_dejun","calorii_kcal":285,"proteine_g":30},
       {"data":"2026-12-29","masa":"pranz","calorii_kcal":297,"proteine_g":35},
       {"data":"2026-12-29","masa":"gustare_dimineata","calorii_kcal":200,"proteine_g":20},
       {"data":"2026-12-29","masa":"gustare_pranz","calorii_kcal":280,"proteine_g":22.4}],
     "greutate":[
       {"data":"2026-11-29","greutate_kg":102.3,"ore_somn":null},
       {"data":"2026-12-23","greutate_kg":99.6,"ore_somn":8},
       {"data":"2026-12-24","greutate_kg":99.5,"ore_somn":7.5},
       {"data":"2026-12-25","greutate_kg":99.4,"ore_somn":8},
       {"data":"2026-12-26","greutate_kg":99.9,"ore_somn":7},
       {"data":"2026-12-27","greutate_kg":100.1,"ore_somn":8.5},
       {"data":"2026-12-28","greutate_kg":99.8,"ore_somn":9},
       {"data":"2026-12-29","greutate_kg":99.8,"ore_somn":7}],
     "activitati":[
       {"data":"2026-12-23","tip_activitate":"sala - piept"},
       {"data":"2026-12-23","tip_activitate":"alergat"},
       {"data":"2026-12-26","tip_activitate":"inot"},
       {"data":"2026-12-27","tip_activitate":"sala - full"}]}
    """.trimIndent()

    @Test fun dumpValidation() {
        assertTrue(parseDump(dumpSample) != null)
        assertNull(parseDump("null"))
        assertNull(parseDump(""))
        assertNull(parseDump(sample)) // dashboard shape is not a dump
        assertNull(parseDump("{\"mese\":[]}")) // missing arrays
    }

    @Test fun dashboardComputedFromDumpMatchesSqlSemantics() {
        val dump = parseDump(dumpSample)!!
        val d = dashboardFromDump(dump, LocalDate.of(2026, 12, 29))
        assertEquals(1062, d.getInt("kcal"))
        assertEquals(107.4, d.getDouble("proteine"), 0.001)
        val mese = d.getJSONArray("mese")
        assertEquals(285, mese.getJSONObject(0).getInt("kcal"))
        assertEquals(297, mese.getJSONObject(1).getInt("kcal"))
        assertEquals(480, mese.getJSONObject(2).getInt("kcal")) // snacks grouped
        assertTrue(mese.getJSONObject(2).getBoolean("logata"))
        assertEquals(0, mese.getJSONObject(3).getInt("kcal"))
        assertTrue(!mese.getJSONObject(3).getBoolean("logata"))
        assertEquals(99.8, d.getDouble("kg"), 0.001)
        assertEquals(0.0, d.getDouble("dif_ieri"), 0.001)   // vs 28 dec 99.8
        assertEquals(-2.5, d.getDouble("dif_30"), 0.001)    // vs 29 nov 102.3
        assertEquals(7, d.getJSONArray("trend_7").length())
        assertEquals(99.6, d.getJSONArray("trend_7").getJSONObject(0).getDouble("kg"), 0.001)
        assertEquals(7.0, d.getDouble("somn_azi"), 0.001)
        assertEquals((8+7.5+8+7+8.5+9+7)/7, d.getDouble("somn_media_7"), 0.001)
        val somn3 = d.getJSONArray("somn_3")
        assertEquals(3, somn3.length())
        assertEquals("2026-12-27", somn3.getJSONObject(0).getString("data"))
        assertEquals(7.0, somn3.getJSONObject(2).getDouble("ore_somn"), 0.001)
        val act = d.getJSONArray("activitati_7")
        assertEquals(7, act.length())
        assertEquals("2026-12-23", act.getJSONObject(0).getString("data"))
        assertEquals(2, act.getJSONObject(0).getJSONArray("activitati").length())
        assertEquals("2026-12-29", act.getJSONObject(6).getString("data"))
        assertEquals(0, act.getJSONObject(6).getJSONArray("activitati").length())
        // And it round-trips through the existing dashboard parser.
        val parsed = parseDashboard(d.toString())!!
        assertEquals(1062, parsed.kcal)
        assertEquals(99.8, parsed.kg!!, 0.001)
    }

    @Test fun dashboardFromDumpPastDayAndEmpty() {
        val dump = parseDump(dumpSample)!!
        val past = dashboardFromDump(dump, LocalDate.of(2026, 12, 28))
        assertEquals(500, past.getInt("kcal")) // only cina that day
        assertEquals(99.8, past.getDouble("kg"), 0.001)
        assertEquals(-0.3, past.getDouble("dif_ieri"), 0.001) // vs 27 dec 100.1
        assertEquals(9.0, past.getDouble("somn_azi"), 0.001)
        assertEquals("2026-12-22",
            past.getJSONArray("activitati_7").getJSONObject(0).getString("data"))
        val empty = dashboardFromDump(
            parseDump("{\"mese\":[],\"greutate\":[],\"activitati\":[]}")!!,
            LocalDate.of(2026, 12, 29))
        assertEquals(0, empty.getInt("kcal"))
        assertTrue(empty.isNull("kg"))
        assertTrue(empty.isNull("dif_ieri"))
        assertEquals(0, empty.getJSONArray("trend_7").length())
        assertEquals(7, empty.getJSONArray("activitati_7").length())
    }

    @Test fun calendarFromDumpSumsKcalAndMarksActivity() {
        val today = LocalDate.of(2026, 12, 29)
        val cal = calendarFromDump(parseDump(dumpSample), today)
        assertEquals(today.minusDays(44), cal.start)
        assertEquals(today, cal.end)
        assertEquals(1062, cal.days[today]?.kcal) // all meals summed
        assertEquals(false, cal.days[today]?.hasActivity)
        assertEquals(500, cal.days[LocalDate.of(2026, 12, 28)]?.kcal)
        // Activity-only day: dot, no kcal.
        val act = cal.days[LocalDate.of(2026, 12, 26)]
        assertEquals(true, act?.hasActivity)
        assertNull(act?.kcal)
        // No dump: range still defined, no data.
        val empty = calendarFromDump(null, today)
        assertEquals(today.minusDays(44), empty.start)
        assertTrue(empty.days.isEmpty())
    }

    @Test fun renderPayloadCarriesDump() {
        val payload = JSONObject(buildRenderPayload(
            dashboardJson = null,
            selectedDate = LocalDate.of(2026, 12, 29),
            today = LocalDate.of(2026, 12, 29),
            darkTheme = false, loading = false, stale = false, error = null,
            dumpJson = dumpSample,
        ))
        assertEquals(5, payload.getJSONObject("dump").getJSONArray("mese").length())
        assertTrue(payload.isNull("dashboard"))
    }
}
