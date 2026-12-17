package nl.markmaaktmedia.markmysteps.next

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TripKeepTest {
    private lateinit var home: File
    private val mine = "0b9f3c1e-1111-4222-8333-444455556666"
    private val other = "7c2d4e5f-1111-4222-8333-444455556666"
    private val followed = FollowIds.tripId("0123456789ab")

    @Before fun start() { home = Files.createTempDirectory("keep").toFile(); TripKeep.init(home) }
    @After fun stop() { home.deleteRecursively() }

    private fun keep(id: String, raw: String = "[]") = TripKeep.put(id, TripKeep.Part.Media, raw, TripKeep.turn)
    private fun kept(id: String) = TripKeep.get(id, TripKeep.Part.Media)

    @Test fun whatTheServerSaidComesBack() {
        assertNull(kept(mine))
        keep(mine, "[1]")
        assertEquals("[1]", kept(mine))
        assertNull(TripKeep.get(mine, TripKeep.Part.Stops))
        assertNull(kept(other))
    }

    @Test fun signingOutTakesYourTripsAndLeavesTheFollowedOnes() {
        keep(mine); keep(followed)
        TripKeep.opened(mine).photos = emptyList()
        TripKeep.opened(followed).photos = emptyList()
        TripKeep.clear(home)
        assertNull(kept(mine))
        assertNull(TripKeep.opened(mine).photos)
        assertNotNull(kept(followed))
        assertNotNull(TripKeep.opened(followed).photos)
    }

    @Test fun anAnswerFromBeforeSigningOutIsNotKept() {
        val asked = TripKeep.turn
        TripKeep.clear(home)
        TripKeep.put(mine, TripKeep.Part.Media, "[1]", asked)
        TripKeep.show(mine, asked) { photos = emptyList() }
        assertNull(kept(mine))
        assertNull(TripKeep.opened(mine).photos)
    }

    @Test fun aTripThatLeftTheListGoes() {
        keep(mine); keep(other); keep(followed)
        TripKeep.only(listOf(mine))
        assertNotNull(kept(mine))
        assertNull(kept(other))
        assertNotNull(kept(followed))
    }

    @Test fun aFollowThatEndsGoes() {
        keep(mine); keep(followed)
        TripKeep.forget(followed)
        assertNull(kept(followed))
        assertNotNull(kept(mine))
    }

    @Test fun anIdNeverLeavesItsFolder() {
        keep("../../elders")
        assertEquals(listOf("own"), home.list()!!.toList())
        assertEquals("[]", kept("../../elders"))
    }
}
