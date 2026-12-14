package com.lagency.airmouse.data

import android.content.Context
import com.google.gson.reflect.TypeToken
import com.lagency.airmouse.models.ControlElement
import com.lagency.airmouse.models.ControlType
import com.lagency.airmouse.models.KeyPayload
import com.lagency.airmouse.models.LayoutData
import com.lagency.airmouse.models.MousePayload
import com.lagency.airmouse.util.Json
import java.io.File

class LayoutManager private constructor(context: Context) {
    private val gson = Json.gson
    private val storageFile = File(context.applicationContext.filesDir, "layouts_v2.json")
    private var allLayouts: MutableList<LayoutData> = mutableListOf()
    private val listType = object : TypeToken<List<LayoutData>>() {}.type

    companion object {
        @Volatile
        private var instance: LayoutManager? = null

        fun getInstance(context: Context): LayoutManager {
            return instance ?: synchronized(this) {
                instance ?: LayoutManager(context).also { instance = it }
            }
        }
    }

    init {
        loadFromStorage()
        if (allLayouts.isEmpty()) {
            createDefaultLayouts()
        }
    }

    private fun loadFromStorage() {
        if (!storageFile.exists()) return
        try {
            val loaded: List<LayoutData>? = gson.fromJson(storageFile.readText(), listType)
            if (loaded != null) allLayouts = sanitize(loaded)
        } catch (e: Exception) {
            e.printStackTrace()
            // Do not silently overwrite a file we could not read: keep a copy next to it.
            try { storageFile.copyTo(File(storageFile.parentFile, "layouts_v2.corrupt.json"), overwrite = true) } catch (_: Exception) {}
        }
    }

    /** Write to a temp file and rename, so a crash while saving cannot leave a half written layouts file. */
    private fun saveToStorage() {
        try {
            val tmp = File(storageFile.parentFile, "layouts_v2.json.tmp")
            tmp.writeText(gson.toJson(allLayouts))
            if (!tmp.renameTo(storageFile)) {
                storageFile.writeText(tmp.readText())
                tmp.delete()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /** Imported / old files may contain impossible grid sizes or controls outside the grid. */
    private fun sanitize(list: List<LayoutData>): MutableList<LayoutData> {
        list.forEach { it.resizeGrid(it.gridWidth, it.gridHeight) }
        return list.toMutableList()
    }

    @Synchronized
    fun saveLayout(layout: LayoutData) {
        // Save a deep copy so the UI doesn't keep modifying the instance stored in the list
        val json = gson.toJson(layout)
        val copy = gson.fromJson(json, LayoutData::class.java)
        
        val index = allLayouts.indexOfFirst { it.name == copy.name }
        if (index != -1) {
            allLayouts[index] = copy
        } else {
            allLayouts.add(copy)
        }
        saveToStorage()
    }

    @Synchronized
    fun loadLayout(name: String): LayoutData? {
        val original = allLayouts.find { it.name == name } ?: return null
        // Return a deep copy so editing doesn't affect the master list until saved
        val json = gson.toJson(original)
        return gson.fromJson(json, LayoutData::class.java)
    }

    @Synchronized
    fun deleteLayout(name: String) {
        allLayouts.removeAll { it.name == name }
        saveToStorage()
    }

    @Synchronized
    fun renameLayout(oldName: String, newName: String): Boolean {
        if (allLayouts.any { it.name == newName }) return false
        val index = allLayouts.indexOfFirst { it.name == oldName }
        if (index != -1) {
            val oldLayout = allLayouts[index]
            allLayouts[index] = oldLayout.copy(name = newName)
            saveToStorage()
            return true
        }
        return false
    }

    /** Layout names in the user's order (creation order; the swipe gesture follows the same order). */
    @Synchronized
    fun getAllLayoutNames(): List<String> = allLayouts.map { it.name }

    fun hasLayout(name: String): Boolean = allLayouts.any { it.name == name }

    /** JSON for the given layouts (null = all of them), in the user's order. */
    @Synchronized
    fun getExportJson(names: Collection<String>? = null): String {
        val selected = if (names == null) allLayouts else allLayouts.filter { it.name in names }
        return gson.toJson(selected)
    }

    /**
     * Reads an exported file. Returns the usable layouts (valid grid, unique non-blank names, first one wins)
     * or null when the file is not a layout export at all. Nothing is stored.
     */
    fun parseImport(json: String): List<LayoutData>? {
        return try {
            val parsed: List<LayoutData> = gson.fromJson(json, listType) ?: return null
            val seen = HashSet<String>()
            val result = parsed
                .filter { it.name.isNotBlank() && seen.add(it.name) }
                .map { it.also { l -> l.resizeGrid(l.gridWidth, l.gridHeight) } }
            result.ifEmpty { null }
        } catch (e: Exception) {
            null
        }
    }

    enum class ImportAction { ADD, OVERWRITE, SKIP }

    /**
     * Applies an import plan. The layout name is the key, so there is never more than one layout per name.
     *  - [replaceAll]: all current layouts are removed first, every non-skipped layout is added
     *  - otherwise ADD appends (ignored if the name exists), OVERWRITE replaces the layout of that name in place
     * @return (added, overwritten)
     */
    @Synchronized
    fun applyImport(plan: List<Pair<LayoutData, ImportAction>>, replaceAll: Boolean): Pair<Int, Int> {
        var added = 0
        var overwritten = 0
        if (replaceAll) allLayouts.clear()

        plan.forEach { (layout, action) ->
            val index = allLayouts.indexOfFirst { it.name == layout.name }
            when (action) {
                ImportAction.SKIP -> {}
                ImportAction.ADD -> if (index < 0) { allLayouts.add(layout); added++ }
                ImportAction.OVERWRITE -> if (index >= 0) { allLayouts[index] = layout; overwritten++ } else { allLayouts.add(layout); added++ }
            }
        }
        saveToStorage()
        return added to overwritten
    }

    @Synchronized
    fun restoreDefaults() {
        allLayouts.clear()
        createDefaultLayouts()
    }

    /** Adds the default layouts that are missing (by name). Existing layouts are never touched. */
    @Synchronized
    fun createDefaultLayouts() {
        var added = false
        DefaultLayouts.all().forEach { default ->
            if (allLayouts.none { it.name == default.name }) {
                allLayouts.add(default)
                added = true
            }
        }
        if (added) saveToStorage()
    }

}
