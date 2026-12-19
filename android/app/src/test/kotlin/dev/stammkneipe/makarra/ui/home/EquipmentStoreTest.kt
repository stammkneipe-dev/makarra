package dev.stammkneipe.makarra.ui.home

import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.model.HomeEquipment
import dev.stammkneipe.makarra.model.HomeItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

/** "Meine Ausstattung" on the device: gym by default, the onboarding seeds it once, Einstellungen wins. */
@RunWith(RobolectricTestRunner::class)
class EquipmentStoreTest {
    @Test
    fun defaultSeedThenEdit() =
        runTest {
            val store = DataStoreEquipmentStore(ApplicationProvider.getApplicationContext())
            assertEquals(HomeEquipment(), store.equipment.first())
            store.saveIfUnset(HomeEquipment.Bodyweight)
            assertEquals(HomeEquipment.Bodyweight, store.equipment.first())
            val band = HomeEquipment(gym = false, items = setOf(HomeItem.Band))
            store.save(band)
            store.saveIfUnset(HomeEquipment())
            assertEquals(band, store.equipment.first())
        }
}
