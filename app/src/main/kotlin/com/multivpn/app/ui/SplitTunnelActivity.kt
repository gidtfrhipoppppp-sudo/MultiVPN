package com.multivpn.app.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.multivpn.app.R
import com.multivpn.app.data.PreferenceHelper
import com.multivpn.app.databinding.ActivitySplitTunnelBinding
import java.util.concurrent.Executors

/**
 * Picks the applications used by split tunneling.
 *
 * The result is stored as a comma-separated package list in
 * [PreferenceHelper.perAppPackages]; [com.multivpn.app.vpn.MultiVpnService]
 * interprets it according to [PreferenceHelper.splitTunnelMode].
 */
class SplitTunnelActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySplitTunnelBinding
    private lateinit var prefs: PreferenceHelper
    private lateinit var adapter: AppAdapter
    private val executor = Executors.newSingleThreadExecutor()

    private val selected = linkedSetOf<String>()
    private val allApps = mutableListOf<AppEntry>()
    private var query = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySplitTunnelBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.split_tunnel_title)
        binding.toolbar.setNavigationOnClickListener { finish() }

        prefs = PreferenceHelper(this)
        prefs.perAppPackages
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { selected.add(it) }

        adapter = AppAdapter(
            items = emptyList(),
            selected = selected,
            onToggle = { pkg, checked ->
                if (checked) selected.add(pkg) else selected.remove(pkg)
                updateSummary()
            }
        )
        binding.appsRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.appsRecyclerView.adapter = adapter

        binding.searchEdit.doAfterTextChanged { text ->
            query = text?.toString()?.trim().orEmpty()
            applyFilter()
        }
        binding.selectAllButton.setOnClickListener {
            selected.addAll(visibleApps().map { it.packageName })
            adapter.notifyDataSetChanged()
            updateSummary()
        }
        binding.clearButton.setOnClickListener {
            selected.clear()
            adapter.notifyDataSetChanged()
            updateSummary()
        }
        binding.saveButton.setOnClickListener { save() }

        updateSummary()
        loadApps()
    }

    private fun loadApps() {
        executor.execute {
            val pm = packageManager
            val apps = linkedMapOf<String, AppEntry>()
            try {
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                pm.queryIntentActivities(intent, 0).forEach { info ->
                    val pkg = info.activityInfo.packageName
                    if (pkg == packageName || apps.containsKey(pkg)) return@forEach
                    apps[pkg] = AppEntry(
                        packageName = pkg,
                        label = info.loadLabel(pm).toString(),
                        icon = info.loadIcon(pm)
                    )
                }
            } catch (e: Exception) {
                // Fall through to the empty list; the UI shows a hint.
            }

            // Keep selected packages that are not launchable (e.g. services).
            selected.filterNot { apps.containsKey(it) }.forEach { pkg ->
                try {
                    val info = pm.getApplicationInfo(pkg, 0)
                    apps[pkg] = AppEntry(
                        packageName = pkg,
                        label = pm.getApplicationLabel(info).toString(),
                        icon = pm.getApplicationIcon(info)
                    )
                } catch (e: PackageManager.NameNotFoundException) {
                    // App was uninstalled since the list was saved.
                }
            }

            val sorted = apps.values.sortedBy { it.label.lowercase() }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                allApps.clear()
                allApps.addAll(sorted)
                binding.loadingText.visibility = View.GONE
                applyFilter()
            }
        }
    }

    private fun applyFilter() {
        val filtered = visibleApps()
        adapter.submit(filtered)
        binding.emptyText.visibility =
            if (filtered.isEmpty() && allApps.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun visibleApps(): List<AppEntry> {
        if (query.isBlank()) return allApps
        return allApps.filter {
            it.label.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
        }
    }

    private fun updateSummary() {
        binding.summaryText.text = getString(R.string.apps_selected, selected.size)
    }

    private fun save() {
        prefs.perAppPackages = selected.joinToString(",")
        setResult(RESULT_OK)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
    }

    data class AppEntry(
        val packageName: String,
        val label: String,
        val icon: Drawable
    )
}

private class AppAdapter(
    private var items: List<SplitTunnelActivity.AppEntry>,
    private val selected: Set<String>,
    private val onToggle: (String, Boolean) -> Unit
) : RecyclerView.Adapter<AppAdapter.Holder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_app_choice, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position], selected, onToggle)
    }

    override fun getItemCount(): Int = items.size

    fun submit(newItems: List<SplitTunnelActivity.AppEntry>) {
        items = newItems
        notifyDataSetChanged()
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        private val icon: ImageView = view.findViewById(R.id.appIcon)
        private val label: TextView = view.findViewById(R.id.appLabel)
        private val pkg: TextView = view.findViewById(R.id.appPackage)
        private val check: CheckBox = view.findViewById(R.id.appCheck)

        fun bind(
            entry: SplitTunnelActivity.AppEntry,
            selected: Set<String>,
            onToggle: (String, Boolean) -> Unit
        ) {
            icon.setImageDrawable(entry.icon)
            label.text = entry.label
            pkg.text = entry.packageName
            check.setOnCheckedChangeListener(null)
            check.isChecked = entry.packageName in selected
            check.setOnCheckedChangeListener { _, isChecked ->
                onToggle(entry.packageName, isChecked)
            }
            itemView.setOnClickListener { check.toggle() }
        }
    }
}
