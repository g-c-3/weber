package io.github.g_c_3.ardour

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract

// A folder other than Downloads that the owner picked in the phone's own folder picker (DECISIONS.md 372). Android grants Ardour
// that folder alone, without a permission. A file is saved into Downloads as always and then moved here, so pausing and resuming
// work the same; if the move fails the file stays in Downloads.
object SaveFolder {
    class Placed(val doc: Uri, val name: String)

    fun pickIntent(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
    )

    // Keeps the grant of a picked folder across restarts; false when the system refuses.
    fun keep(context: Context, tree: Uri): Boolean = try {
        context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        true
    } catch (e: Exception) {
        Trace.log("DOWNLOAD", "folder grant failed ${e.javaClass.simpleName}")
        false
    }

    private fun root(tree: Uri): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    // The folder's name, or null when it is gone or no longer granted.
    fun label(context: Context, tree: Uri): String? = try {
        context.contentResolver.query(root(tree), arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        Trace.log("DOWNLOAD", "folder unreadable ${e.javaClass.simpleName}")
        null
    }

    // The names the folder holds, asked once when the card takes the folder.
    fun names(context: Context, tree: Uri): Set<String> {
        val names = HashSet<String>()
        try {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            context.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                while (c.moveToNext()) c.getString(0)?.let { names.add(it) }
            }
        } catch (e: Exception) {
            Trace.log("DOWNLOAD", "folder list failed ${e.javaClass.simpleName}")
        }
        return names
    }

    // Copies a finished file into the folder and removes it from Downloads; null, and nothing left behind, when that fails.
    // Runs off the main thread.
    fun move(context: Context, from: Uri, name: String, type: String, tree: Uri): Placed? {
        val resolver = context.contentResolver
        var made: Uri? = null
        return try {
            val doc = DocumentsContract.createDocument(resolver, root(tree), type, name) ?: return null
            made = doc
            val input = resolver.openInputStream(from) ?: throw IllegalStateException("source")
            input.use { source ->
                val output = resolver.openOutputStream(doc) ?: throw IllegalStateException("target")
                output.use { source.copyTo(it) }
            }
            val real = resolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
            try {
                resolver.delete(from, null, null)
            } catch (e: Exception) {
                Trace.log("DOWNLOAD", "folder left a copy ${e.javaClass.simpleName}")
            }
            Trace.log("DOWNLOAD", "moved to folder renamed=${real != null && real != name}")
            Placed(doc, real ?: name)
        } catch (e: Exception) {
            Trace.log("DOWNLOAD", "folder write failed ${e.javaClass.simpleName}")
            made?.let { try { DocumentsContract.deleteDocument(resolver, it) } catch (second: Exception) { /* nothing made */ } }
            null
        }
    }
}
