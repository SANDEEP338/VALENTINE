package app.wristline.health

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.wristline.link.Sample

/** Samples waiting to reach the iPhone. Rows are deleted only once it confirms them. */
class HealthQueue private constructor(context: Context) : SQLiteOpenHelper(context, "health.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) = db.execSQL(
        // AUTOINCREMENT: ids are never reused, even after rows are deleted.
        "CREATE TABLE samples(id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, " +
            "start INTEGER NOT NULL, finish INTEGER NOT NULL, value REAL NOT NULL)",
    )

    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) = Unit

    fun add(kind: String, start: Long, end: Long, value: Double) {
        writableDatabase.insert("samples", null, ContentValues().apply {
            put("kind", kind); put("start", start); put("finish", end); put("value", value)
        })
    }

    fun next(limit: Int): List<Sample> =
        readableDatabase.rawQuery("SELECT id, kind, start, finish, value FROM samples ORDER BY id LIMIT $limit", null).use { c ->
            buildList { while (c.moveToNext()) add(Sample(c.getLong(0), c.getString(1), c.getLong(2), c.getLong(3), c.getDouble(4))) }
        }

    fun deleteUpTo(id: Long) {
        writableDatabase.delete("samples", "id <= ?", arrayOf(id.toString()))
    }

    /** Keeps the queue bounded if the iPhone is away for weeks. */
    fun deleteOlderThan(epochSeconds: Long) {
        writableDatabase.delete("samples", "finish < ?", arrayOf(epochSeconds.toString()))
    }

    companion object {
        @Volatile private var instance: HealthQueue? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: HealthQueue(context.applicationContext).also { instance = it }
        }
    }
}
