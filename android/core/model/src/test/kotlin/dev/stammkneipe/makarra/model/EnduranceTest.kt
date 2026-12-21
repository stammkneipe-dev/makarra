package dev.stammkneipe.makarra.model

import kotlinx.serialization.json.Json
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EnduranceTest {
    private val json = Json { ignoreUnknownKeys = true }

    private val planJson = """
        {"endurance_plans":[{"id":"e1","planned_on":"2026-12-21","title":"6×400 m","notes":null,
         "discipline":"run","recipe_version":1,
         "recipe":{"version":1,"discipline":"run","blocks":[{"repeat":6,"steps":[
           {"role":"work","distance_m":400,"target":{"kind":"pace_km","seconds":270}},
           {"role":"recovery","distance_m":200,"target":{"kind":"pace_km","seconds":390}}]}]},
         "revision":1,"created_at":"2026-12-20T10:00:00.000Z","updated_at":"2026-12-20T10:00:00.000Z",
         "summary":{"warmup_s":0,"work_s":648,"recovery_s":468,"cooldown_s":0,"total_s":1116,"work_m":2400,"total_m":3600}}]}
    """

    @Test
    fun decodesRecipeAndSummary() {
        val list = json.decodeFromString(EndurancePlanList.serializer(), planJson)
        val plan = list.endurancePlans.single()
        val block = plan.recipe.blocks.single()
        assertEquals(EnduranceDiscipline.Run, plan.discipline)
        assertEquals(6, block.repeatCount)
        assertEquals(400, block.steps.first().distanceM)
        assertEquals(1116, plan.summary?.totalS)
        assertEquals(3600, plan.summary?.totalM)
    }

    @Test
    fun skipsAnUnknownDisciplineInsteadOfFailingTheList() {
        val future = planJson.replace("\"discipline\":\"run\"", "\"discipline\":\"rowing\"")
        val list = json.decodeFromString(EndurancePlanList.serializer(), future)
        assertEquals(emptyList(), list.endurancePlans)
    }

    @Test
    fun formatsClockPaceAndMeters() {
        assertEquals("18:36", EnduranceFormat.clock(1116))
        assertEquals("1:05:00", EnduranceFormat.clock(3900))
        assertEquals("4:30", EnduranceFormat.pace(270))
        assertEquals("800 m", EnduranceFormat.meters(800, Locale.GERMANY))
        assertEquals("3,6 km", EnduranceFormat.meters(3600, Locale.GERMANY))
        assertEquals("3.6 km", EnduranceFormat.meters(3600, Locale.US))
    }

    @Test
    fun resolvesTargetsWithFtpOnlyWhenKnown() {
        val ftp = EnduranceTarget(kind = "ftp_pct", value = 90)
        assertEquals(EnduranceTargetValue.FtpPercent(90, null), ftp.resolve())
        assertEquals(EnduranceTargetValue.FtpPercent(90, 225), ftp.resolve(250))
        assertEquals(EnduranceTargetValue.FtpPercent(90, 180), ftp.resolve(200))
        assertEquals(
            EnduranceTargetValue.Pace(270, per100M = false),
            EnduranceTarget(kind = "pace_km", seconds = 270).resolve(),
        )
        assertEquals(EnduranceTargetValue.HeartRateZone(4), EnduranceTarget(kind = "hr_zone", value = 4).resolve())
        assertEquals(EnduranceTargetValue.Rpe(8), EnduranceTarget(kind = "rpe", value = 8).resolve())
        assertNull(null.resolve(250))
        assertNull(EnduranceTarget(kind = "watts", value = 200).resolve())
    }
}
