package org.pbdrop.android.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** [BookRepository] backed by SharedPreferences (a JSON array of roots). */
class SharedPrefsBookRepository(context: Context) : BookRepository {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun roots(): List<SharedRoot> {
        val array = JSONArray(currentJson())
        return (0 until array.length()).map { i ->
            val item = array.getJSONObject(i)
            SharedRoot(
                uri = item.getString("uri"),
                kind = RootKind.valueOf(item.getString("kind")),
                name = item.getString("name"),
            )
        }
    }

    override fun add(root: SharedRoot) {
        val array = JSONArray(currentJson())
        array.put(
            JSONObject().apply {
                put("uri", root.uri)
                put("kind", root.kind.name)
                put("name", root.name)
            }
        )
        save(array.toString())
    }

    override fun removeAt(index: Int) {
        val array = JSONArray(currentJson())
        if (index !in 0 until array.length()) return
        val remaining = JSONArray()
        for (i in 0 until array.length()) {
            if (i != index) remaining.put(array.get(i))
        }
        save(remaining.toString())
    }

    private fun currentJson(): String = prefs.getString(KEY_ROOTS, "[]") ?: "[]"

    private fun save(json: String) {
        prefs.edit().putString(KEY_ROOTS, json).apply()
    }

    private companion object {
        const val PREFS_NAME = "pbdrop"
        const val KEY_ROOTS = "roots"
    }
}