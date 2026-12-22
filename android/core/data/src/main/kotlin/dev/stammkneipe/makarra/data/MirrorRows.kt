package dev.stammkneipe.makarra.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert

// The mirror stores each server row as its API JSON: the server owns these rows (ADR-020), so the
// device does not explode them into columns. `position` keeps the order the server returned.
// One DAO per table; each `replace` empties its table and writes the new rows in one transaction.

/** A mirror row: the API JSON of one server row. */
internal interface MirrorJson {
    val json: String
}

@Entity(tableName = "mirror_exercise")
internal data class ExerciseRow(
    @PrimaryKey val id: String,
    val position: Int,
    override val json: String,
) : MirrorJson

@Dao
internal abstract class ExerciseMirrorDao {
    @Query("SELECT * FROM mirror_exercise ORDER BY position")
    abstract suspend fun rows(): List<ExerciseRow>

    @Query("DELETE FROM mirror_exercise")
    protected abstract suspend fun clear()

    @Insert
    protected abstract suspend fun insert(rows: List<ExerciseRow>)

    @Transaction
    open suspend fun replace(rows: List<ExerciseRow>) {
        clear()
        insert(rows)
    }
}

@Entity(tableName = "mirror_session")
internal data class SessionRow(
    @PrimaryKey val id: String,
    val position: Int,
    override val json: String,
) : MirrorJson

@Dao
internal abstract class SessionMirrorDao {
    @Query("SELECT * FROM mirror_session ORDER BY position")
    abstract suspend fun rows(): List<SessionRow>

    @Query("DELETE FROM mirror_session")
    protected abstract suspend fun clear()

    @Insert
    protected abstract suspend fun insert(rows: List<SessionRow>)

    @Transaction
    open suspend fun replace(rows: List<SessionRow>) {
        clear()
        insert(rows)
    }
}

@Entity(tableName = "mirror_plan")
internal data class PlanRow(
    @PrimaryKey val id: String,
    val position: Int,
    override val json: String,
) : MirrorJson

@Dao
internal abstract class PlanMirrorDao {
    @Query("SELECT * FROM mirror_plan ORDER BY position")
    abstract suspend fun rows(): List<PlanRow>

    @Query("DELETE FROM mirror_plan")
    protected abstract suspend fun clear()

    @Insert
    protected abstract suspend fun insert(rows: List<PlanRow>)

    @Transaction
    open suspend fun replace(rows: List<PlanRow>) {
        clear()
        insert(rows)
    }
}

@Entity(tableName = "mirror_template")
internal data class TemplateRow(
    @PrimaryKey val id: String,
    val position: Int,
    override val json: String,
) : MirrorJson

@Dao
internal abstract class TemplateMirrorDao {
    @Query("SELECT * FROM mirror_template ORDER BY position")
    abstract suspend fun rows(): List<TemplateRow>

    @Query("DELETE FROM mirror_template")
    protected abstract suspend fun clear()

    @Insert
    protected abstract suspend fun insert(rows: List<TemplateRow>)

    @Transaction
    open suspend fun replace(rows: List<TemplateRow>) {
        clear()
        insert(rows)
    }
}

@Entity(tableName = "mirror_bodyweight")
internal data class BodyweightRow(
    @PrimaryKey val id: String,
    val position: Int,
    override val json: String,
) : MirrorJson

@Dao
internal abstract class BodyweightMirrorDao {
    @Query("SELECT * FROM mirror_bodyweight ORDER BY position")
    abstract suspend fun rows(): List<BodyweightRow>

    @Query("DELETE FROM mirror_bodyweight")
    protected abstract suspend fun clear()

    @Insert
    protected abstract suspend fun insert(rows: List<BodyweightRow>)

    @Transaction
    open suspend fun replace(rows: List<BodyweightRow>) {
        clear()
        insert(rows)
    }
}

@Entity(tableName = "mirror_endurance")
internal data class EnduranceRow(
    @PrimaryKey val id: String,
    val position: Int,
    override val json: String,
) : MirrorJson

@Dao
internal abstract class EnduranceMirrorDao {
    @Query("SELECT * FROM mirror_endurance ORDER BY position")
    abstract suspend fun rows(): List<EnduranceRow>

    @Query("DELETE FROM mirror_endurance")
    protected abstract suspend fun clear()

    @Insert
    protected abstract suspend fun insert(rows: List<EnduranceRow>)

    @Transaction
    open suspend fun replace(rows: List<EnduranceRow>) {
        clear()
        insert(rows)
    }
}

/** The table holds at most this one row. */
internal const val PROFILE_ROW_ID = 0

@Entity(tableName = "mirror_profile")
internal data class ProfileRow(
    @PrimaryKey val id: Int,
    override val json: String,
) : MirrorJson

@Dao
internal interface ProfileMirrorDao {
    @Query("SELECT * FROM mirror_profile WHERE id = $PROFILE_ROW_ID")
    suspend fun row(): ProfileRow?

    @Upsert
    suspend fun put(row: ProfileRow)
}
