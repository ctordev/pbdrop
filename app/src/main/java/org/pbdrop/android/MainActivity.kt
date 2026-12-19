package org.pbdrop.android

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import org.pbdrop.android.data.DocumentAccess
import org.pbdrop.android.data.RootKind
import org.pbdrop.android.data.SharedPrefsBookRepository
import org.pbdrop.android.data.SharedRoot
import org.pbdrop.android.net.LocalAddresses
import org.pbdrop.android.server.BookServerService
import org.pbdrop.android.server.Indexer
import org.pbdrop.android.util.Formats
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Single screen: manage shared roots and control the book server. */
class MainActivity : AppCompatActivity() {

    private lateinit var repository: SharedPrefsBookRepository
    private lateinit var snackbarRoot: View
    private lateinit var statusDot: View
    private lateinit var tvStatus: TextView
    private lateinit var etPort: EditText
    private lateinit var btnToggle: MaterialButton
    private lateinit var vaAddresses: LinearLayout
    private lateinit var vaRoots: LinearLayout
    private lateinit var emptyState: View
    private lateinit var indexRow: View
    private lateinit var tvIndex: TextView
    private lateinit var indexBar: ProgressBar

    /** Single background worker for library pre-indexing. */
    private val indexExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    @Volatile
    private var indexing = false

    @Volatile
    private var activeIndexer: Indexer? = null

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

        snackbarRoot = findViewById(R.id.snackbarRoot)
        statusDot = findViewById(R.id.statusDot)
        tvStatus = findViewById(R.id.tvStatus)
        etPort = findViewById(R.id.etPort)
        btnToggle = findViewById(R.id.btnToggle)
        vaAddresses = findViewById(R.id.vaAddresses)
        vaRoots = findViewById(R.id.vaRoots)
        emptyState = findViewById(R.id.emptyState)
        indexRow = findViewById(R.id.indexRow)
        tvIndex = findViewById(R.id.tvIndex)
        indexBar = findViewById(R.id.indexBar)

        etPort.setText(BookServerService.DEFAULT_PORT.toString())
        btnToggle.setOnClickListener { toggleServer() }

