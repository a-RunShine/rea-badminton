package cn.edu.swun.badminton.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [AccountEntity::class, OrderEntity::class, OrderSessionEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao

    abstract fun orderDao(): OrderDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "badminton.db",
            )
                .addMigrations(MIGRATION_1_2)
                .build()

        /** 只新增订单两张表，账号表原样保留，升级不会丢登录。 */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `orders` (
                        `orderId` TEXT NOT NULL,
                        `accountId` TEXT NOT NULL,
                        `accountName` TEXT NOT NULL,
                        `date` TEXT NOT NULL,
                        `fieldId` TEXT NOT NULL,
                        `fieldName` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`orderId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `order_sessions` (
                        `orderId` TEXT NOT NULL,
                        `sessionId` TEXT NOT NULL,
                        `date` TEXT NOT NULL,
                        `startTime` TEXT NOT NULL,
                        `endTime` TEXT NOT NULL,
                        `placeName` TEXT NOT NULL,
                        PRIMARY KEY(`orderId`, `sessionId`),
                        FOREIGN KEY(`orderId`) REFERENCES `orders`(`orderId`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_order_sessions_date` " +
                        "ON `order_sessions` (`date`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_order_sessions_orderId` " +
                        "ON `order_sessions` (`orderId`)",
                )
            }
        }
    }
}
