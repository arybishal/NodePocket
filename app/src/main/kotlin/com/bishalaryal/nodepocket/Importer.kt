package com.bishalaryal.nodepocket

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.FileOutputStream

/**
 * Folder import via Android's folder picker (SAF). The chosen folder is
 * COPIED into app-private projects/<id>/ so PRoot can bind-mount it;
 * the original folder on the phone is never modified. node_modules/ and
 * .git/ are skipped. Imported code is never auto-run.
 */
object Importer {

    class Cancelled : Exception("cancelled")

    data class Result(
        val project: Project,
        val fileCount: Int,
        val skippedNodeModules: Boolean
    )

    private data class Entry(
        val docId: String, val name: String, val mime: String, val size: Long
    ) {
        val isDir: Boolean get() = mime == DocumentsContract.Document.MIME_TYPE_DIR
    }

    private fun children(ctx: Context, treeUri: Uri, parentDocId: String): List<Entry> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        val out = ArrayList<Entry>()
        ctx.contentResolver.query(uri, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                out += Entry(
                    docId = c.getString(0) ?: continue,
                    name = c.getString(1) ?: continue,
                    mime = c.getString(2) ?: "",
                    size = if (c.isNull(3)) -1 else c.getLong(3)
                )
            }
        }
        return out
    }

    private fun rootName(ctx: Context, treeUri: Uri, rootDocId: String): String {
        val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
        ctx.contentResolver.query(
            uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null
        )?.use { c -> if (c.moveToFirst()) return c.getString(0) ?: "Imported project" }
        return "Imported project"
    }

    /**
     * Copy [treeUri] into a new project. Throws PlainError with a plain
     * message on any refusal; a failed/cancelled import leaves nothing behind.
     */
    fun importFolder(
        ctx: Context, treeUri: Uri,
        isCancelled: () -> Boolean,
        onProgress: (files: Int, bytes: Long) -> Unit
    ): Result {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val folderName = rootName(ctx, treeUri, rootDocId)
        val projectsRoot = ProjectStore.projectsRoot(ctx)
        val tmp = File(projectsRoot, ".import-tmp-${System.currentTimeMillis()}")
        tmp.mkdirs()
        var fileCount = 0
        var totalBytes = 0L
        var skippedNodeModules = false
        try {
            fun copyTree(docId: String, destDir: File) {
                for (entry in children(ctx, treeUri, docId)) {
                    if (isCancelled()) throw Cancelled()
                    // Never let a crafted name escape the project folder.
                    val safeName = entry.name.replace("/", "_").replace("\\", "_")
                    if (safeName.isBlank() || safeName == "." || safeName == "..") continue
                    if (entry.isDir) {
                        if (ImportLogic.skipDir(safeName)) {
                            if (safeName == "node_modules") skippedNodeModules = true
                            continue
                        }
                        val sub = File(destDir, safeName).apply { mkdirs() }
                        copyTree(entry.docId, sub)
                    } else {
                        fileCount++
                        if (fileCount > ImportLogic.MAX_FILES) throw PlainError(
                            "Folder is too big",
                            "This folder has more than ${ImportLogic.MAX_FILES} files. " +
                                "Import a smaller project folder (without node_modules).",
                            null
                        )
                        if (entry.size > 0) {
                            totalBytes += entry.size
                            if (totalBytes > ImportLogic.MAX_BYTES) throw PlainError(
                                "Folder is too big",
                                "This folder is bigger than 500 MB. Import a smaller " +
                                    "project folder (without node_modules).",
                                null
                            )
                        }
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(
                            treeUri, entry.docId
                        )
                        val input = ctx.contentResolver.openInputStream(docUri)
                            ?: throw PlainError(
                                "Could not read a file",
                                "Android would not let NodePocket read '${entry.name}'. " +
                                    "Try picking the folder again.",
                                null
                            )
                        input.use { ins ->
                            FileOutputStream(File(destDir, safeName)).use { out ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    if (isCancelled()) throw Cancelled()
                                    val r = ins.read(buf)
                                    if (r < 0) break
                                    totalBytes += if (entry.size > 0) 0 else r
                                    if (totalBytes > ImportLogic.MAX_BYTES) throw PlainError(
                                        "Folder is too big",
                                        "This folder is bigger than 500 MB. Import a " +
                                            "smaller project folder (without node_modules).",
                                        null
                                    )
                                    out.write(buf, 0, r)
                                }
                            }
                        }
                        if (fileCount % 20 == 0) onProgress(fileCount, totalBytes)
                    }
                }
            }
            copyTree(rootDocId, tmp)
            onProgress(fileCount, totalBytes)

            // Find the real project root inside what was copied.
            val childDirsWithPkg = (tmp.listFiles() ?: emptyArray())
                .filter { it.isDirectory && File(it, "package.json").exists() }
                .map { it.name }
            val rootRel = ImportLogic.detectRoot(
                File(tmp, "package.json").exists(), childDirsWithPkg
            ) ?: throw PlainError(
                "No package.json found",
                "NodePocket could not find a package.json in '$folderName' or in one " +
                    "folder inside it. Is this a Node.js project folder?",
                null
            )
            val sourceDir = if (rootRel.isEmpty()) tmp else File(tmp, rootRel)

            val existing = ProjectStore.list(ctx)
            val baseName = if (rootRel.isEmpty()) folderName else rootRel
            val displayName = ImportLogic.uniqueName(baseName, existing.map { it.name }.toSet())
            val id = ImportLogic.uniqueId(
                ImportLogic.slug(baseName), existing.map { it.id }.toSet()
            )
            val dest = File(projectsRoot, id)
            if (sourceDir == tmp) {
                if (!tmp.renameTo(dest)) throw PlainError(
                    "Import failed", "Could not finish copying the project. Try again.", null
                )
            } else {
                if (!sourceDir.renameTo(dest)) throw PlainError(
                    "Import failed", "Could not finish copying the project. Try again.", null
                )
                Runtime.deleteTreeNoFollow(tmp)
            }
            val project = Project(id, dest, displayName, imported = true)
            ProjectStore.saveMeta(ctx, project)
            LogStore.add(
                "Imported project '${project.name}' ($fileCount files" +
                    (if (skippedNodeModules) ", node_modules skipped" else "") + ")"
            )
            return Result(project, fileCount, skippedNodeModules)
        } catch (e: Cancelled) {
            Runtime.deleteTreeNoFollow(tmp)
            throw PlainError("Import cancelled", "Nothing was imported.", null)
        } catch (e: PlainError) {
            Runtime.deleteTreeNoFollow(tmp)
            throw e
        } catch (e: Exception) {
            Runtime.deleteTreeNoFollow(tmp)
            throw PlainError(
                "Import failed",
                e.message ?: "Android could not read that folder. Try picking it again.",
                null
            )
        }
    }
}
