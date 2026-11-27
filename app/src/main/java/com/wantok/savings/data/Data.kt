package com.wantok.savings.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

object T {
    const val CONTRIBUTION = "CONTRIBUTION"
    const val LOAN = "LOAN"
    const val REPAYMENT = "REPAYMENT"
    const val EXPENSE = "EXPENSE"
}

@Entity(tableName = "grp")
data class Grp(
    @PrimaryKey val id: Int = 1,
    val name: String,
    val currency: String,
    val amount: Double,
    val frequency: String,
    val startDate: Long
)

@Entity
data class Member(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String,
    val role: String = "member"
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
    val createdAt: Long = System.currentTimeMillis()
)

@Entity
data class Audit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val txnId: Long,
    val action: String,
    val detail: String,
    val at: Long = System.currentTimeMillis()
)

@Dao
interface SavingsDao {
    @Query("SELECT * FROM grp WHERE id = 1") fun group(): Flow<Grp?>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveGroup(g: Grp)
    @Query("SELECT * FROM Member ORDER BY name") fun members(): Flow<List<Member>>
    @Insert suspend fun addMember(m: Member): Long
    @Query("SELECT * FROM Txn WHERE deleted = 0 ORDER BY date DESC, createdAt DESC") fun txns(): Flow<List<Txn>>
    @Insert suspend fun addTxn(t: Txn): Long
    @Query("UPDATE Txn SET deleted = 1 WHERE id = :id") suspend fun softDelete(id: Long)
    @Insert suspend fun addAudit(a: Audit)
    @Query("SELECT * FROM Audit ORDER BY at DESC") fun audits(): Flow<List<Audit>>
}

@Database(entities = [Grp::class, Member::class, Txn::class, Audit::class], version = 1, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun dao(): SavingsDao

    companion object {
        @Volatile private var inst: Db? = null
        fun get(c: Context): Db = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(c.applicationContext, Db::class.java, "wantok.db").build().also { inst = it }
        }
    }
}
