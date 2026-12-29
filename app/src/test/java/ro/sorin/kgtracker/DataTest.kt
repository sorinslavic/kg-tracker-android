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
import ro.sorin.kgtracker.data.Update
import ro.sorin.kgtracker.data.parseDashboard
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
}
