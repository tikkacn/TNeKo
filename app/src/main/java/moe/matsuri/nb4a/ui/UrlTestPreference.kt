package moe.matsuri.nb4a.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import androidx.core.content.res.TypedArrayUtils
import androidx.core.view.isVisible
import androidx.preference.EditTextPreference
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore

class UrlTestPreference
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = TypedArrayUtils.getAttr(
        context, R.attr.editTextPreferenceStyle,
        android.R.attr.editTextPreferenceStyle
    ),
    defStyleRes: Int = 0
) : EditTextPreference(context, attrs, defStyleAttr, defStyleRes) {

    var concurrent: EditText? = null

    init {
        dialogLayoutResource = R.layout.layout_urltest_preference_dialog

        setOnBindEditTextListener { editText ->
            val root = editText.rootView
            concurrent = root.findViewById(R.id.edit_concurrent)
            concurrent?.apply {
                setText(DataStore.connectionTestConcurrent.toString())
            }
            root.findViewById<LinearLayout>(R.id.concurrent_layout)?.isVisible = true

            val presets = mapOf(
                R.id.preset_gstatic_https to "https://www.gstatic.com/generate_204",
                R.id.preset_cf_https to "https://cp.cloudflare.com/generate_204",
                R.id.preset_gstatic_http to "http://www.gstatic.com/generate_204",
                R.id.preset_apple to "http://captive.apple.com/hotspot-detect.html",
            )
            presets.forEach { (viewId, url) ->
                root.findViewById<View>(viewId)?.setOnClickListener {
                    editText.setText(url)
                    editText.setSelection(url.length)
                }
            }
        }

        setOnPreferenceChangeListener { _, _ ->
            concurrent?.apply {
                var newConcurrent = text?.toString()?.toIntOrNull()
                if (newConcurrent == null || newConcurrent <= 0) {
                    newConcurrent = 5
                }
                DataStore.connectionTestConcurrent = newConcurrent
            }
            true
        }
    }

}