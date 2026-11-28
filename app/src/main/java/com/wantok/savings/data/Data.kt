package com.wantok.savings.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import java.util.UUID

object T {
    const val CONTRIBUTION = "CONTRIBUTION"
    const val LOAN = "LOAN"
    const val REPAYMENT = "REPAYMENT"
    const val EXPENSE = "EXPENSE"
    const val PAYOUT = "PAYOUT"
}

@Entity(tableName = "grp")
data class Grp(
    @PrimaryKey val id: Int = 1,
    val name: String,
    val currency: String,
    val amount: Double,
    val frequency: String,
    val startDate: Long,
    val uid: String = UUID.randomUUID().toString()
)

@Entity
data class Member(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String,
    val role: String = "member",
    val uid: String = UUID.randomUUID().toString()
)

@Entity
data class Txn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val memberId: Long?,
    val type: String,
    val amount: Double,
    val date: Long,
    val note: String = "",
    val interestRate: Double = 0.0,
    val dueDate: Long? = null,
    val deleted: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val uid: String = UUID.randomUUID().toString()
)

@Entity
data class Audit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val txnId: Long,
    val action: String,
    val detail: String,
    val at: Long = System.currentTimeMillis()
)

@Entity
data class Turn(@PrimaryKey val memberId: Long, val position: Int)

@Dao
interface SavingsDao {
    @Query("SELECT * FROM grp WHERE id = 1") fun group(): Flow<Grp?>
    @Query("SELECT * FROM grp WHERE id = 1") suspend fun groupOnce(): Grp?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveGroup(g: Grp)
    @Query("SELECT * FROM Member ORDER BY name") fun members(): Flow<List<Member>>
    @Query("SELECT * FROM Member") suspend fun membersOnce(): List<Member>
    @Insert suspend fun addMember(m: Member): Long
    @Query("SELECT * FROM Txn WHERE deleted = 0 ORDER BY date DESC, createdAt DESC") fun txns(): Flow<List<Txn>>
    @Query("SELECT * FROM Txn") suspend fun txnsAll(): List<Txn>
    @Insert suspend fun addTxn(t: Txn): Long
    @Query("UPDATE Txn SET deleted = 1 WHERE id = :id") suspend fun softDelete(id: Long)
    @Query("UPDATE Txn SET deleted = 1 WHERE uid = :uid") suspend fun softDeleteUid(uid: String)
    @Insert suspend fun addAudit(a: Audit)
    @Query("SELECT * FROM Audit ORDER BY at DESC") fun audits(): Flow<List<Audit>>
    @Query("SELECT * FROM Turn ORDER BY position") fun turns(): Flow<List<Turn>>
    @Query("SELECT * FROM Turn ORDER BY position") suspend fun turnsOnce(): List<Turn>
    @Insert suspend fun addTurns(t: List<Turn>)
    @Query("DELETE FROM Turn") suspend fun clearTurns()
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE grp ADD COLUMN uid TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE Member ADD COLUMN uid TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE Txn ADD COLUMN uid TEXT NOT NULL DEFAULT ''")
        db.execSQL("UPDATE grp SET uid = lower(hex(randomblob(16)))")
        db.execSQL("UPDATE Member SET uid = lower(hex(randomblob(16)))")
        db.execSQL("UPDATE Txn SET uid = lower(hex(randomblob(16)))")
        db.execSQL("CREATE TABLE IF NOT EXISTS Turn (memberId INTEGER NOT NULL, position INTEGER NOT NULL, PRIMARY KEY(memberId))")
    }
}

@Database(entities = [Grp::class, Member::class, Txn::class, Audit::class, Turn::class], version = 2, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun dao(): SavingsDao

    companion object {
        @Volatile private var inst: Db? = null
        fun get(c: Context): Db = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(c.applicationContext, Db::class.java, "wantok.db")
                .addMigrations(MIGRATION_1_2).build().also { inst = it }
        }
    }
}
