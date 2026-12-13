package com.mhmdeve.fileserver

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.concurrent.Executors

class BrowseActivity : AppCompatActivity() {

    private lateinit var base: String
    private lateinit var password: String
    private lateinit var serverName: String

    private var currentPath: String = ""
    private var allFiles: List<RemoteFile> = emptyList()
    private var shownFiles: List<RemoteFile> = emptyList()

    private lateinit var pathLabel: TextView
    private lateinit var statusLabel: TextView
    private lateinit var listView: ListView
    private lateinit var adapter: FileAdapter
    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        base = intent.getStringExtra(EXTRA_BASE) ?: ""
        password = intent.getStringExtra(EXTRA_PASSWORD) ?: ""
        serverName = intent.getStringExtra(EXTRA_NAME) ?: "Files"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
            setPadding(Ui.dp(this@BrowseActivity, 16), Ui.dp(this@BrowseActivity, 20),
                Ui.dp(this@BrowseActivity, 16), Ui.dp(this@BrowseActivity, 12))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "←"
            textSize = 24f
            setTextColor(Ui.TEXT)
            setPadding(0, 0, Ui.dp(this@BrowseActivity, 14), 0)
            setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        })
        header.addView(Ui.title(this, "📡 $serverName", 22f).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(TextView(this).apply {
            text = "🪞"
            textSize = 20f
            setPadding(Ui.dp(this@BrowseActivity, 10), Ui.dp(this@BrowseActivity, 6),
                Ui.dp(this@BrowseActivity, 4), Ui.dp(this@BrowseActivity, 6))
            setOnClickListener {
                startActivity(
                    Intent(this@BrowseActivity, MirrorActivity::class.java)
                        .putExtra(MirrorActivity.EXTRA_BASE, base)
                        .putExtra(MirrorActivity.EXTRA_PASSWORD, password)
                        .putExtra(MirrorActivity.EXTRA_NAME, serverName)
                )
            }
        })
        header.addView(TextView(this).apply {
            text = "🔄"
            textSize = 20f
            setPadding(Ui.dp(this@BrowseActivity, 10), Ui.dp(this@BrowseActivity, 6),
                Ui.dp(this@BrowseActivity, 4), Ui.dp(this@BrowseActivity, 6))
            setOnClickListener { load(currentPath) }
        })
        root.addView(header)

        pathLabel = TextView(this).apply {
            textSize = 14f
            setTextColor(Ui.MUTED)
            setPadding(0, Ui.dp(this@BrowseActivity, 4), 0, Ui.dp(this@BrowseActivity, 10))
        }
        root.addView(pathLabel)

        val search = Ui.input(this, "🔍 Filter this folder…")
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = applyFilter(s?.toString() ?: "")
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        root.addView(search)

        statusLabel = Ui.status(this, "Loading…")
        root.addView(statusLabel)

        adapter = FileAdapter()
        listView = ListView(this).apply {
            adapter = this@BrowseActivity.adapter
            divider = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            dividerHeight = Ui.dp(this@BrowseActivity, 8)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { topMargin = Ui.dp(this@BrowseActivity, 10) }
            setOnItemClickListener { _, _, position, _ ->
                shownFiles.getOrNull(position)?.let { open(it) }
            }
            setOnItemLongClickListener { _, _, position, _ ->
                val file = shownFiles.getOrNull(position)
                if (file != null && !file.isDir) {
                    showFileOptions(file)
                    true
                } else {
                    false
                }
            }
        }
        root.addView(listView)

        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentPath.isNotEmpty()) {
                    load(currentPath.substringBeforeLast('/', ""))
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        load("")
    }

    private fun load(path: String) {
        currentPath = path
        pathLabel.text = if (path.isEmpty()) "Home" else "Home / ${path.replace("/", " / ")}"
        statusLabel.text = "Loading…"
        executor.execute {
            try {
                val files = ApiClient.list(base, password, path)
                runOnUiThread {
                    allFiles = files
                    applyFilter("")
                    statusLabel.text = when {
                        files.isEmpty() -> "This folder is empty."
                        else -> "${files.count { it.isDir }} folders · ${files.count { !it.isDir }} files" +
                            "  —  tap a video to play, ⬇ to download"
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusLabel.text = "Could not load this folder: ${e.message}"
                }
            }
        }
    }

    private fun applyFilter(query: String) {
        shownFiles = if (query.isBlank()) {
            allFiles
        } else {
            allFiles.filter { it.name.contains(query, ignoreCase = true) }
        }
        adapter.notifyDataSetChanged()
    }

    private fun open(file: RemoteFile) {
        when {
            file.isDir -> load(file.path)
            Util.isVideo(file.name) || Util.isAudio(file.name) -> play(file)
            else -> showFileOptions(file)
        }
    }

    private fun play(file: RemoteFile) {
        startActivity(
            Intent(this, PlayerActivity::class.java)
                .putExtra(PlayerActivity.EXTRA_URL, ApiClient.fileUrl(base, file.path))
                .putExtra(PlayerActivity.EXTRA_BASE, base)
                .putExtra(PlayerActivity.EXTRA_PATH, file.path)
                .putExtra(PlayerActivity.EXTRA_PASSWORD, password)
                .putExtra(PlayerActivity.EXTRA_TITLE, file.name)
                .putExtra(PlayerActivity.EXTRA_SIZE, file.size)
        )
    }

    private fun showFileOptions(file: RemoteFile) {
        val options = mutableListOf<String>()
        if (Util.isVideo(file.name) || Util.isAudio(file.name)) options.add("▶ Play")
        options.add("⬇ Download (${Util.formatSize(file.size)})")
        AlertDialog.Builder(this)
            .setTitle(file.name)
            .setItems(options.toTypedArray()) { _, which ->
                val choice = options[which]
                if (choice.startsWith("▶")) play(file)
                else ApiClient.download(this, base, password, file)
            }
            .show()
    }

    private inner class FileAdapter : BaseAdapter() {
        override fun getCount(): Int = shownFiles.size
        override fun getItem(position: Int): RemoteFile = shownFiles[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val file = shownFiles[position]
            val row = LinearLayout(this@BrowseActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(
                        android.graphics.Color.parseColor("#2238BDF8")
                    ),
                    Ui.rounded(Ui.CARD, 16, this@BrowseActivity),
                    Ui.rounded(Ui.CARD, 16, this@BrowseActivity)
                )
                setPadding(
                    Ui.dp(this@BrowseActivity, 14), Ui.dp(this@BrowseActivity, 12),
                    Ui.dp(this@BrowseActivity, 8), Ui.dp(this@BrowseActivity, 12)
                )
                layoutParams = android.widget.AbsListView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            row.addView(TextView(this@BrowseActivity).apply {
                text = Util.iconFor(file)
                textSize = 26f
                setPadding(0, 0, Ui.dp(this@BrowseActivity, 12), 0)
            })
            val texts = LinearLayout(this@BrowseActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            texts.addView(TextView(this@BrowseActivity).apply {
                text = file.name
                textSize = 16f
                setTextColor(Ui.TEXT)
                maxLines = 2
            })
            texts.addView(TextView(this@BrowseActivity).apply {
                text = if (file.isDir) "Folder" else Util.formatSize(file.size) +
                    if (Util.isVideo(file.name)) " · tap to play" else ""
                textSize = 13f
                setTextColor(Ui.MUTED)
            })
            row.addView(texts)
            if (!file.isDir) {
                row.addView(TextView(this@BrowseActivity).apply {
                    text = "⬇"
                    textSize = 22f
                    setTextColor(Ui.ACCENT)
                    setPadding(
                        Ui.dp(this@BrowseActivity, 12), Ui.dp(this@BrowseActivity, 8),
                        Ui.dp(this@BrowseActivity, 12), Ui.dp(this@BrowseActivity, 8)
                    )
                    setOnClickListener {
                        ApiClient.download(this@BrowseActivity, base, password, file)
                    }
                })
            } else {
                row.addView(TextView(this@BrowseActivity).apply {
                    text = "›"
                    textSize = 24f
                    setTextColor(Ui.MUTED)
                    setPadding(Ui.dp(this@BrowseActivity, 12), 0, Ui.dp(this@BrowseActivity, 12), 0)
                })
            }
            return row
        }
    }

    companion object {
        const val EXTRA_BASE = "base"
        const val EXTRA_PASSWORD = "password"
        const val EXTRA_NAME = "name"
    }
}
