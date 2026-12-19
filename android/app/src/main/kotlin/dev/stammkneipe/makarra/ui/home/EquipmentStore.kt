package dev.stammkneipe.makarra.ui.home

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import dev.stammkneipe.makarra.model.HomeEquipment
import dev.stammkneipe.makarra.network.MakarraJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * "Meine Ausstattung" (ADR-037): what this person can train with. Device only, never sent; the
 * onboarding writes the first value, Einstellungen edits it, the lists filter by it.
 */
interface EquipmentStore {
    val equipment: Flow<HomeEquipment>

    suspend fun save(value: HomeEquipment)

    /** Only the onboarding: keeps a value the person already chose in Einstellungen. */
    suspend fun saveIfUnset(value: HomeEquipment)
}

/** In memory, for tests, demo scenes and previews. */
class MemoryEquipmentStore(
    initial: HomeEquipment? = null,
) : EquipmentStore {
    private val state = MutableStateFlow(initial)
    private val shown = MutableStateFlow(initial ?: HomeEquipment())
    override val equipment: StateFlow<HomeEquipment> = shown.asStateFlow()

    override suspend fun save(value: HomeEquipment) {
        state.value = value
        shown.value = value
    }

    override suspend fun saveIfUnset(value: HomeEquipment) {
        if (state.value == null) save(value)
    }
}

/**
 * A JSON file in `filesDir` through DataStore; outside Room, so sign-out keeps it like
 * [dev.stammkneipe.makarra.training.TrainingPrefs]. An empty or broken file is "not chosen yet".
 */
class DataStoreEquipmentStore(
    context: Context,
) : EquipmentStore {
    private val store: DataStore<String> =
        DataStoreFactory.create(TextSerializer) {
            File(context.applicationContext.filesDir, "datastore/equipment.json")
        }

    override val equipment: Flow<HomeEquipment> = store.data.map { parse(it) ?: HomeEquipment() }

    override suspend fun save(value: HomeEquipment) {
        store.updateData { MakarraJson.encodeToString(HomeEquipment.serializer(), value) }
    }

    override suspend fun saveIfUnset(value: HomeEquipment) {
        store.updateData { text ->
            if (parse(text) == null) MakarraJson.encodeToString(HomeEquipment.serializer(), value) else text
        }
    }

    private fun parse(text: String): HomeEquipment? =
        try {
            text.takeIf(String::isNotBlank)?.let { MakarraJson.decodeFromString(HomeEquipment.serializer(), it) }
        } catch (ignored: SerializationException) {
            null
        }

    private object TextSerializer : Serializer<String> {
        override val defaultValue = ""

        override suspend fun readFrom(input: InputStream): String = input.readBytes().decodeToString()

        override suspend fun writeTo(
            t: String,
            output: OutputStream,
        ) = output.write(t.encodeToByteArray())
    }
}
