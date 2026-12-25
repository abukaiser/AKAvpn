package com.akavpn.app.ui

import android.app.Activity
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.akavpn.app.R

/** The ⋮ menu: a rounded card with an icon per entry and dividers between groups. */
class OverflowMenu(private val activity: Activity) {

    class Entry(@DrawableRes val icon: Int, @StringRes val title: Int, val highlight: Boolean = false, val onClick: () -> Unit)

    fun show(anchor: View, groups: List<List<Entry>>): PopupWindow {
        val inflater = LayoutInflater.from(activity)
        val dp = activity.resources.displayMetrics.density
        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (6 * dp).toInt(), 0, (6 * dp).toInt())
        }
        // Scrolls when it doesn't fit (phone held sideways, large text).
        val scroll = ScrollView(activity).apply {
            setBackgroundResource(R.drawable.bg_menu)
            clipToOutline = true
            addView(list)
        }
        val popup = PopupWindow(scroll, (300 * dp).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT, true)
        groups.forEachIndexed { g, entries ->
            if (g > 0) {
                list.addView(
                    View(activity).apply { setBackgroundResource(R.drawable.divider) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp.toInt().coerceAtLeast(1)).apply {
                        topMargin = (4 * dp).toInt()
                        bottomMargin = (4 * dp).toInt()
                    },
                )
            }
            for (e in entries) {
                val row = inflater.inflate(R.layout.item_menu_row, list, false)
                row.findViewById<ImageView>(R.id.menuIcon).apply {
                    setImageResource(e.icon)
                    imageTintList = android.content.res.ColorStateList.valueOf(
                        if (e.highlight) activity.themeColor(androidx.appcompat.R.attr.colorPrimary)
                        else activity.getColor(R.color.text_secondary),
                    )
                }
                row.findViewById<TextView>(R.id.menuTitle).setText(e.title)
                row.setOnClickListener {
                    popup.dismiss()
                    e.onClick()
                }
                list.addView(row)
            }
        }
        popup.elevation = 16 * dp
        popup.showAsDropDown(anchor, 0, -(8 * dp).toInt(), Gravity.END)
        return popup
    }
}
