package dev.stammkneipe.makarra.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The one Room database of the phone app: the open draft, the outbox, and the mirror of server lists
 * (PLAN.md section 7). The API token is not stored here.
 *
 * The schema JSON of every version is committed under `android/core/data/schemas`. A change to an
 * entity after a version has shipped needs a new version and a migration.
 */
@Database(
    entities = [
        DraftRow::class,
        OutboxRow::class,
        ExerciseRow::class,
        SessionRow::class,
        PlanRow::class,
        TemplateRow::class,
        BodyweightRow::class,
        EnduranceRow::class,
        ProfileRow::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class MakarraDatabase : RoomDatabase() {
    internal abstract fun drafts(): DraftDao

    internal abstract fun outbox(): OutboxDao

    internal abstract fun exercises(): ExerciseMirrorDao

    internal abstract fun sessions(): SessionMirrorDao

    internal abstract fun plans(): PlanMirrorDao

    internal abstract fun templates(): TemplateMirrorDao

    internal abstract fun bodyweight(): BodyweightMirrorDao

    internal abstract fun endurance(): EnduranceMirrorDao

    internal abstract fun profile(): ProfileMirrorDao

    companion object {
        private const val FILE_NAME = "makarra.db"

        /** Adds the endurance plan mirror table; existing mirrors stay untouched. */
        internal val MIGRATION_1_2 =
            object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `mirror_endurance` (" +
                            "`id` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
                            "`json` TEXT NOT NULL, PRIMARY KEY(`id`))",
                    )
                }
            }

        fun open(context: Context): MakarraDatabase {
            val builder =
                Room
                    .databaseBuilder(context, MakarraDatabase::class.java, FILE_NAME)
                    .addMigrations(MIGRATION_1_2)
            return builder.build()
        }
    }
}
