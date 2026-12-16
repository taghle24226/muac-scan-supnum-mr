package mr.supnum.muacscan.ui.flow

import org.junit.Assert.assertEquals
import org.junit.Test

/** A simulated measurement must always be labelled, whatever was typed in the household field. */
class SimulationLabelTest {
    @Test
    fun emptyFieldGivesTheLabel() {
        assertEquals("SIMULATION", simulationLabel(null))
        assertEquals("SIMULATION", simulationLabel("   "))
    }

    @Test
    fun typedCodeIsKeptAfterTheLabel() {
        assertEquals("SIMULATION M-042", simulationLabel("M-042"))
        assertEquals("SIMULATION M-042", simulationLabel(" M-042 "))
    }

    @Test
    fun labelIsNotDoubled() {
        assertEquals("SIMULATION", simulationLabel("SIMULATION"))
        assertEquals("SIMULATION M-042", simulationLabel("SIMULATION M-042"))
    }
}
