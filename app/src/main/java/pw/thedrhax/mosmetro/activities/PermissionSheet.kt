package pw.thedrhax.mosmetro.activities

import android.app.Activity
import android.app.Dialog
import android.content.DialogInterface
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.ViewGroup.LayoutParams.*
import android.view.Window
import android.widget.*
import pw.thedrhax.util.ThemeUtils

internal class PermissionSheet(private val host: Activity) {
    private var title: CharSequence = ""
    private var message: CharSequence = ""
    private val actions = mutableMapOf<Int, Pair<CharSequence, DialogInterface.OnClickListener>>()
    private fun dp(value: Int) = (value * host.resources.displayMetrics.density).toInt()
    fun setTitle(id: Int) = apply { title = host.getText(id) }
    fun setMessage(id: Int) = setMessage(host.getText(id))
    fun setMessage(text: CharSequence) = apply { message = text }
    fun setPositiveButton(id: Int, listener: DialogInterface.OnClickListener) = apply {
        actions[DialogInterface.BUTTON_POSITIVE] = host.getText(id) to listener
    }
    fun setNeutralButton(id: Int, listener: DialogInterface.OnClickListener) = apply {
        actions[DialogInterface.BUTTON_NEUTRAL] = host.getText(id) to listener
    }
    fun setNegativeButton(id: Int, listener: DialogInterface.OnClickListener) =
        setNegativeButton(host.getText(id), listener)
    fun setNegativeButton(text: CharSequence, listener: DialogInterface.OnClickListener) = apply {
        actions[DialogInterface.BUTTON_NEGATIVE] = text to listener
    }

    fun show() {
        if (host.isFinishing || host.isDestroyed) return
        val dark = ThemeUtils.isDark(host)
        val ink = if (dark) Color.WHITE else 0xff102f3a.toInt()
        val panel = if (dark) 0xff121c21.toInt() else Color.WHITE
        val dialog = Dialog(host, if (dark) android.R.style.Theme_Material_Dialog_NoActionBar
            else android.R.style.Theme_Material_Light_Dialog_NoActionBar)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val body = LinearLayout(dialog.context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22),dp(22),dp(22),dp(20))
        }
        fun label(value: CharSequence, heading: Boolean) {
            body.addView(TextView(dialog.context).apply {
                text = value
                setTextColor(ink)
                textSize = if (heading) 22f else 16f
                if (heading) setTypeface(null, android.graphics.Typeface.BOLD)
                isAccessibilityHeading = heading
                setPadding(0,0,0,dp(12))
            }, MATCH_PARENT, WRAP_CONTENT)
        }
        label(title,true)
        label(message,false)
        for ((which,action) in actions.toSortedMap(reverseOrder())) {
            val primary = which == DialogInterface.BUTTON_POSITIVE
            val fill = when {
                primary && dark -> 0xff60e5c4.toInt()
                primary -> 0xff006c60.toInt()
                dark -> 0xff28404b.toInt()
                else -> 0xffe1eff1.toInt()
            }
            val button = Button(dialog.context).apply {
                text = action.first
                isAllCaps = false
                setSingleLine(false)
                textSize = 16f
                minHeight = dp(52)
                backgroundTintList = null
                background = RippleDrawable(ColorStateList.valueOf(0x33000000),
                    GradientDrawable().apply { setColor(fill); cornerRadius = dp(16).toFloat() },null)
                setTextColor(if (primary) { if (dark) 0xff102f3a.toInt() else Color.WHITE } else ink)
                setPadding(dp(12),dp(12),dp(12),dp(12))
                setOnClickListener {
                    dialog.dismiss()
                    action.second.onClick(dialog,which)
                }
            }
            body.addView(button, LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT).apply { topMargin = dp(8) })
        }
        val scroll = ScrollView(dialog.context).apply {
            background = GradientDrawable().apply { setColor(panel); cornerRadius = dp(24).toFloat() }
            clipToOutline = true
            addView(body,MATCH_PARENT,WRAP_CONTENT)
        }
        dialog.setContentView(scroll)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.setCanceledOnTouchOutside(true)
        dialog.show()
        val width = (host.resources.configuration.screenWidthDp - 32).coerceIn(200,460)
        dialog.window?.setLayout(dp(width), WRAP_CONTENT)
    }
}
