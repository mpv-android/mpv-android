package `is`.xyz.mpv

import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class StreamBookmark(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val uri: String,
    val pinned: Boolean = true
)

object BookmarkStore {
    private const val PREFS = "mpv_bookmarks"
    private const val KEY = "items"

    fun load(context: Context): MutableList<StreamBookmark> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "[]") ?: "[]"
        val arr = JSONArray(raw)
        return MutableList(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            StreamBookmark(
                id = o.getString("id"),
                name = o.getString("name"),
                uri = o.getString("uri"),
                pinned = o.optBoolean("pinned", true)
            )
        }
    }

    fun save(context: Context, list: List<StreamBookmark>) {
        val arr = JSONArray()
        list.forEach { b ->
            arr.put(JSONObject().apply {
                put("id", b.id)
                put("name", b.name)
                put("uri", b.uri)
                put("pinned", b.pinned)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).apply()
    }

    fun togglePin(context: Context, id: String): MutableList<StreamBookmark> {
        val list = load(context)
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0) {
            list[idx] = list[idx].copy(pinned = !list[idx].pinned)
            save(context, list)
        }
        return list
    }

    fun delete(context: Context, id: String): MutableList<StreamBookmark> {
        val list = load(context)
        list.removeAll { it.id == id }
        save(context, list)
        return list
    }

    fun launch(context: Context, uriString: String) {
        val intent = Intent(context, MPVActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(uriString.trim())
        }
        context.startActivity(intent)
    }
}
