package android.gamespace

import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.imageview.ShapeableImageView

/**
 * Performance profiles: one performance mode per app (see [PerfModes]).
 * A game uses its profile for the whole session; any other app with a profile gets that mode
 * while it is in front and loses it again when you leave it. "Global" = use the default mode
 * from the main screen.
 */
class PerfProfilesActivity : AppCompatActivity() {

    private class Item(val pkg: String, val label: String, val icon: Drawable)

    private class Holder(
        val icon: ShapeableImageView,
        val name: TextView,
        val pkg: TextView,
        val mode: TextView
    )

    private lateinit var prefs: Prefs
    private val all = ArrayList<Item>()
    private val shown = ArrayList<Item>()
    private lateinit var adapter: Adapter

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        UiTheme.apply(this, prefs)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_profiles)
        UiTheme.decorate(this, prefs)

        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }

        adapter = Adapter()
        val list = findViewById<ListView>(R.id.list)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ -> showPicker(shown[position]) }

        findViewById<TextView>(R.id.search).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                filter(s?.toString().orEmpty())
            }
        })

        Thread {
            val pm = packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val games = prefs.games
            val profiles = prefs.perfProfiles()
            val found = pm.queryIntentActivities(launcher, 0)
                .map { it.activityInfo.applicationInfo }
                .distinctBy { it.packageName }
                .filter { it.packageName != packageName }
                .map { Item(it.packageName, pm.getApplicationLabel(it).toString(), pm.getApplicationIcon(it)) }
                // apps that already have a profile first, then your games, then A-Z
                .sortedWith(
                    compareByDescending<Item> { it.pkg in profiles }
                        .thenByDescending { it.pkg in games }
                        .thenBy { it.label.lowercase() }
                )
            runOnUiThread {
                all.clear()
                all.addAll(found)
                filter(findViewById<TextView>(R.id.search).text.toString())
            }
        }.start()
    }

    private fun filter(q: String) {
        val query = q.trim().lowercase()
        shown.clear()
        shown.addAll(
            if (query.isEmpty()) all
            else all.filter { it.label.lowercase().contains(query) || it.pkg.lowercase().contains(query) }
        )
        adapter.notifyDataSetChanged()
    }

    private fun showPicker(item: Item) {
        val choices = listOf(PerfModes.GLOBAL) + PerfModes.ALL
        val names = choices.map { c ->
            if (c == PerfModes.GLOBAL) {
                getString(R.string.perf_follow_global, getString(PerfModes.longLabelRes(prefs.perfMode)))
            } else {
                getString(R.string.perf_choice, getString(PerfModes.longLabelRes(c)), getString(PerfModes.descRes(c)))
            }
        }
        val current = choices.indexOf(prefs.perfProfile(item.pkg)).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(item.label)
            .setSingleChoiceItems(names.toTypedArray(), current) { dialog, which ->
                prefs.setPerfProfile(item.pkg, choices[which])
                dialog.dismiss()
                adapter.notifyDataSetChanged()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = convertView ?: LayoutInflater.from(this@PerfProfilesActivity)
                .inflate(R.layout.item_profile, parent, false).also {
                    it.tag = Holder(
                        it.findViewById(R.id.icon), it.findViewById(R.id.name),
                        it.findViewById(R.id.pkg), it.findViewById(R.id.mode)
                    )
                }
            val h = row.tag as Holder
            val item = shown[position]
            h.icon.setImageDrawable(item.icon)
            h.name.text = item.label
            h.pkg.text = item.pkg
            val profile = prefs.perfProfile(item.pkg)
            if (profile == PerfModes.GLOBAL) {
                h.mode.setText(R.string.perf_global_short)
                h.mode.setTextColor(
                    MaterialColors.getColor(h.mode, com.google.android.material.R.attr.colorOnSurfaceVariant)
                )
            } else {
                h.mode.setText(PerfModes.labelRes(profile))
                h.mode.setTextColor(MaterialColors.getColor(h.mode, androidx.appcompat.R.attr.colorPrimary))
            }
            return row
        }
    }
}
