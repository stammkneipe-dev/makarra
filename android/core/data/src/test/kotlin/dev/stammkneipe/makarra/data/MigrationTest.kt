package dev.stammkneipe.makarra.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.assertEquals

/** The v1 mirror database keeps its rows and gains the endurance mirror table on upgrade to v2. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    @Test
    fun migration1To2AddsEnduranceTableAndKeepsExistingMirrorRows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("makarra.db")
        dbFile.parentFile?.mkdirs()
        dbFile.delete()
        val schemaFile = File("schemas/dev.stammkneipe.makarra.data.MakarraDatabase/1.json")
        val schema =
            Json
                .parseToJsonElement(schemaFile.readText())
                .jsonObject
                .getValue("database")
                .jsonObject
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            schema.getValue("entities").jsonArray.forEach { entity ->
                val table =
                    entity.jsonObject
                        .getValue("tableName")
                        .jsonPrimitive.content
                val sql =
                    entity.jsonObject
                        .getValue("createSql")
                        .jsonPrimitive.content
                        .replace("\$" + "{TABLE_NAME}", table)
                db.execSQL(sql)
            }
            schema.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.execSQL("INSERT INTO mirror_plan (id, position, json) VALUES ('p1', 0, '{}')")
            db.version = 1
        }

        runBlocking(Dispatchers.IO) {
            val migrated = MakarraDatabase.open(context)
            try {
                assertEquals(listOf("p1"), migrated.plans().rows().map { it.id })
                assertEquals(emptyList(), migrated.endurance().rows())
            } finally {
                migrated.close()
            }
        }
        dbFile.delete()
    }
}
