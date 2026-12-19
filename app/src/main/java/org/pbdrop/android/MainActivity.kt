package org.pbdrop.android

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.pbdrop.android.data.DocumentAccess
import org.pbdrop.android.data.RootKind
import org.pbdrop.android.data.SharedPrefsBookRepository
import org.pbdrop.android.data.SharedRoot
import org.pbdrop.android.net.LocalAddresses
import org.pbdrop.android.server.BookServerService
import org.pbdrop.android.util.Formats

/** Single screen: manage shared roots and control the book server. */
class MainActivity : AppCompatActivity() {

    private lateinit var repository: SharedPrefsBookRepository
    private lateinit var tvStatus: TextView
    private lateinit var etPort: EditText
    private lateinit var btnToggle: Button
    private lateinit var vaAddresses: LinearLayout
    private lateinit var vaRoots: LinearLayout
    private lateinit var tvRootsEmpty: TextView

    private val pickFiles =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val clip = result.data?.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) addFileRoot(clip.getItemAt(i).uri)
            } else {
                result.data?.data?.let { addFileRoot(it) }
            }
        }

    private val pickFolder =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                result.data?.data?.let { addTreeRoot(it) }
            }
        }

    private val requestNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        repository = SharedPrefsBookRepository(this)

        tvStatus = findViewById(R.id.tvStatus)
        etPort = findViewById(R.id.etPort)
        btnToggle = findViewById(R.id.btnToggle)
        vaAddresses = findViewById(R.id.vaAddresses)
        vaRoots = findViewById(R.id.vaRoots)
        tvRootsEmpty = findViewById(R.id.tvRootsEmpty)

        etPort.setText(BookServerService.DEFAULT_PORT.toString())
        btnToggle.setOnClickListener { toggleServer() }

        findViewById<Button>(R.id.btnAddFiles).setOnClickListener {
            pickFiles.launch(
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    )
                }
            )
        }

        findViewById<Button>(R.id.btnAddFolder).setOnClickListener {
            pickFolder.launch(
                Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    )
                }
            )
        }

        findViewById<Button>(R.id.btnNetwork).setOnClickListener {
            startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun toggleServer() {
        if (BookServerService.running) {
            stopService(Intent(this, BookServerService::class.java))
            refresh()
            return
        }
        val port = etPort.text.toString().toIntOrNull()
        if (port == null || port !in 1..65535) {
            toast(getString(R.string.error_invalid_port))
            return
        }
        val intent = Intent(this, BookServerService::class.java)
            .putExtra(BookServerService.EXTRA_PORT, port)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        // Give the service a moment to bind the port before refreshing state.
        vaAddresses.postDelayed({ refresh() }, 400)
    }

    private fun addFileRoot(uri: Uri) {
        persistReadPermission(uri)
        val (name, _) = DocumentAccess.fileMeta(contentResolver, uri)
        repository.add(SharedRoot(uri.toString(), RootKind.FILE, name))
        refresh()
    }

    private fun addTreeRoot(uri: Uri) {
        persistReadPermission(uri)
        val name = DocumentAccess.treeName(contentResolver, uri)
        repository.add(SharedRoot(uri.toString(), RootKind.TREE, name))
        refresh()
    }

    private fun persistReadPermission(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (e: SecurityException) {
            // The provider refused persistent access; serving still works until reboot.
        }
    }

    private fun refresh() {
        refreshStatus()
        refreshAddresses()
        refreshRoots()
    }

    private fun refreshStatus() {
        val running = BookServerService.running
        tvStatus.text = if (running) {
            getString(R.string.status_running, BookServerService.currentPort)
        } else {
            getString(R.string.status_stopped)
        }
        btnToggle.setText(if (running) R.string.stop_server else R.string.start_server)
        etPort.isEnabled = !running
    }

    private fun refreshAddresses() {
        vaAddresses.removeAllViews()
        val port = if (BookServerService.running) {
            BookServerService.currentPort
        } else {
            etPort.text.toString().toIntOrNull() ?: BookServerService.DEFAULT_PORT
        }
        for (address in LocalAddresses.list()) {
            val url = "http://${address.ip}:$port"
            val row = TextView(this).apply {
                text = getString(R.string.address_row, url, address.label)
                textSize = 16f
                setPadding(8, 16, 8, 16)
                isClickable = true
                setOnClickListener {
                    val clipboard =
                        getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("pbdrop-url", url))
                    toast(getString(R.string.copied, url))
                }
            }
            vaAddresses.addView(row)
        }
    }

    private fun refreshRoots() {
        vaRoots.removeAllViews()
        val roots = repository.roots()
        tvRootsEmpty.visibility = if (roots.isEmpty()) View.VISIBLE else View.GONE
        roots.forEachIndexed { index, root ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 8, 0, 8)
            }
            val label = TextView(this).apply {
                text = rootLabel(root)
                textSize = 15f
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                )
            }
            val delete = Button(this).apply {
                text = getString(R.string.delete)
                setOnClickListener {
                    repository.removeAt(index)
                    refresh()
                }
            }
            row.addView(label)
            row.addView(delete)
            vaRoots.addView(row)
        }
    }

    private fun rootLabel(root: SharedRoot): String {
        val kind = if (root.kind == RootKind.TREE) {
            " [" + getString(R.string.root_kind_folder) + "]"
        } else {
            ""
        }
        val size = if (root.kind == RootKind.FILE) {
            val meta = DocumentAccess.fileMeta(contentResolver, Uri.parse(root.uri))
            if (meta.second >= 0) " · " + Formats.size(meta.second) else ""
        } else {
            ""
        }
        return root.name + kind + size
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}