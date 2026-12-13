package com.clipverse.app.studio

import android.content.Context
import java.io.File

/** Saves and opens projects as JSON files inside the app. */
object ProjectStore {
    private fun folder(context: Context): File {
        val dir = File(context.filesDir, "studio/projects")
        dir.mkdirs()
        return dir
    }

    fun list(context: Context): List<String> =
        (folder(context).listFiles() ?: arrayOf<File>()).filter { it.name.endsWith(".json") }
            .sortedByDescending { it.lastModified() }.map { it.name.removeSuffix(".json") }

    fun delete(context: Context, name: String) {
        File(folder(context), "$name.json").delete()
    }

    fun save(context: Context, name: String, project: Project) {
        val file = File(folder(context), "$name.json")
        val temp = File(folder(context), "$name.tmp")
        temp.writeText(ProjectJson.encode(project))
        if (!temp.renameTo(file)) {
            temp.copyTo(file, true)
            temp.delete()
        }
    }

    /** Replaces the whole content of [target]; a damaged file changes nothing. */
    fun open(context: Context, name: String, target: Project) {
        ProjectJson.decode(File(folder(context), "$name.json").readText(), target)
    }
}
