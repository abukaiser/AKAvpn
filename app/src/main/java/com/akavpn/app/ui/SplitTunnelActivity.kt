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
import com.akavpn.app.data.SplitMode
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator

/**
 * Split tunnelling: pick apps that connect directly instead of through the VPN, or the only apps that use it.
 * Changes are applied when leaving the screen, reconnecting if the VPN is on.
 */
class SplitTunnelActivity : BaseActivity() {

    private data class AppEntry(val packageName: String, val label: String, val icon: Drawable?)

    private lateinit var summary: TextView
    private lateinit var emptyText: TextView
    private val adapter = AppAdapter()
    private var all: List<AppEntry> = emptyList()
    /** The apps switched on in the current mode: they skip the VPN, or are the only ones using it. */
    private var chosen = mutableSetOf<String>()
    private lateinit var initial: String

    private val only get() = settings.splitMode == SplitMode.ONLY
    private fun loadChosen() = (if (only) settings.onlyApps else settings.excludedApps).toMutableSet()

    /** What the VPN would be started with; reconnecting is only needed when it changed. */
    private fun signature(): String = when {
        !settings.splitActive -> ""
        only -> "only:" + settings.onlyApps.sorted()
        else -> "bypass:" + settings.excludedApps.sorted()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_split)
        applySurfaces(findViewById(R.id.root))
        chosen = loadChosen()
        // Kept when the phone is rotated, so leaving afterwards still applies the changes.
        initial = savedInstanceState?.getString(KEY_INITIAL) ?: signature()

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
            chosen.clear()
            save()
            adapter.notifyDataSetChanged()
        }
        findViewById<EditText>(R.id.searchField).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = filter(s?.toString().orEmpty())
        })
        findViewById<MaterialButtonToggleGroup>(R.id.modeGroup).apply {
            check(if (only) R.id.modeOnly else R.id.modeBypass)
            addOnButtonCheckedListener { _, id, checked ->
                if (!checked) return@addOnButtonCheckedListener
                settings.splitMode = if (id == R.id.modeOnly) SplitMode.ONLY else SplitMode.BYPASS
                chosen = loadChosen()
                updateSummary()
                loadApps()
            }
        }
        updateSummary()
        loadApps()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_INITIAL, initial)
    }

    override fun onStop() {
        super.onStop()
        // Also when leaving with Home or Recents, not only with Back.
        if (!isChangingConfigurations && signature() != initial) {
            initial = signature()
            Dialogs.applyNow(this)
        }
    }

    private fun loadApps() {
        lifecycleScope.launch {
            // Apps uninstalled since they were chosen would be counted but not listed.
            val gone = withContext(Dispatchers.IO) { chosen.toSet().filterNot(::isInstalled) }
            if (chosen.removeAll(gone.toSet())) save()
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
                    .sortedWith(compareBy<AppEntry> { it.packageName !in chosen }.thenComparator { a, b -> collator.compare(a.label, b.label) })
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
        if (!chosen.remove(entry.packageName)) chosen.add(entry.packageName)
        save()
    }

    private fun save() {
        if (only) settings.onlyApps = chosen else settings.excludedApps = chosen
        updateSummary()
    }

    private fun updateSummary() {
        summary.text = Dialogs.splitSummary(this)
        findViewById<TextView>(R.id.splitIntro).setText(if (only) R.string.split_only_intro else R.string.split_intro)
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
                val on = e.packageName in chosen
                h.sw.isChecked = on
                val bypass = if (only) !on && chosen.isNotEmpty() else on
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
