package mr.supnum.muacscan.core.models

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModelCatalogTest {
    @Test
    fun idsAreUnique() {
        assertEquals(ModelCatalog.ALL.size, ModelCatalog.ALL.map { it.id }.toSet().size)
    }

    @Test
    fun referenceSelectionUsesRunnableReferenceModelsOfThePlatform() {
        for (platform in Platform.entries) {
            val sel = ModelCatalog.reference(platform)
            for (role in ModelRole.entries) {
                val d = ModelCatalog.byId(sel.idFor(role))
                assertNotNull(d)
                d!!
                assertEquals(role, d.role)
                assertEquals(ModelStatus.REFERENCE, d.status)
                assertTrue(platform in d.platforms) { "${d.id} on $platform" }
                assertTrue(d.runnable)
            }
        }
    }

    @Test
    fun exactlyOneReferencePerRoleAndPlatform() {
        for (platform in Platform.entries) for (role in ModelRole.entries) {
            assertEquals(1, ModelCatalog.forRole(role, platform).count { it.status == ModelStatus.REFERENCE }) { "$role $platform" }
        }
    }

    @Test
    fun candidatesAreNeverRunnable() {
        val candidates = ModelCatalog.ALL.filter { it.status != ModelStatus.REFERENCE }
        assertTrue(candidates.map { it.id }.containsAll(listOf(ModelCatalog.RTMPOSE_S, ModelCatalog.RTMPOSE_M, ModelCatalog.RTMPOSE_L, ModelCatalog.EDGE_SAM)))
        candidates.forEach { assertFalse(it.runnable) { it.id } }
        assertEquals(ModelStatus.CANDIDATE_LICENCE_BLOCKED, ModelCatalog.byId(ModelCatalog.EDGE_SAM)!!.status)
    }
}
