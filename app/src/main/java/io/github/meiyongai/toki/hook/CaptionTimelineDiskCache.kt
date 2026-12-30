package io.github.meiyongai.toki.subtitle.hook

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Worker-only. Track digests and source text stay in the host's private storage. */
internal object CaptionTimelineDiskCache {
    const val MAX_TRACKS = 512
    private var archive: CaptionArchive? = null

    private fun current(): CaptionArchive? {
        val context = HookRuntime.hostContext ?: return null
        archive?.let {
            if (it.context === context) return it
            it.close()
        }
        return CaptionArchive(context).also { archive = it }
    }

    @Synchronized fun read(identity: String): String? = try {
        if (identity.isBlank()) null else current()?.read(identity)
    } catch (error: Exception) {
        HookRuntime.event("CaptionPrefetch", "timeline restore unavailable type=" + error.javaClass.simpleName)
        null
    }

    @Synchronized fun associate(video: String, identity: String): Boolean = try {
        current()?.associate(video, identity) == true
    } catch (_: Exception) { false }

    @Synchronized fun archivedTrack(video: String): String? = try {
        current()?.archivedTrack(video)
    } catch (_: Exception) { null }

    @Synchronized fun save(identity: String, body: String) {
        try {
            current()?.save(identity, body)
        } catch (error: Exception) {
            HookRuntime.event("CaptionPrefetch", "timeline write unavailable type=" + error.javaClass.simpleName)
        }
    }
}

/** One row per track avoids rewriting every other subtitle on each download. */
internal class CaptionArchive(
    val context: Context,
    private val maxTracks: Int = CaptionTimelineDiskCache.MAX_TRACKS,
    private val maxBytes: Long = 32L * 1024 * 1024
) : SQLiteOpenHelper(context, "toki_caption_archive.db", null, 1) {
    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE tracks (id TEXT PRIMARY KEY NOT NULL, body BLOB NOT NULL)")
        db.execSQL("CREATE TABLE downloads (video TEXT PRIMARY KEY NOT NULL, " +
            "track TEXT NOT NULL REFERENCES tracks(id) ON DELETE CASCADE)")
        db.execSQL("CREATE INDEX download_track ON downloads(track)")
        // The helper creates the table and imports the small legacy archive in one
        // transaction. Leave the old preferences intact for the previous version.
        val old = context.getSharedPreferences("toki_caption_timelines", Context.MODE_PRIVATE).all
        val order = linkedSetOf<String>()
        (old["_track_order"] as? String)?.split(',')?.filterTo(order) { it in old }
        order.addAll(old.keys)
        for (id in order) {
            if (id == "_track_order") continue
            val body = old[id] as? String ?: continue
            insert(db, id, body)
        }
        trim(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("Unexpected caption archive schema")
    }

    fun read(identity: String): String? = readableDatabase.rawQuery(
        "SELECT body FROM tracks WHERE id=? AND length(body) BETWEEN 1 AND 1048576", arrayOf(identity)
    ).use { if (it.moveToFirst()) String(it.getBlob(0), Charsets.UTF_8) else null }

    // A stripped offline model can lack the original URL. Keep only the video
    // digest and the exact archived track, with the same lifetime as its body.
    fun associate(video: String, identity: String): Boolean {
        if (video.isBlank() || identity.isBlank()) return false
        val key = videoKey(video)
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("INSERT OR REPLACE INTO downloads(video,track) VALUES (?,?)", arrayOf(key, identity))
            db.execSQL("DELETE FROM downloads WHERE rowid IN (SELECT rowid FROM downloads " +
                "ORDER BY rowid DESC LIMIT -1 OFFSET ?)", arrayOf(maxTracks))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return true
    }

    // A video ID is opaque data. URL normalization discards an opaque URI's
    // scheme-specific part and would map distinct IDs to the same key.
    private fun videoKey(video: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(video.toByteArray(Charsets.UTF_8))
        return java.util.Base64.getEncoder().encodeToString(digest)
    }

    fun archivedTrack(video: String): String? {
        val key = videoKey(video)
        return readableDatabase.rawQuery("SELECT track FROM downloads WHERE video=?", arrayOf(key))
            .use { if (it.moveToFirst()) it.getString(0) else null }
    }

    fun save(identity: String, body: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (insert(db, identity, body)) trim(db)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun insert(db: SQLiteDatabase, id: String, body: String): Boolean {
        if (id.isBlank() || id.length > 256 || body.length !in 1..1_048_576) return false
        val bytes = body.toByteArray(Charsets.UTF_8)
        if (bytes.size > 1_048_576 || bytes.size > maxBytes) return false
        // REPLACE deletes the parent row and cascades to every associated download.
        // Change only the body and recency of a growing track, preserving the stable id.
        db.compileStatement("UPDATE tracks SET body=?2, rowid=(SELECT COALESCE(MAX(rowid),0)+1 FROM tracks) " +
            "WHERE id=?1 AND body<>?2").use {
            it.bindString(1, id)
            it.bindBlob(2, bytes)
            if (it.executeUpdateDelete() == 1) return true
        }
        db.compileStatement("INSERT OR IGNORE INTO tracks(id,body) VALUES (?1,?2)").use {
            it.bindString(1, id)
            it.bindBlob(2, bytes)
            return it.executeInsert() != -1L
        }
    }

    private fun trim(db: SQLiteDatabase) {
        var count = 0
        var bytes = 0L
        var cutoff: Long? = null
        db.rawQuery("SELECT rowid,length(body) FROM tracks ORDER BY rowid DESC", null).use { rows ->
            while (rows.moveToNext()) {
                bytes += rows.getLong(1)
                if (++count > maxTracks || bytes > maxBytes) {
                    cutoff = rows.getLong(0)
                    break
                }
            }
        }
        cutoff?.let { db.delete("tracks", "rowid<=?", arrayOf(it.toString())) }
    }
}
