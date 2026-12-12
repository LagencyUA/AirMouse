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

    @Synchronized
    fun getExportJson(): String {
        return gson.toJson(allLayouts)
    }

    @Synchronized
    fun importFromJson(json: String): Boolean {
        return try {
            val imported: List<LayoutData>? = gson.fromJson(json, listType)
            if (imported != null && imported.isNotEmpty()) {
                allLayouts = sanitize(imported)
                saveToStorage()
                true
            } else false
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    @Synchronized
    fun restoreDefaults() {
        allLayouts.clear()
        createDefaultLayouts()
    }

    fun createDefaultLayouts() {
        if (allLayouts.any { it.name == "Mouse" }) return
        
        val mouseLayout = LayoutData(
            name = "Mouse",
            gridWidth = 12,
            gridHeight = 20,
            controls = mutableListOf(
                ControlElement(
                    id = "mouse_pad",
                    name = "Mouse Pad",
                    x = 0, y = 0, width = 12, height = 16,
                    type = ControlType.MOUSE_PAD
                ),
                ControlElement(
                    id = "btn_mouse_x1",
                    name = "X1",
                    x = 0, y = 16, width = 2, height = 2,
                    type = ControlType.BUTTON,
                    action = "mouse_button",
                    payload = gson.toJson(MousePayload(Button = "x1"))
                ),
                ControlElement(
                    id = "btn_mouse_x2",
                    name = "X2",
                    x = 0, y = 18, width = 2, height = 2,
                    type = ControlType.BUTTON,
                    action = "mouse_button",
                    payload = gson.toJson(MousePayload(Button = "x2"))
                ),
                ControlElement(
                    id = "btn_lmb",
                    name = "LMB",
                    x = 2, y = 16, width = 4, height = 4,
                    type = ControlType.BUTTON,
                    action = "mouse_button",
                    payload = gson.toJson(MousePayload(Button = "left"))
                ),
                ControlElement(
                    id = "btn_mmb",
                    name = "MMB",
                    x = 6, y = 16, width = 2, height = 4,
                    type = ControlType.BUTTON,
                    action = "mouse_button",
                    payload = gson.toJson(MousePayload(Button = "middle"))
                ),
                ControlElement(
                    id = "btn_rmb",
                    name = "RMB",
                    x = 8, y = 16, width = 4, height = 4,
                    type = ControlType.BUTTON,
                    action = "mouse_button",
                    payload = gson.toJson(MousePayload(Button = "right"))
                )
            )
        )
        allLayouts.add(mouseLayout)
        saveToStorage()
    }
}
