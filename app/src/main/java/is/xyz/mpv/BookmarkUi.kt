package `is`.xyz.mpv

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout

object BookmarkUi {

    fun buildTopGrid(
        context: Context,
        onPlay: (String) -> Unit,
        onChanged: () -> Unit
    ): GridLayout {
        val grid = GridLayout(context).apply {
            columnCount = 2
            rowCount = 2
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            val pad = (8 * context.resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }

        val all = BookmarkStore.load(context)
        val pinned = all.filter { it.pinned }.take(3)

        fun cellParams(): GridLayout.LayoutParams {
            val margin = (6 * context.resources.displayMetrics.density).toInt()
            return GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED, 1f),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            ).apply {
                width = 0
                height = (64 * context.resources.displayMetrics.density).toInt()
                setMargins(margin, margin, margin, margin)
            }
        }

        for (i in 0 until 3) {
            val btn = Button(context).apply { layoutParams = cellParams() }
            if (i < pinned.size) {
                val bm = pinned[i]
                btn.text = bm.name
                btn.setOnClickListener { onPlay(bm.uri) }
                btn.setOnLongClickListener {
                    showManageDialog(context, onPlay, onChanged)
                    true
                }
            } else {
                btn.text = "+ Add"
                btn.setOnClickListener { showAddDialog(context, defaultPinned = true, onSaved = onChanged) }
            }
            grid.addView(btn)
        }

        val moreBtn = Button(context).apply {
            layoutParams = cellParams()
            text = "More Bookmarks"
            setOnClickListener { showManageDialog(context, onPlay, onChanged) }
        }
        grid.addView(moreBtn)

        return grid
    }

    fun showAddDialog(
        context: Context,
        prefillUri: String = "",
        defaultPinned: Boolean = true,
        onSaved: () -> Unit
    ) {
        val density = context.resources.displayMetrics.density
        val pad = (16 * density).toInt()

        val nameInput = EditText(context).apply {
            hint = "Name (e.g. C4 Camera)"
            inputType = InputType.TYPE_CLASS_TEXT
        }
        val uriInput = EditText(context).apply {
            hint = "URI (e.g. rtsp://...)"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setText(prefillUri)
        }
        val pinBox = CheckBox(context).apply {
            text = "Pin to top 3"
            isChecked = defaultPinned
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(nameInput)
            addView(uriInput)
            addView(pinBox)
        }

        AlertDialog.Builder(context)
            .setTitle("Save Bookmark")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val name = nameInput.text.toString().trim()
                val uri = uriInput.text.toString().trim()
                if (name.isNotEmpty() && uri.isNotEmpty()) {
                    val list = BookmarkStore.load(context)
                    list.add(StreamBookmark(name = name, uri = uri, pinned = pinBox.isChecked))
                    BookmarkStore.save(context, list)
                    onSaved()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun showManageDialog(
        context: Context,
        onPlay: (String) -> Unit,
        onChanged: () -> Unit
    ) {
        val list = BookmarkStore.load(context)
        val labels = list.map { "${if (it.pinned) "[PIN] " else ""}${it.name} — ${it.uri}" }.toTypedArray()

        AlertDialog.Builder(context)
            .setTitle("Bookmarks")
            .setItems(labels) { _, which ->
                val item = list[which]
                AlertDialog.Builder(context)
                    .setTitle(item.name)
                    .setItems(arrayOf("Play", if (item.pinned) "Unpin" else "Pin to Top 3", "Delete")) { _, action ->
                        when (action) {
                            0 -> onPlay(item.uri)
                            1 -> {
                                BookmarkStore.togglePin(context, item.id)
                                onChanged()
                            }
                            2 -> {
                                BookmarkStore.delete(context, item.id)
                                onChanged()
                            }
                        }
                    }
                    .show()
            }
            .setPositiveButton("Add New") { _, _ ->
                showAddDialog(context, defaultPinned = list.count { it.pinned } < 3, onSaved = onChanged)
            }
            .setNegativeButton("Close", null)
            .show()
    }
}