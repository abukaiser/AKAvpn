package com.akavpn.app.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.akavpn.app.R
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator

/**
 * Split tunnelling: pick apps that connect directly instead of through the VPN.
 * Changes are applied when leaving the screen, reconnecting if the VPN is on.
 */
class SplitTunnelActivity : BaseActivity() {

    private data class AppEntry(val packageName: String, val label: String, val icon: Drawable?)

    private lateinit var summary: TextView
    private lateinit var emptyText: TextView
    private val adapter = AppAdapter()
    private var all: List<AppEntry> = emptyList()
    private var excluded = mutableSetOf<String>()
    private lateinit var initial: Set<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_split)
        applySurfaces(findViewById(R.id.root))
        excluded = settings.excludedApps.toMutableSet()
        // Kept when the phone is rotated, so leaving afterwards still applies the changes.
        initial = savedInstanceState?.getStringArrayList(KEY_INITIAL)?.toSet() ?: excluded.toSet()

        summary = findViewById(R.id.splitSummary)
        emptyText = findViewById(R.id.emptyText)
        val list = findViewById<RecyclerView>(R.id.appList)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        val topBar = findViewById<View>(R.id.topBar)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            topBar.updatePadding(top = bars.top)
            v.updatePadding(left = bars.left, right = bars.right)
            list.updatePadding(bottom = bars.bottom + dp(24))
            insets
        }

        findViewById<View>(R.id.backButton).setOnClickListener { finish() }
        findViewById<View>(R.id.clearButton).setOnClickListener {
            excluded.clear()
            save()
            adapter.notifyDataSetChanged()
        }
        findViewById<EditText>(R.id.searchField).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = filter(s?.toString().orEmpty())
        })
        updateSummary()
        loadApps()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(KEY_INITIAL, ArrayList(initial))
    }

    override fun onStop() {
        super.onStop()
        // Also when leaving with Home or Recents, not only with Back.
        if (!isChangingConfigurations && excluded != initial) {
            initial = excluded.toSet()
            Dialogs.applyNow(this)
        }
    }

    private fun loadApps() {
        lifecycleScope.launch {
            // Apps uninstalled since they were chosen would be counted but not listed.
            val gone = withContext(Dispatchers.IO) { excluded.toSet().filterNot(::isInstalled) }
            if (excluded.removeAll(gone.toSet())) save()
            all = withContext(Dispatchers.IO) {
                val pm = packageManager
                val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val collator = Collator.getInstance()
                pm.queryIntentActivities(launcher, 0)
                    .map { it.activityInfo.applicationInfo }
                    .distinctBy { it.packageName }
                    .filter { it.packageName != packageName }
                    .map { AppEntry(it.packageName, pm.getApplicationLabel(it).toString(), runCatching { pm.getApplicationIcon(it) }.getOrNull()) }
                    // Apps already bypassing the VPN first, then alphabetical.
                    .sortedWith(compareBy<AppEntry> { it.packageName !in excluded }.thenComparator { a, b -> collator.compare(a.label, b.label) })
            }
            filter(findViewById<EditText>(R.id.searchField).text.toString())
        }
    }

    private fun isInstalled(name: String): Boolean = try {
        packageManager.getApplicationInfo(name, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private fun filter(query: String) {
        val q = query.trim()
        val shown = if (q.isEmpty()) all else all.filter { it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true) }
        adapter.submit(shown)
        emptyText.isVisible = shown.isEmpty()
        emptyText.setText(if (all.isEmpty()) R.string.split_loading else R.string.split_no_match)
    }

    private fun toggle(entry: AppEntry) {
        if (!excluded.remove(entry.packageName)) excluded.add(entry.packageName)
        save()
    }

    private fun save() {
        settings.excludedApps = excluded
        updateSummary()
    }

    private fun updateSummary() {
        val n = excluded.size
        summary.text = if (n == 0) getString(R.string.split_none) else resources.getQuantityString(R.plurals.split_count, n, n)
    }

    private inner class AppAdapter : RecyclerView.Adapter<AppAdapter.Holder>() {
        private var items: List<AppEntry> = emptyList()

        fun submit(list: List<AppEntry>) {
            items = list
            notifyDataSetChanged()
        }

        inner class Holder(v: View) : RecyclerView.ViewHolder(v) {
            val icon: ImageView = v.findViewById(R.id.appIcon)
            val name: TextView = v.findViewById(R.id.appName)
            val pkg: TextView = v.findViewById(R.id.appPackage)
            val sw: MaterialSwitch = v.findViewById(R.id.appSwitch)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(h: Holder, position: Int) {
            val e = items[position]
            h.icon.setImageDrawable(e.icon)
            h.name.text = e.label
            h.pkg.text = e.packageName
            fun refresh() {
                val bypass = e.packageName in excluded
                h.sw.isChecked = bypass
                h.itemView.contentDescription = getString(if (bypass) R.string.split_bypass_desc else R.string.split_protected_desc, e.label)
            }
            refresh()
            h.itemView.setOnClickListener {
                toggle(e)
                refresh()
            }
        }
    }

    private companion object {
        const val KEY_INITIAL = "initial"
    }
}