        findViewById<MaterialButton>(R.id.btnAddFiles).setOnClickListener {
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

        findViewById<MaterialButton>(R.id.btnAddFolder).setOnClickListener {
            pickFolder.launch(
                Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    )
                }
            )
        }

        findViewById<MaterialButton>(R.id.btnNetwork).setOnClickListener {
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
            stopServer()
            stopIndexing()
            return
        }
        val port = etPort.text.toString().toIntOrNull()
        if (port == null || port !in 1..65535) {
            showSnackbar(getString(R.string.error_invalid_port))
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
        snackbarRoot.postDelayed({ refresh() }, 400)
        startIndexing()
    }

    /**
     * Pre-indexes the shared library in the background and shows progress.
     * The row is visible only while a run is active and disappears when it
     * finishes or is cancelled.
     */
    private fun startIndexing() {
        if (indexing || repository.roots().isEmpty()) return
        indexing = true
        indexRow.visibility = View.VISIBLE
        indexBar.isIndeterminate = true
        tvIndex.setText(R.string.index_scanning)
        val indexer = Indexer(this, repository)
        activeIndexer = indexer
        indexExecutor.execute {
            try {
                indexer.run { progress ->
                    runOnUiThread { renderIndexProgress(progress) }
                }
            } finally {
                activeIndexer = null
                runOnUiThread {
                    indexing = false
                    indexRow.visibility = View.GONE
                }
            }
        }
    }

    private fun stopIndexing() {
        activeIndexer?.cancel()
    }

    private fun renderIndexProgress(progress: Indexer.Progress) {
        when (progress.phase) {
            Indexer.Phase.SCANNING -> {
                indexBar.isIndeterminate = true
                tvIndex.setText(R.string.index_scanning)
            }

            Indexer.Phase.COVERS -> {
                indexBar.isIndeterminate = false
                indexBar.max = maxOf(1, progress.total)
                indexBar.progress = progress.done
                tvIndex.text = getString(
                    R.string.index_covers, progress.done, progress.total, progress.current
                )
            }
        }
    }

    /**
     * stopService() destroys the service asynchronously (onDestroy runs on a
     * later main-looper pass), so refreshing right away would read the stale
     * running flag and leave the button text unchanged. Poll the flag until
     * the service is really down, then refresh.
     */
    private fun stopServer() {
        stopService(Intent(this, BookServerService::class.java))
        pollForStateChange(0)
    }

    private fun pollForStateChange(attempt: Int) {
        if (isFinishing) return
        if (!BookServerService.running || attempt >= MAX_STOP_POLLS) {
            refresh()
            return
        }
        snackbarRoot.postDelayed({ pollForStateChange(attempt + 1) }, STOP_POLL_INTERVAL_MS)
    }

    private fun addFileRoot(uri: Uri) {
        if (!persistReadPermission(uri)) showSnackbar(getString(R.string.perm_warning))
        val (name, _) = DocumentAccess.fileMeta(contentResolver, uri)
        repository.add(SharedRoot(uri.toString(), RootKind.FILE, name))
        refresh()
        startIndexing()
    }

    private fun addTreeRoot(uri: Uri) {
        Log.i(TAG, "tree uri=$uri")
        if (!persistReadPermission(uri)) showSnackbar(getString(R.string.perm_warning))
        val name = DocumentAccess.treeName(contentResolver, uri)
        repository.add(SharedRoot(uri.toString(), RootKind.TREE, name))
        refresh()
        startIndexing()
    }

    private fun persistReadPermission(uri: Uri): Boolean = try {
        contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION
        )
        Log.i(TAG, "persistable grant OK for $uri")
        true
    } catch (e: SecurityException) {
        // The provider refused persistent access; serving may stop after a restart.
        Log.w(TAG, "persistable grant refused for $uri", e)
        false
    }

    companion object {
        private const val TAG = "PBDrop"
        private const val MAX_STOP_POLLS = 20
        private const val STOP_POLL_INTERVAL_MS = 100L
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
        statusDot.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(this, if (running) R.color.success else R.color.outline)
        )
        btnToggle.setText(if (running) R.string.stop_server else R.string.start_server)
        etPort.isEnabled = !running
    }

    private fun refreshAddresses() {
        vaAddresses.removeAllViews()
        val inflater = LayoutInflater.from(this)
        val port = if (BookServerService.running) {
            BookServerService.currentPort
        } else {
            etPort.text.toString().toIntOrNull() ?: BookServerService.DEFAULT_PORT
        }
        for (address in LocalAddresses.list()) {
            val url = "http://${address.ip}:$port"
            val row = inflater.inflate(R.layout.item_address, vaAddresses, false)
            row.findViewById<TextView>(R.id.addressUrl).text = url
            row.findViewById<TextView>(R.id.addressLabel).text = address.label
            row.setOnClickListener {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("pbdrop-url", url))
                showSnackbar(getString(R.string.copied, url))
            }
            vaAddresses.addView(row)
        }
    }

    private fun refreshRoots() {
        vaRoots.removeAllViews()
        val roots = repository.roots()
        emptyState.visibility = if (roots.isEmpty()) View.VISIBLE else View.GONE
        val inflater = LayoutInflater.from(this)
        roots.forEachIndexed { index, root ->
            val row = inflater.inflate(R.layout.item_root, vaRoots, false)
            row.findViewById<ImageView>(R.id.rootIcon).setImageResource(
                if (root.kind == RootKind.TREE) R.drawable.ic_folder else R.drawable.ic_file
            )
            row.findViewById<TextView>(R.id.rootName).text = root.name
            row.findViewById<TextView>(R.id.rootMeta).text = rootMeta(root)
            row.findViewById<View>(R.id.rootDelete).setOnClickListener {
                repository.removeAt(index)
                refresh()
            }
            vaRoots.addView(row)
        }
    }

    private fun rootMeta(root: SharedRoot): String {
        if (root.kind == RootKind.TREE) return getString(R.string.root_kind_folder)
        val meta = DocumentAccess.fileMeta(contentResolver, Uri.parse(root.uri))
        return if (meta.second >= 0) Formats.size(meta.second) else ""
    }

    private fun showSnackbar(message: String) {
        Snackbar.make(snackbarRoot, message, Snackbar.LENGTH_SHORT).show()
    }
}