package com.akavpn.app.ui

import android.os.Bundle
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.akavpn.app.R
import com.akavpn.app.data.DayUsage
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.time.format.FormatStyle

/** Data used through the VPN, per day. */
class UsageActivity : BaseActivity() {

    private var range = 7

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_usage)
        val root = findViewById<View>(R.id.root)
        applySurfaces(root)
        val topBar = findViewById<View>(R.id.topBar)
        val scroll = findViewById<View>(R.id.usageScroll)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            topBar.updatePadding(top = bars.top)
            v.updatePadding(left = bars.left, right = bars.right)
            scroll.updatePadding(bottom = bars.bottom + dp(24))
            insets
        }
        range = savedInstanceState?.getInt(KEY_RANGE) ?: 7
        findViewById<View>(R.id.backButton).setOnClickListener { finish() }
        findViewById<View>(R.id.clearButton).setOnClickListener { confirmClear() }
        findViewById<MaterialButtonToggleGroup>(R.id.rangeGroup).apply {
            check(if (range == 7) R.id.range7 else R.id.range30)
            addOnButtonCheckedListener { _, id, checked ->
                if (checked) {
                    range = if (id == R.id.range7) 7 else 30
                    show()
                }
            }
        }
        findViewById<UsageChartView>(R.id.usageChart).onPick = ::showDay
        show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_RANGE, range)
    }

    private fun show() {
        val days = app.usage.last(range)
        findViewById<TextView>(R.id.usageTotal).text = size(days.sumOf { it.total })
        findViewById<TextView>(R.id.usageTotalLabel).text = getString(R.string.usage_total, range)
        findViewById<UsageChartView>(R.id.usageChart).show(days, days.lastIndex)
        showDay(days.last())
        val used = days.filter { it.total > 0 }.reversed()
        findViewById<View>(R.id.usageEmpty).isVisible = used.isEmpty()
        val list = findViewById<LinearLayout>(R.id.usageList)
        list.removeAllViews()
        for (d in used) {
            val row = LayoutInflater.from(this).inflate(R.layout.item_usage_day, list, false)
            row.findViewById<TextView>(R.id.usageDay).text = date(d)
            row.findViewById<TextView>(R.id.usageDayValues).text = values(d)
            list.addView(row)
        }
    }

    private fun showDay(d: DayUsage) {
        findViewById<TextView>(R.id.usagePicked).text = getString(R.string.usage_picked, date(d), size(d.total))
        findViewById<TextView>(R.id.legendReceived).text = getString(R.string.legend_received, size(d.rx))
        findViewById<TextView>(R.id.legendSent).text = getString(R.string.legend_sent, size(d.tx))
    }

    private fun values(d: DayUsage) = getString(R.string.usage_values, size(d.rx), size(d.tx))

    private fun date(d: DayUsage): String =
        d.day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(resources.configuration.locales[0])
            .withDecimalStyle(DecimalStyle.of(resources.configuration.locales[0])))

    private fun size(bytes: Long): String = Formatter.formatShortFileSize(this, bytes)

    private fun confirmClear() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.usage_clear_title)
            .setMessage(R.string.usage_clear_body)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                app.usage.clear()
                show()
            }
            .show()
    }

    private companion object {
        const val KEY_RANGE = "range"
    }
}
