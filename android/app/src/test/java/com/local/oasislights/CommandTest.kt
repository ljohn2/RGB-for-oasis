package com.local.oasislights

import com.local.oasislights.data.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class CommandTest {
    private val light = OasisLight("private-id", "private-name", "Lamp", "", "", true, true, 75, 2700)

    @Test fun lastModeWinsAndOffCancelsPendingSlider() {
        val rgb = Adjustment(kelvin = 2500).followedBy(Adjustment(brightness = 30))
            .followedBy(Adjustment(rgb = 0x00ff00)).followedBy(Adjustment(brightness = 20))
        assertEquals(Adjustment(rgb = 0x00ff00, brightness = 20), rgb)
        val dev = rgb.payload(light).getJSONObject(light.device)
        assertEquals(setOf("Power", "Light Set"), dev.keys().asSequence().toSet())
        val channels = dev.getJSONObject("Light Set")
        assertEquals(0.0548, channels.getDouble("green"), 0.0001)
        assertEquals(0.0, channels.getDouble("warm"), 0.0)
        assertEquals(0.0, channels.getDouble("cold"), 0.0)
        val white = rgb.followedBy(Adjustment(kelvin = 3000))
        assertEquals(Adjustment(kelvin = 3000, brightness = 20), white)
        val off = white.followedBy(Adjustment(power = false))
        assertEquals(Adjustment(power = false), off)
        assertEquals(setOf("Power"), off.payload(light).getJSONObject(light.device).keys().asSequence().toSet())
    }

    @Test fun brightnessFollowsAcknowledgedColorOnly() {
        val active = RgbReading(0xff0000, 40, 75, 2700)
        val brightness = Adjustment(brightness = 60)
        assertEquals(0xff0000, brightness.resolve(active, 75).rgb)
        assertNull(brightness.resolve(null, 75).rgb)
        val white = brightness.followedBy(Adjustment(kelvin = 3000)).resolve(active, 75)
        assertEquals(setOf("Power", "Brightness", "CCT"), white.payload(light).getJSONObject(light.device).keys().asSequence().toSet())
    }

    @Test fun nextWriteRunsAsSoonAsTheFirstTimesOut() = runBlocking {
        val gate = CommandGate()
        val release = CompletableDeferred<Unit>()
        val order = mutableListOf<String>()
        val first = launch {
            runCatching {
                gate.run {
                    order.add("start")
                    release.await()
                    order.add("timeout")
                    error("Timeout")
                }
            }
        }
        val second = launch { gate.run { order.add("next") } }
        yield()
        assertEquals(listOf("start"), order)
        release.complete(Unit)
        first.join()
        // A ready waiter only needs a turn on the dispatcher, no timer.
        yield()
        assertTrue(second.isCompleted)
        assertEquals(listOf("start", "timeout", "next"), order)
    }

    @Test fun checksPerNodeResultsAndMissingResponses() {
        val ids = setOf("a", "b")
        assertEquals(setOf("b"), unconfirmed("""[{"node_id":"b","status":"failure"},{"node_id":"a","status":"success"}]""", ids))
        assertEquals(setOf("b"), unconfirmed("""{"results":[{"node_id":"a","success":true}]}""", ids))
        assertEquals(ids, unconfirmed("""{"status":"failure"}""", ids))
        assertEquals(ids, unconfirmed("""[{"node_id":"other"}]""", ids))
        assertTrue(unconfirmed("{}", ids).isEmpty())
        assertTrue(unconfirmed("", ids).isEmpty())
    }

    @Test fun diagnosticsAreBoundedAndAnonymous() {
        CommandHistory.clear()
        val entry = light.id to Adjustment(power = false).payload(light)
        repeat(45) { CommandHistory.record(listOf(entry), 23, 1) }
        CommandHistory.connectivity(0, 1)
        CommandHistory.connectivity(0, 1)
        val recent = CommandHistory.snapshot()
        assertEquals(40, recent.lines().size)
        assertEquals(1, recent.lines().count { "online" in it })
        assertTrue("unconfirmed" in recent)
        assertFalse("private" in recent)
        CommandHistory.clear()
    }
}
