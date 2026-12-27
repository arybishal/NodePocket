package com.bishalaryal.nodepocket

import android.content.Context
import org.json.JSONObject
import java.io.File

/** One Node.js project stored in app-private projects/<id>/. */
data class Project(
    val id: String,
    val dir: File,
    val name: String,
    val imported: Boolean
)

/** Pure import/project logic, unit-checked on the host JVM. */
object ImportLogic {
    const val MAX_FILES = 5000
    const val MAX_BYTES = 500L * 1024 * 1024

    /** Folders never copied on import (recreated by Install packages / not needed). */
    fun skipDir(name: String): Boolean = name == "node_modules" || name == ".git"

    /** Display-only capitalisation: all-lowercase names show capitalised;
     *  stored name untouched. "pagebridge" -> "Pagebridge". */
    fun displayName(name: String): String =
        if (name.isNotEmpty() && name == name.lowercase() && name.first().isLetter())
            name.replaceFirstChar { it.uppercaseChar() } else name

    /** Preview WebView may only load the local dev server. */
    fun isLocalPreviewUrl(url: String): Boolean {
        val u = url.trim().lowercase()
        return u.startsWith("http://127.0.0.1:") || u.startsWith("http://127.0.0.1/") ||
            u == "http://127.0.0.1" || u.startsWith("http://localhost:") ||
            u.startsWith("http://localhost/") || u == "http://localhost" ||
            u.startsWith("about:blank")
    }

    fun slug(name: String): String {
        val s = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        return s.ifEmpty { "project" }
    }

    /** First free id: base, base-2, base-3, ... */
    fun uniqueId(base: String, taken: Set<String>): String {
        if (base !in taken) return base
        var i = 2
        while ("$base-$i" in taken) i++
        return "$base-$i"
    }

    /** First free display name: Name, Name (2), Name (3), ... */
    fun uniqueName(base: String, taken: Set<String>): String {
        if (base !in taken) return base
        var i = 2
        while ("$base ($i)" in taken) i++
        return "$base ($i)"
    }

    /**
     * Where the project root is inside an imported folder:
     * "" = root has package.json; a child name = exactly one child folder has
     * package.json; null = no usable root.
     */
    fun detectRoot(rootHasPackageJson: Boolean, childDirsWithPackageJson: List<String>): String? =
        when {
            rootHasPackageJson -> ""
            childDirsWithPackageJson.size == 1 -> childDirsWithPackageJson[0]
            else -> null
        }

    /** Start command from package.json facts, in preference order. */
    fun startCommand(
        scriptsStart: String?, scriptsDev: String?, main: String?,
        existingFiles: Set<String>
    ): String? = when {
        !scriptsStart.isNullOrBlank() -> "npm start"
        !scriptsDev.isNullOrBlank() -> "npm run dev"
        !main.isNullOrBlank() && !main.contains("..") && main in existingFiles ->
            "node ${shellQuote(main)}"
        "server.js" in existingFiles -> "node server.js"
        "index.js" in existingFiles -> "node index.js"
        "app.js" in existingFiles -> "node app.js"
        else -> null
    }

    fun shellQuote(s: String): String =
        if (s.matches(Regex("[A-Za-z0-9_./-]+"))) s else "'" + s.replace("'", "'\\''") + "'"

    /** True when a file name should be treated as secrets and masked. */
    fun isEnvFile(name: String): Boolean =
        name == ".env" || name.startsWith(".env.")
}

/** Project registry: folders under projects/, display metadata in state/. */
object ProjectStore {
    fun projectsRoot(ctx: Context): File = File(ctx.filesDir, "projects").apply { mkdirs() }
    private fun metaDir(ctx: Context): File =
        File(Runtime.stateDir(ctx), "project-meta").apply { mkdirs() }
    private fun metaFile(ctx: Context, id: String) = File(metaDir(ctx), "$id.txt")

    fun list(ctx: Context): List<Project> = try {
        val root = projectsRoot(ctx)
        (root.listFiles() ?: emptyArray())
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .mapNotNull { dir -> try { load(ctx, dir) } catch (e: Exception) { null } }
            .sortedBy { it.name.lowercase() }
    } catch (e: Exception) { emptyList() } // launch audit: never crash listing projects

    private fun load(ctx: Context, dir: File): Project {
        var name: String? = null
        var imported = false
        val meta = metaFile(ctx, dir.name)
        if (meta.exists()) {
            try { meta.readLines() } catch (e: Exception) { emptyList() }.forEach { line ->
                when {
                    line.startsWith("name=") -> name = line.removePrefix("name=")
                    line == "imported=1" -> imported = true
                }
            }
        }
        // v0.1.0 migration: the single Express project has no metadata yet.
        if (name == null) {
            name = if (dir.name == "express-website") "Express website"
            else packageName(dir) ?: dir.name
        }
        return Project(dir.name, dir, name!!, imported)
    }

    fun saveMeta(ctx: Context, p: Project) {
        metaFile(ctx, p.id).writeText(
            "name=${p.name}\n" + if (p.imported) "imported=1\n" else ""
        )
    }

    fun trustShown(ctx: Context, id: String): Boolean =
        File(metaDir(ctx), "$id.trust").exists()

    fun markTrustShown(ctx: Context, id: String) {
        File(metaDir(ctx), "$id.trust").writeText("1")
    }

    fun delete(ctx: Context, p: Project) {
        Runtime.deleteTreeNoFollow(p.dir)
        metaFile(ctx, p.id).delete()
        File(metaDir(ctx), "${p.id}.trust").delete()
    }

    /** Parsed package.json, or null when missing/invalid. */
    fun packageJson(dir: File): JSONObject? = try {
        val f = File(dir, "package.json")
        if (!f.exists()) null else JSONObject(f.readText())
    } catch (e: Exception) { null }

    fun packageJsonValid(dir: File): Boolean = packageJson(dir) != null

    private fun packageName(dir: File): String? =
        packageJson(dir)?.optString("name")?.takeIf { it.isNotBlank() }

    /** Installed = no dependencies to install, or node_modules has content. */
    fun packagesInstalled(dir: File): Boolean {
        val pkg = packageJson(dir) ?: return false
        val deps = pkg.optJSONObject("dependencies")
        val devDeps = pkg.optJSONObject("devDependencies")
        val hasDeps = (deps != null && deps.length() > 0) ||
            (devDeps != null && devDeps.length() > 0)
        if (!hasDeps) return true
        val nm = File(dir, "node_modules")
        return nm.isDirectory && (nm.list()?.isNotEmpty() == true)
    }

    fun startCommand(dir: File): String? {
        val pkg = packageJson(dir)
        val scripts = pkg?.optJSONObject("scripts")
        val existing = (dir.list() ?: emptyArray()).toSet()
        return ImportLogic.startCommand(
            scripts?.optString("start")?.takeIf { it.isNotBlank() },
            scripts?.optString("dev")?.takeIf { it.isNotBlank() },
            pkg?.optString("main")?.takeIf { it.isNotBlank() },
            existing
        )
    }
}
