package it.ortix.calendario.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import it.ortix.calendario.core.Codec
import it.ortix.calendario.core.MemoryStore
import it.ortix.calendario.core.Row
import it.ortix.calendario.core.SeenFile

private class Db(context: Context) : SQLiteOpenHelper(context, "indice.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE items(uid TEXT PRIMARY KEY, text TEXT NOT NULL, path TEXT, dirty INTEGER NOT NULL, missing INTEGER)")
        db.execSQL("CREATE TABLE files(path TEXT PRIMARY KEY, size INTEGER, modified INTEGER, uid TEXT, hash TEXT, broken INTEGER)")
        db.execSQL("CREATE TABLE meta(k TEXT PRIMARY KEY, v TEXT NOT NULL)")
        val device = java.util.UUID.randomUUID().toString().replace("-", "").take(12)
        db.execSQL("INSERT INTO meta VALUES('device', ?)", arrayOf(device))
        db.execSQL("INSERT INTO meta VALUES('counter', '0')")
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit
}

/** L'indice su SQLite, nella memoria privata dell'app: mai nella cartella sincronizzata. */
class SqlStore private constructor(private val db: SQLiteDatabase, device: String) : MemoryStore(device) {
    init {
        counter = meta(db, "counter").toLong()
        db.rawQuery("SELECT text, path, dirty, missing FROM items", null).use { c ->
            while (c.moveToNext()) {
                val state = runCatching { Codec.decode(c.getString(0)) }.getOrNull() ?: continue
                rows[state.uid] = Row(state, c.getString(1), c.getInt(2) != 0, if (c.isNull(3)) null else c.getLong(3))
            }
        }
        db.rawQuery("SELECT path, size, modified, uid, hash, broken FROM files", null).use { c ->
            while (c.moveToNext()) {
                val f = SeenFile(c.getString(0), c.getLong(1), c.getLong(2), c.getString(3), c.getString(4), if (c.isNull(5)) null else c.getLong(5))
                files[f.path] = f
            }
        }
    }

    override fun save(row: Row) {
        db.insertWithOnConflict("items", null, ContentValues().apply {
            put("uid", row.state.uid); put("text", Codec.encode(row.state)); put("path", row.path)
            put("dirty", if (row.dirty) 1 else 0); put("missing", row.missingSince)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun save(file: SeenFile) {
        db.insertWithOnConflict("files", null, ContentValues().apply {
            put("path", file.path); put("size", file.size); put("modified", file.modified)
            put("uid", file.uid); put("hash", file.hash); put("broken", file.brokenSince)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun forget(path: String) { db.delete("files", "path = ?", arrayOf(path)) }
    override fun saveCounter(n: Long) = db.execSQL("UPDATE meta SET v = ? WHERE k = 'counter'", arrayOf(n.toString()))

    @Synchronized fun <T> batch(block: () -> T): T {
        db.beginTransaction()
        try { return block().also { db.setTransactionSuccessful() } } finally { db.endTransaction() }
    }

    companion object {
        private fun meta(db: SQLiteDatabase, k: String) =
            db.rawQuery("SELECT v FROM meta WHERE k = ?", arrayOf(k)).use { it.moveToFirst(); it.getString(0) }

        fun open(context: Context): SqlStore {
            val db = Db(context).writableDatabase
            return SqlStore(db, meta(db, "device"))
        }
    }
}
