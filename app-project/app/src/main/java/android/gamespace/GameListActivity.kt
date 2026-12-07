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
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.imageview.ShapeableImageView

/** Pick which installed apps count as games. */
class GameListActivity : AppCompatActivity() {

    private class Item(val pkg: String, val label: String, val icon: Drawable)

    private class Holder(
        val icon: ShapeableImageView,
        val name: TextView,
        val pkg: TextView,
        val check: MaterialCheckBox
    )

    private lateinit var prefs: Prefs
    private val all = ArrayList<Item>()
    private val shown = ArrayList<Item>()
    private val selected = HashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        UiTheme.apply(this, prefs)
        super.onCreate(savedInstanceState)
        selected.addAll(prefs.games)
        setContentView(R.layout.activity_games)
        UiTheme.decorate(this, prefs)

        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }

        val adapter = Adapter()
        val list = findViewById<ListView>(R.id.list)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ ->
            val pkg = shown[position].pkg
            if (!selected.remove(pkg)) selected.add(pkg)
            prefs.games = selected
            adapter.notifyDataSetChanged()
        }

        findViewById<TextView>(R.id.search).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                filter(s?.toString().orEmpty(), adapter)
            }
        })

        Thread {
            val pm = packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val found = pm.queryIntentActivities(launcher, 0)
                .map { it.activityInfo.applicationInfo }
                .distinctBy { it.packageName }
                .filter { it.packageName != packageName }
                .map { Item(it.packageName, pm.getApplicationLabel(it).toString(), pm.getApplicationIcon(it)) }
                // chosen games first, then A-Z
                .sortedWith(compareByDescending<Item> { it.pkg in selected }.thenBy { it.label.lowercase() })
            runOnUiThread {
                all.clear()
                all.addAll(found)
                filter(findViewById<TextView>(R.id.search).text.toString(), adapter)
            }
        }.start()
    }

    private fun filter(q: String, adapter: BaseAdapter) {
        val query = q.trim().lowercase()
        shown.clear()
        shown.addAll(
            if (query.isEmpty()) all
            else all.filter { it.label.lowercase().contains(query) || it.pkg.lowercase().contains(query) }
        )
        adapter.notifyDataSetChanged()
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = convertView ?: LayoutInflater.from(this@GameListActivity)
                .inflate(R.layout.item_app, parent, false).also {
                    it.tag = Holder(
                        it.findViewById(R.id.icon), it.findViewById(R.id.name),
                        it.findViewById(R.id.pkg), it.findViewById(R.id.check)
                    )
                }
            val h = row.tag as Holder
            val item = shown[position]
            h.icon.setImageDrawable(item.icon)
            h.name.text = item.label
            h.pkg.text = item.pkg
            h.check.isChecked = item.pkg in selected
            return row
        }
    }
}
