package it.ortix.calendario.data

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import it.ortix.calendario.core.Entry
import it.ortix.calendario.core.Folder
import it.ortix.calendario.core.FolderUnavailable
import it.ortix.calendario.core.SyncEngine
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentHashMap

/** La cartella scelta dall'utente, letta con lo Storage Access Framework. */
class SafFolder(context: Context, private val tree: Uri) : Folder {
    private val resolver = context.contentResolver
    private val rootId = DocumentsContract.getTreeDocumentId(tree)
    private val dirs = ConcurrentHashMap<String, String>()
    private val ids = ConcurrentHashMap<String, String>()

    private class Child(val id: String, val name: String, val dir: Boolean, val size: Long, val modified: Long)

    private fun uri(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    private fun children(id: String): List<Child> = try {
        val cursor = resolver.query(
            DocumentsContract.buildChildDocumentsUriUsingTree(tree, id),
            arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED),
            null, null, null,
        ) ?: throw FolderUnavailable("La cartella non risponde")
        cursor.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    add(Child(c.getString(0), name, c.getString(2) == Document.MIME_TYPE_DIR, c.getLong(3), c.getLong(4)))
                }
            }
        }
    } catch (e: FolderUnavailable) {
        throw e
    } catch (e: Exception) {
        throw FolderUnavailable("La cartella non è raggiungibile: spostata, eliminata o senza permesso", e)
    }

    /** Null se la cartella è già nostra o vuota, altrimenti un esempio di cosa contiene. */
    fun foreignContent(): String? {
        val all = children(rootId).filter { !it.name.startsWith(".") }
        return if (all.isEmpty() || all.any { it.dir && it.name == SyncEngine.CALENDARS }) null else all.first().name
    }

    /** La memoria interna di chi usa l'app: con un secondo utente non è /storage/emulated/0. */
    @Suppress("DEPRECATION")
    private val internal get() = Environment.getExternalStorageDirectory().path

    /** Il percorso vero, quando la cartella sta nella memoria del telefono o in una scheda SD. */
    val path: String? = if (tree.authority != "com.android.externalstorage.documents") null else {
        val volume = rootId.substringBefore(':')
        val base = if (volume == "primary") internal else "/storage/$volume"
        "$base/${rootId.substringAfter(':', "")}".trimEnd('/')
    }

    /** Le tracce di Syncthing. Le cartelle superiori sono fuori dal permesso: si guarda solo se il segnale esiste, quando Android lo dice. */
    fun signals(): Signals {
        val root = children(rootId)
        val names = root.map { it.name } + root.filter { it.dir && !it.name.startsWith(".") && it.name != SyncEngine.ATTACHMENTS }.flatMap { d -> children(d.id).map { it.name } }
        val marker = root.firstOrNull { it.name == Signals.MARKER }
        return Signals(
            marker = when {
                marker != null -> Marker(if (marker.dir) runCatching { folderId(marker.id) }.getOrNull() else null)
                path != null && Signals.above(File(path), File(if (rootId.startsWith("primary:")) internal else "/storage/${rootId.substringBefore(':')}")) -> Marker(null, above = true)
                else -> null
            },
            versions = root.any { it.name == Signals.VERSIONS },
            incoming = names.count(Signals::incoming),
            conflicts = names.count(Signals::conflict),
        )
    }

    private fun folderId(markerId: String): String? = children(markerId)
        .filter { !it.dir && it.name.startsWith("syncthing-folder-") && it.size <= 4096 }
        .firstNotNullOfOrNull { f -> resolver.openInputStream(uri(f.id))?.use { it.readBytes() }?.let { Signals.folderId(String(it)) } }

    /** I file cambiati per ultimi: dicono se Syncthing ha già visto le modifiche più nuove. */
    fun recent(): List<Recent> = list().filter { !it.path.substringAfterLast('/').startsWith(".") && !Signals.conflict(it.path) }
        .sortedByDescending { it.modified }.take(3).map { e -> Recent(e.path, e.size, e.modified) { read(e.path) } }

    override fun list(): List<Entry> {
        // Da Android 11 una cartella eliminata può risultare vuota invece di dare errore: si controlla la radice.
        val alive = runCatching {
            resolver.query(uri(rootId), arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.moveToFirst() }
        }.getOrNull()
        if (alive != true) throw FolderUnavailable("La cartella non è raggiungibile: spostata, eliminata o senza permesso")
        val out = ArrayList<Entry>()
        val root = children(rootId)
        dirs.clear(); ids.clear()
        for (c in root) {
            if (!c.dir) { ids[c.name] = c.id; out += Entry(c.name, c.size, c.modified); continue }
            if (c.name.startsWith(".")) continue
            dirs[c.name] = c.id
            if (c.name == SyncEngine.ATTACHMENTS) continue
            for (f in children(c.id)) if (!f.dir) {
                val path = "${c.name}/${f.name}"
                ids[path] = f.id
                out += Entry(path, f.size, f.modified)
            }
        }
        return out
    }

    private fun dirId(name: String, create: Boolean): String? {
        if (name.isEmpty()) return rootId
        dirs[name]?.let { return it }
        children(rootId).firstOrNull { it.dir && it.name == name }?.let { dirs[name] = it.id; return it.id }
        if (!create) return null
        val made = DocumentsContract.createDocument(resolver, uri(rootId), Document.MIME_TYPE_DIR, name)
            ?: throw FolderUnavailable("Impossibile creare $name")
        return DocumentsContract.getDocumentId(made).also { dirs[name] = it }
    }

    /** Nel provider di Android l'id è il percorso: così si evita di rileggere tutta la cartella a ogni file. */
    fun document(path: String): Uri? {
        ids[path]?.let { return uri(it) }
        val dir = dirId(path.substringBeforeLast('/', ""), create = false) ?: return null
        return uri("$dir/${path.substringAfterLast('/')}")
    }

    override fun read(path: String): ByteArray? {
        val u = document(path) ?: return null
        return try {
            resolver.openInputStream(u)?.use { it.readBytes() }
        } catch (_: FileNotFoundException) { null }
        catch (_: IllegalArgumentException) { null }
        catch (e: SecurityException) { throw FolderUnavailable("Permesso alla cartella revocato", e) }
    }

    override fun write(path: String, bytes: ByteArray) = try {
        val existing = document(path)?.takeIf { exists(it) }
        val target = existing ?: DocumentsContract.createDocument(
            resolver, uri(dirId(path.substringBeforeLast('/', ""), create = true)!!),
            "application/octet-stream", path.substringAfterLast('/'),
        )?.also { ids[path] = DocumentsContract.getDocumentId(it) } ?: throw FolderUnavailable("Impossibile creare $path")
        resolver.openOutputStream(target, "wt")!!.use { it.write(bytes) }
    } catch (e: FolderUnavailable) {
        throw e
    } catch (e: Exception) {
        dirs.clear(); ids.clear()
        throw FolderUnavailable("Impossibile scrivere nella cartella", e)
    }

    private fun exists(u: Uri) = runCatching {
        resolver.query(u, arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.moveToFirst() }
    }.getOrNull() == true

    override fun delete(path: String) {
        val u = document(path) ?: return
        try { DocumentsContract.deleteDocument(resolver, u) }
        catch (_: FileNotFoundException) {}
        catch (_: IllegalArgumentException) {}
        catch (e: SecurityException) { throw FolderUnavailable("Permesso alla cartella revocato", e) }
        ids.remove(path)
    }
}
