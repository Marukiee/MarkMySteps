package nl.markmaaktmedia.markmysteps.next

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroundTintTest {
    @Test fun readsTheColoursAStyleWrites() {
        assertEquals(listOf(255f, 255f, 255f, 1f), GroundTint.parse("#fff")!!.toList())
        assertEquals(listOf(10f, 20f, 30f, 0.5f), GroundTint.parse("rgba(10, 20, 30, 0.5)")!!.toList())
        assertEquals(listOf(255, 0, 0), GroundTint.parse("hsl(0, 100%, 50%)")!!.take(3).map { Math.round(it) })
        assertNull(GroundTint.parse("interpolate"))
    }

    @Test fun aYellowCoverWarmsTheMapABlueOneCoolsIt() {
        val warm = GroundTint.parse(GroundTint.tintColor("#e0e0e0", GroundTint.target(0xFFD4A017.toInt(), false)!!)!!)!!
        val cool = GroundTint.parse(GroundTint.tintColor("#e0e0e0", GroundTint.target(0xFF2F7FD4.toInt(), false)!!)!!)!!
        assertTrue(warm[0] > warm[2])
        assertTrue(cool[2] > cool[0])
    }

    @Test fun aNearlyGreyCoverLeavesTheMapAlone() {
        assertNull(GroundTint.target(0xFF808282.toInt(), false))
        assertNull(GroundTint.target(null, true))
    }

    @Test fun tintsColoursInAnExpressionAndNothingElse() {
        val json = """["interpolate", ["linear"], ["zoom"], 5.0, ["rgba", 255.0, 255.0, 255.0, 1.0], 10.0, "#000000"]"""
        val out = GroundTint.tintExpression(json, floatArrayOf(255f, 0f, 0f), 0.5f)
        assertEquals("""["interpolate", ["linear"], ["zoom"], 5.0, ["rgba", 255, 128, 128, 1.0], 10.0, "rgba(128, 0, 0, 1.0)"]""", out)
    }
}
