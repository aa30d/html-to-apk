package dev.folio.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.Collator
import java.util.concurrent.Executors

/** Native library/builder/settings UI. Imported HTML only ever runs in ViewerActivity's WebView. */
class MainActivity : Activity() {
    private lateinit var library: LibraryStore
    private lateinit var prefs: SharedPreferences
    private val work = Executors.newSingleThreadExecutor()
    private data class Operation(val action: String, val payload: JSONObject, val file: File? = null, val bytes: ByteArray? = null)
    private var operation: Operation? = null
    private var busy = false

    private var screen = "library"
    private var query = ""
    private var filter = "all"
    private var sort = "recent"
    private var folderMode = false
    private var folder = ""
    private var pages: JSONArray = JSONArray()

    private var draftPageId = ""
    private var draftName = ""
    private var draftPackage = "com.example.myapp"
    private var draftVersionName = "1.0"
    private var draftVersionCode = 1
    private var draftNetwork = false
    private var draftFullscreen = false
    private var iconData: String? = null
    private var iconBitmap: Bitmap? = null

    private var colorPrimary = Color.rgb(213, 231, 189)
    private var colorPrimaryDark = Color.rgb(48, 76, 55)
    private var colorHero = Color.rgb(234, 240, 223)
    private var colorSidebar = Color.rgb(240, 242, 233)
    private var colorSurface = Color.rgb(248, 249, 244)

    private lateinit var rootLayout: LinearLayout
    private lateinit var container: FrameLayout
    private lateinit var chromeTop: LinearLayout
    private lateinit var chromeNav: LinearLayout
    private lateinit var navButtons: List<TextView>
    private lateinit var langButton: TextView
    private lateinit var chipsHost: LinearLayout
    private lateinit var listHost: LinearLayout
    private var spinnerReady = false

    private val ink = Color.rgb(40, 59, 45)
    private val muted = Color.rgb(104, 118, 96)
    private val danger = Color.rgb(168, 64, 48)

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(246, 248, 240)
        window.navigationBarColor = Color.rgb(246, 248, 240)
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(true)
        library = LibraryStore(this)
        prefs = getSharedPreferences("folio-ui", MODE_PRIVATE)
        S.fa = prefs.getString("language", null)?.let { it == "fa" } ?: (java.util.Locale.getDefault().language == "fa")
        pages = library.all()
        loadColors()
        buildChrome()
        render()
        // Discard abandoned exports only, never imported files or signing keys.
        cacheDir.listFiles()?.filter { it.name.startsWith("export-") && System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.deleteRecursively() }
    }

    // ---------- chrome ----------

    private fun buildChrome() {
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colorSurface)
        }
        chromeTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(10))
        }
        chromeTop.addView(label("Folio", 20f, bold = true))
        chromeTop.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        langButton = actionButton(if (S.fa) "English" else "فارسی", secondary = true) { setLanguage(!S.fa) }
        chromeTop.addView(langButton)
        chromeNav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(12), 0, dp(12), dp(8)) }
        navButtons = listOf(
            navButton("library", S.library),
            navButton("builder", S.builder),
            navButton("settings", S.settings),
        )
        navButtons.forEach { chromeNav.addView(it) }
        container = FrameLayout(this)
        rootLayout.addView(chromeTop, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        rootLayout.addView(chromeNav, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        rootLayout.addView(container, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(rootLayout)
        window.decorView.layoutDirection = if (S.fa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    }

    private fun navButton(key: String, text: String): TextView = label(text, 14f, bold = true).apply {
        setPadding(dp(14), dp(9), dp(14), dp(9))
        gravity = Gravity.CENTER
        setOnClickListener { screen = key; render() }
    }

    private fun render() {
        spinnerReady = false
        langButton.text = if (S.fa) "English" else "فارسی"
        navButtons.forEachIndexed { index, button -> button.text = listOf(S.library, S.builder, S.settings)[index] }
        chromeTop.setBackgroundColor(colorSidebar)
        chromeNav.setBackgroundColor(colorSidebar)
        navButtons.forEachIndexed { index, button ->
            val key = listOf("library", "builder", "settings")[index]
            button.background = rounded(if (screen == key) colorPrimary else colorSidebar, 12)
            button.setTextColor(if (screen == key) colorPrimaryDark else muted)
        }
        container.removeAllViews()
        val view = when (screen) {
            "builder" -> builderScreen()
            "settings" -> settingsScreen()
            else -> libraryScreen()
        }
        container.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        rootLayout.setBackgroundColor(colorSurface)
    }

    private fun setLanguage(fa: Boolean) {
        S.fa = fa
        prefs.edit().putString("language", if (fa) "fa" else "en").apply()
        window.decorView.layoutDirection = if (fa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        render()
    }

    private fun loadColors() {
        val json = colors(prefs.getBoolean("dynamic", true))
        fun pick(key: String, fallback: Int): Int = try {
            Color.parseColor(json.getString(key))
        } catch (_: Exception) { fallback }
        colorPrimary = pick("primary", colorPrimary)
        colorPrimaryDark = pick("primary-dark", colorPrimaryDark)
        colorHero = pick("hero", colorHero)
        colorSidebar = pick("sidebar", colorSidebar)
        colorSurface = pick("surface", colorSurface)
    }

    // ---------- view helpers ----------

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun label(value: String, size: Float = 14f, color: Int = ink, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
    private fun actionButton(value: String, primary: Boolean = false, secondary: Boolean = false, onClick: () -> Unit): TextView =
        label(value, 13f, color = if (primary) colorPrimaryDark else ink, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = when {
                primary -> rounded(colorPrimary, 12)
                secondary -> GradientDrawable().apply { setColor(Color.TRANSPARENT); setStroke(dp(2), colorPrimaryDark); cornerRadius = dp(12).toFloat() }
                else -> rounded(colorSidebar, 12)
            }
            setOnClickListener { onClick() }
        }
    private fun panel(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = rounded(Color.WHITE, 16)
    }
    private fun sectionHead(num: String, title: String, help: String? = null): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(label(num, 12f, color = muted, bold = true))
                addView(View(this@MainActivity), LinearLayout.LayoutParams(dp(8), 1))
                addView(label(title, 16f, bold = true))
            }
            addView(row)
            help?.let { addView(label(it, 12f, color = muted).apply { setPadding(0, dp(4), 0, 0) }) }
            addView(View(this@MainActivity), LinearLayout.LayoutParams(1, dp(12)))
        }
    private fun field(labelText: String, input: View, help: String? = null): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(labelText, 12f, color = muted, bold = true))
            addView(input.apply {
                background = GradientDrawable().apply { setColor(Color.WHITE); setStroke(dp(1), colorSidebar); cornerRadius = dp(10).toFloat() }
                setPadding(dp(12), dp(10), dp(12), dp(10))
                val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                params.topMargin = dp(4)
                layoutParams = params
            })
            help?.let { addView(label(it, 11f, color = muted).apply { setPadding(0, dp(4), 0, 0) }) }
            val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            params.bottomMargin = dp(12)
            layoutParams = params
        }
    private fun input(value: String, singleLine: Boolean = true, ltr: Boolean = false, number: Boolean = false): EditText =
        EditText(this).apply {
            setText(value)
            textSize = 14f
            setTextColor(ink)
            setSingleLine(singleLine)
            if (ltr) textDirection = View.TEXT_DIRECTION_LTR
            if (number) inputType = InputType.TYPE_CLASS_NUMBER
        }
    private fun toggleRow(title: String, help: String, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val text = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(title, 14f, bold = true))
                addView(label(help, 12f, color = muted))
                addView(View(this@MainActivity), LinearLayout.LayoutParams(1, dp(6)))
            }
            addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(Switch(this@MainActivity).apply {
                isChecked = checked
                setOnCheckedChangeListener { _, value -> onChange(value) }
            })
            val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            params.bottomMargin = dp(6)
            layoutParams = params
        }
    private fun paletteColor(name: String): Int = when (name) {
        "peach" -> Color.rgb(250, 224, 208)
        "lavender" -> Color.rgb(228, 224, 245)
        "blue" -> Color.rgb(214, 231, 248)
        "yellow" -> Color.rgb(247, 238, 199)
        "pink" -> Color.rgb(247, 222, 231)
        else -> Color.rgb(216, 235, 205)
    }

    // ---------- library screen ----------

    private fun libraryScreen(): View {
        val scroll = ScrollView(this)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(16)) }
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(label(S.library, 24f, bold = true))
            addView(View(this@MainActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(actionButton(S.importHtml) { importFiles("html") })
            addView(View(this@MainActivity), LinearLayout.LayoutParams(dp(8), 1))
            addView(actionButton(S.importFolder, primary = true) { importFiles("folder") })
        }
        column.addView(heading)
        column.addView(label(S.libraryDesc, 13f, color = muted).apply { setPadding(0, dp(4), 0, dp(12)) })
        val search = input(query).apply { hint = S.search }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { query = s?.toString() ?: ""; renderLibraryList() }
        })
        column.addView(search)
        chipsHost = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(12), 0, 0) }
        column.addView(chipsHost)
        listHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(listHost)
        scroll.addView(column)
        renderLibraryList()
        return scroll
    }

    private fun renderLibraryList() {
        chipsHost.removeAllViews()
        listHost.removeAllViews()
        fun chip(text: String, selected: Boolean, onClick: () -> Unit): TextView =
            label(text, 12f, color = if (selected) colorPrimaryDark else muted, bold = selected).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(7), dp(12), dp(7))
                background = rounded(if (selected) colorPrimary else Color.WHITE, 16)
                setOnClickListener { onClick() }
                val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                params.marginEnd = dp(8)
                layoutParams = params
            }
        chipsHost.addView(chip("${S.all} ${pages.length()}", filter == "all") { filter = "all"; renderLibraryList() })
        chipsHost.addView(chip(S.offline, filter == "offline") { filter = "offline"; renderLibraryList() })
        chipsHost.addView(chip(S.online, filter == "connected") { filter = "connected"; renderLibraryList() })
        chipsHost.addView(chip(S.folders, folderMode) { folderMode = !folderMode; folder = ""; renderLibraryList() })

        val all = (0 until pages.length()).map { pages.getJSONObject(it) }
        var filtered = all.filter { page ->
            (query.isBlank() || "${page.optString("title")} ${page.optString("description")}".lowercase().contains(query.lowercase())) &&
                (filter == "all" || (filter == "connected" == page.optBoolean("network"))) &&
                (folder.isEmpty() || page.optString("folder") == folder)
        }
        if (sort == "az") filtered = filtered.sortedWith(compareBy(Collator.getInstance(if (S.fa) java.util.Locale("fa") else java.util.Locale.ENGLISH)) { it.optString("title") })

        if (filtered.isEmpty()) {
            listHost.addView(emptyState(all.isNotEmpty()))
            return
        }
        if (folderMode && folder.isEmpty()) {
            filtered.map { it.optString("folder") }.distinct().forEach { name ->
                val count = filtered.count { it.optString("folder") == name }
                val button = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(16), dp(14), dp(16), dp(14))
                    background = rounded(Color.WHITE, 14)
                    addView(label(if (name.isEmpty()) S.imported else name, 15f, bold = true))
                    addView(View(this@MainActivity), LinearLayout.LayoutParams(0, 1, 1f))
                    addView(label("$count ${S.pages}", 12f, color = muted))
                    setOnClickListener { folder = name; renderLibraryList() }
                }
                val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                params.topMargin = dp(8)
                button.layoutParams = params
                listHost.addView(button)
            }
            return
        }
        if (folder.isNotEmpty()) {
            listHost.addView(label("‹ ${S.all} / $folder", 13f, color = muted, bold = true).apply {
                setPadding(0, dp(8), 0, dp(4))
                setOnClickListener { folder = ""; renderLibraryList() }
            })
        }
        filtered.forEach { page -> listHost.addView(pageCard(page)) }
        val add = label("+ ${S.importHtml}", 14f, color = colorPrimaryDark, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = GradientDrawable().apply { setColor(Color.TRANSPARENT); setStroke(dp(2), colorPrimary); cornerRadius = dp(14).toFloat() }
            setOnClickListener { importFiles("html") }
        }
        val addParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        addParams.topMargin = dp(12)
        add.layoutParams = addParams
        listHost.addView(add)
        val folderTotal = (0 until pages.length()).map { pages.getJSONObject(it).optString("folder") }.distinct().size
        val note = label("${pages.length()} ${S.pages} · $folderTotal ${S.folderCount} · ${S.storedLocally}", 11f, color = muted)
        val noteParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        noteParams.topMargin = dp(14)
        note.layoutParams = noteParams
        listHost.addView(note)
    }

    private fun emptyState(hasPages: Boolean): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(48), dp(16), dp(48))
            addView(label(if (hasPages) S.noMatches else S.noPages, 17f, bold = true))
            addView(label(if (hasPages) S.noMatchesDesc else S.noPagesDesc, 13f, color = muted).apply { setPadding(0, dp(6), 0, 0) })
            if (!hasPages) {
                addView(View(this@MainActivity), LinearLayout.LayoutParams(1, dp(16)))
                addView(actionButton(S.importFolder, primary = true) { importFiles("folder") })
            }
        }

    private fun pageCard(page: JSONObject): View {
        val title = page.optString("title")
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(10), dp(12))
            background = rounded(paletteColor(page.optString("color")), 16)
            isClickable = true
            setOnClickListener { openPage(page.getString("id")) }
            addView(TextView(this@MainActivity).apply {
                text = title.take(1).uppercase()
                textSize = 16f
                setTextColor(colorPrimaryDark)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = rounded(Color.WHITE, 20)
                val size = dp(40)
                layoutParams = LinearLayout.LayoutParams(size, size)
            })
            val middle = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(8), 0)
                addView(label(title, 15f, bold = true).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                addView(label(page.optString("description").ifEmpty { S.noDescription }, 12f, color = muted).apply {
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                addView(label("${page.optString("folder").ifEmpty { S.imported }} · ${if (page.optBoolean("network")) S.networkOn else S.networkOff}", 11f, color = muted).apply { setPadding(0, dp(4), 0, 0) })
            }
            addView(middle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(label("⋮", 22f, color = muted).apply {
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(8), dp(6), dp(8))
                setOnClickListener { pageDialog(page) }
            })
        }
        val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        params.topMargin = dp(8)
        card.layoutParams = params
        return card
    }

    private fun switchRow(title: String, help: String, switch: Switch): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(title, 14f, bold = true))
                addView(label(help, 12f, color = muted))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(switch)
            val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            params.topMargin = dp(6)
            params.bottomMargin = dp(6)
            layoutParams = params
        }

    private fun pageDialog(page: JSONObject) {
        val id = page.getString("id")
        val view = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(16), dp(24), dp(8)) }
        var networkOn = page.optBoolean("network")
        var corsOn = page.optBoolean("cors")
        var dialog: AlertDialog? = null
        var networkSwitch: Switch? = null
        var corsSwitch: Switch? = null
        networkSwitch = Switch(this).apply {
            isChecked = networkOn
            setOnCheckedChangeListener { _, value ->
                networkOn = value
                if (!value && corsOn) { corsOn = false; corsSwitch?.isChecked = false }
            }
        }
        corsSwitch = Switch(this).apply {
            isChecked = corsOn
            setOnCheckedChangeListener { _, value ->
                corsOn = value
                if (value && !networkOn) { networkOn = true; networkSwitch?.isChecked = true }
            }
        }
        view.addView(label(S.pageSettings, 13f, color = muted, bold = true))
        view.addView(label(page.optString("title"), 19f, bold = true).apply { setPadding(0, dp(2), 0, dp(10)) })
        view.addView(switchRow(S.network, S.networkHelp, networkSwitch!!))
        view.addView(switchRow(S.cors, S.corsHelp, corsSwitch!!))
        view.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(4))
            addView(actionButton(S.open) { dialog?.dismiss(); openPage(id) })
            addView(View(this@MainActivity), LinearLayout.LayoutParams(dp(8), 1))
            addView(actionButton(S.build) { dialog?.dismiss(); selectPageForBuild(id) })
            addView(View(this@MainActivity), LinearLayout.LayoutParams(dp(8), 1))
            addView(actionButton(S.shortcut) { dialog?.dismiss(); pinShortcut(id) })
        })
        view.addView(label(S.remove, 13f, color = danger, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener {
                dialog?.dismiss()
                AlertDialog.Builder(this@MainActivity).setMessage(S.confirmRemove).setNegativeButton(S.cancel, null)
                    .setPositiveButton(S.remove) { _, _ ->
                        library.remove(id)
                        pages = library.all()
                        render()
                    }.show()
            }
        })
        val created = AlertDialog.Builder(this).setView(view)
            .setPositiveButton(S.save) { _, _ ->
                library.policy(id, networkOn, corsOn)
                pages = library.all()
                render()
            }
            .setNegativeButton(S.cancel, null)
            .create()
        dialog = created
        created.show()
    }

    private fun selectPageForBuild(id: String) {
        val page = (0 until pages.length()).map { pages.getJSONObject(it) }.firstOrNull { it.getString("id") == id } ?: return
        draftPageId = id
        draftName = page.optString("title")
        draftNetwork = page.optBoolean("network")
        screen = "builder"
        render()
    }

    // ---------- builder screen ----------

    private fun builderScreen(): View {
        val scroll = ScrollView(this)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(24)) }
        column.addView(label(S.buildTitle, 24f, bold = true))
        column.addView(label(S.buildDesc, 13f, color = muted).apply { setPadding(0, dp(4), 0, dp(12)) })

        val source = panel()
        source.addView(sectionHead("01", S.source, S.sourceHelp))
        val titles = mutableListOf(S.choosePage)
        val ids = mutableListOf("")
        (0 until pages.length()).map { pages.getJSONObject(it) }.forEach { titles.add(it.optString("title")); ids.add(it.getString("id")) }
        val spinner = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, titles) }
        val selectedIndex = ids.indexOf(draftPageId).coerceAtLeast(0)
        spinner.setSelection(selectedIndex)
        source.addView(field(S.source, spinner))
        val importRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(actionButton(S.importHtml) { importFiles("html") })
            addView(View(this@MainActivity), LinearLayout.LayoutParams(dp(8), 1))
            addView(actionButton(S.importFolder, primary = true) { importFiles("folder") })
        }
        source.addView(importRow)
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (!spinnerReady) return
                val selected = ids.getOrElse(position) { "" }
                if (selected == draftPageId) return
                if (selected.isEmpty()) { draftPageId = "" ; return }
                val page = (0 until pages.length()).map { pages.getJSONObject(it) }.firstOrNull { it.getString("id") == selected } ?: return
                draftPageId = selected
                draftName = page.optString("title")
                draftNetwork = page.optBoolean("network")
                container.findViewWithTag<EditText>("build-name")?.setText(draftName)
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
        column.addView(source)

        val identity = panel()
        identity.addView(sectionHead("02", S.identity))
        val iconRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(this@MainActivity).apply {
                setImageBitmap(iconBitmap ?: placeholderIcon())
                background = rounded(colorHero, 14)
                scaleType = ImageView.ScaleType.CENTER_CROP
                val size = dp(56)
                layoutParams = LinearLayout.LayoutParams(size, size)
                setOnClickListener { pickIcon() }
            })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), 0, 0, 0)
                addView(label(S.icon, 14f, bold = true))
                addView(label(S.iconHint, 12f, color = muted))
                addView(actionButton(S.chooseImage, secondary = true) { pickIcon() }.apply { setPadding(dp(14), dp(6), dp(14), dp(6)) })
            })
        }
        identity.addView(iconRow.apply { setPadding(0, 0, 0, dp(8)) })
        val nameInput = input(draftName).apply { tag = "build-name"; hint = "My app"; maxLines = 1 }
        nameInput.addTextChangedListener(watcher { draftName = it })
        identity.addView(field(S.appName, nameInput))
        val packageInput = input(draftPackage, ltr = true).apply { tag = "build-package" }
        packageInput.addTextChangedListener(watcher { draftPackage = it })
        identity.addView(field(S.packageName, packageInput, S.packageHelp))
        val versionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val versionInput = input(draftVersionName, ltr = true)
            versionInput.addTextChangedListener(watcher { draftVersionName = it })
            val codeInput = input(draftVersionCode.toString(), ltr = true, number = true)
            codeInput.addTextChangedListener(watcher { value -> value.toIntOrNull()?.let { draftVersionCode = it } })
            addView(field(S.versionName, versionInput).apply { layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) })
            addView(field(S.versionCode, codeInput).apply { layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) })
        }
        identity.addView(versionRow)
        column.addView(identity)

        val options = panel()
        options.addView(sectionHead("03", S.options))
        options.addView(toggleRow(S.internet, S.internetHelp, draftNetwork) { draftNetwork = it }.apply { tag = "build-network" })
        options.addView(toggleRow(S.fullscreen, S.fullscreenHelp, draftFullscreen) { draftFullscreen = it })
        column.addView(options)

        val note = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rounded(colorHero, 14)
            addView(label("▣", 18f, color = colorPrimaryDark).apply { setPadding(0, 0, dp(10), 0) })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(S.signTitle, 14f, bold = true))
                addView(label(S.signText, 12f, color = muted))
            })
        }
        column.addView(note, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })

        column.addView(actionButton(if (busy) S.building else S.buildAction, primary = true) { startBuild() }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) }
            textSize = 15f
            isEnabled = !busy
            alpha = if (busy) 0.6f else 1f
        })
        column.addView(label(if (S.fa) "ساخت و امضا روی همین دستگاه انجام می‌شود" else "Built and signed on this device", 12f, color = muted).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        })
        spinner.post { spinnerReady = true }
        scroll.addView(column)
        return scroll
    }

    private fun watcher(onChange: (String) -> Unit): TextWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) { onChange(s?.toString() ?: "") }
    }

    private fun placeholderIcon(): Bitmap {
        val bitmap = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(colorHero)
        val paint = android.graphics.Paint().apply { color = colorPrimaryDark; textSize = 96f; isAntiAlias = true }
        val width = paint.measureText("F")
        canvas.drawText("F", (192 - width) / 2f, 130f, paint)
        return bitmap
    }

    private fun validate(): String? {
        if (draftPageId.isEmpty()) return S.errNoPage
        if (draftName.isBlank() || draftName.length > 60) return S.errName
        if (!Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$").matches(draftPackage)) return S.errPackage
        if (draftVersionName.isBlank() || draftVersionName.length > 40) return S.errVersion
        if (draftVersionCode < 1 || draftVersionCode > 2_100_000_000) return S.errVersionCode
        return null
    }

    private fun startBuild() {
        validate()?.let { toast(it); return }
        if (busy) return
        if (draftPackage == packageName) { toast(S.errDifferentPackage); return }
        busy = true
        render()
        val options = JSONObject()
            .put("pageId", draftPageId).put("name", draftName).put("packageName", draftPackage)
            .put("versionName", draftVersionName).put("versionCode", draftVersionCode)
            .put("network", draftNetwork).put("fullscreen", draftFullscreen)
            .put("icon", iconData ?: "")
        work.execute {
            try {
                val file = ApkBuilder(this@MainActivity, library).build(options)
                choose(Operation("build", options, file = file), Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .setType("application/vnd.android.package-archive").addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_TITLE, file.name))
            } catch (e: Exception) {
                runOnUiThread { busy = false; render(); toast(e.message ?: "Build failed") }
            }
        }
    }

    // ---------- settings screen ----------

    private fun settingsScreen(): View {
        val scroll = ScrollView(this)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(24)) }
        column.addView(label(S.settings, 24f, bold = true))
        column.addView(label(S.settingsDesc, 13f, color = muted).apply { setPadding(0, dp(4), 0, dp(12)) })

        val language = panel()
        language.addView(sectionHead("01", S.language))
        val langRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(actionButton("English", primary = !S.fa) { setLanguage(false) })
            addView(View(this@MainActivity), LinearLayout.LayoutParams(dp(8), 1))
            addView(actionButton("فارسی", primary = S.fa) { setLanguage(true) })
        }
        language.addView(langRow)
        column.addView(language)

        val appearance = panel()
        appearance.addView(sectionHead("02", S.appearance))
        appearance.addView(label(S.appearanceText, 12f, color = muted).apply { setPadding(0, 0, 0, dp(8)) })
        appearance.addView(toggleRow(S.deviceColors, "", prefs.getBoolean("dynamic", true)) { enabled ->
            prefs.edit().putBoolean("dynamic", enabled).apply()
            loadColors()
            render()
        })
        column.addView(appearance)

        val keys = panel()
        keys.addView(sectionHead("03", S.keyExport))
        keys.addView(label(S.keyExportHelp, 12f, color = muted).apply { setPadding(0, 0, 0, dp(10)) })
        keys.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(actionButton(S.keyExport, primary = true) { keyDialog(export = true) })
            addView(View(this@MainActivity), LinearLayout.LayoutParams(dp(8), 1))
            addView(actionButton(S.keyImport) { keyDialog(export = false) })
        })
        column.addView(keys)

        val about = panel()
        about.addView(sectionHead("04", S.about))
        about.addView(label(S.aboutText, 13f, color = muted))
        about.addView(label("Folio 1.0.0 · CC0-1.0", 12f, color = muted).apply { setPadding(0, dp(8), 0, dp(8)) })
        about.addView(actionButton(S.notices, secondary = true) { showNotices() })
        column.addView(about)
        scroll.addView(column)
        return scroll
    }

    private fun showNotices() {
        val text = try { assets.open("THIRD_PARTY_NOTICES.txt").bufferedReader().use { it.readText() } } catch (_: Exception) { "" }
        val body = TextView(this).apply {
            this.text = text
            textSize = 12f
            setTextColor(ink)
            typeface = Typeface.MONOSPACE
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        AlertDialog.Builder(this).setTitle(S.notices)
            .setView(ScrollView(this).apply { addView(body) })
            .setPositiveButton(S.ok, null).show()
    }

    private fun keyDialog(export: Boolean) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = S.keyPassword
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        AlertDialog.Builder(this)
            .setTitle(if (export) S.keyExport else S.keyImport)
            .setMessage(S.keyExportHelp)
            .setView(input)
            .setNegativeButton(S.cancel, null)
            .setPositiveButton(S.ok) { _, _ ->
                val password = input.text.toString()
                if (password.length < 12) { toast(S.keyPassword); return@setPositiveButton }
                if (export) exportKey(password) else importKey(password)
            }.show()
    }

    private fun exportKey(password: String) {
        work.execute {
            try {
                val bytes = SigningKeys(this).backup(password)
                choose(Operation("export-key", JSONObject(), bytes = bytes), Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_TITLE, "folio-signing-key.folio-key"))
            } catch (e: Exception) { runOnUiThread { toast(e.message ?: "Operation failed") } }
        }
    }

    private fun importKey(password: String) {
        ensureNoPicker()
        choose(Operation("import-key", JSONObject().put("password", password)), Intent(Intent.ACTION_OPEN_DOCUMENT)
            .setType("*/*").addCategory(Intent.CATEGORY_OPENABLE))
    }

    // ---------- operations ----------

    private fun importFiles(type: String) {
        ensureNoPicker()
        val intent = if (type == "folder") Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        else Intent(Intent.ACTION_OPEN_DOCUMENT).setType("text/html").addCategory(Intent.CATEGORY_OPENABLE)
        choose(Operation("import", JSONObject().put("type", type)), intent)
    }

    private fun pickIcon() {
        ensureNoPicker()
        choose(Operation("icon", JSONObject()), Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE))
    }

    private fun openPage(id: String) {
        startActivity(Intent(this, ViewerActivity::class.java).putExtra("page", id))
    }

    private fun pinShortcut(id: String) {
        try {
            val page = library.page(id)
            val manager = getSystemService(ShortcutManager::class.java)!!
            check(manager.isRequestPinShortcutSupported) { "Your launcher does not support pinned shortcuts" }
            val shortcut = ShortcutInfo.Builder(this, id)
                .setShortLabel(page.getString("title").take(40))
                .setIcon(android.graphics.drawable.Icon.createWithResource(this, R.drawable.app_icon))
                .setIntent(Intent(this, ShortcutActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("page", id))
                .build()
            check(manager.requestPinShortcut(shortcut, null))
            toast(S.toastShortcut)
        } catch (e: Exception) { toast(e.message ?: "Cannot pin shortcut") }
    }

    /** Prefer the folder's index.html as the build entry page. */
    private fun selectEntry(added: JSONArray) {
        if (added.length() == 0) return
        val list = (0 until added.length()).map { added.getJSONObject(it) }
        val entry = list.firstOrNull { it.optString("path") == "index.html" }
            ?: list.firstOrNull { it.optString("path").endsWith("/index.html") }
            ?: list.first()
        draftPageId = entry.getString("id")
        draftName = entry.optString("title")
        draftNetwork = entry.optBoolean("network")
    }

    @Synchronized private fun ensureNoPicker() { check(operation == null) { "Finish the current file selection first" } }
    @Synchronized private fun choose(op: Operation, intent: Intent) {
        ensureNoPicker(); operation = op
        runOnUiThread {
            try { startActivityForResult(intent, 100) } catch (e: Exception) {
                operation = null; op.file?.parentFile?.deleteRecursively()
                if (op.action == "build") { busy = false; render() }
                toast(e.message ?: "No document picker available")
            }
        }
    }

    @Deprecated("Android document picker callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 100) return
        val op = operation ?: return
        operation = null
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) {
            op.file?.parentFile?.deleteRecursively()
            if (op.action == "build") { busy = false; render() }
            toast(S.toastCancelled)
            return
        }
        work.execute {
            try {
                when (op.action) {
                    "import" -> {
                        val added = library.import(uri, op.payload.getString("type") == "folder")
                        pages = library.all()
                        runOnUiThread {
                            if (screen == "builder" && added.length() > 0) selectEntry(added)
                            render()
                            if (added.length() > 0) toast("${added.length()}${S.toastImported}")
                        }
                    }
                    "icon" -> {
                        val bytes = contentResolver.openInputStream(uri)?.use { input ->
                            val buffer = ByteArrayOutputStream()
                            val chunk = ByteArray(32 * 1024)
                            var total = 0
                            while (true) {
                                val read = input.read(chunk); if (read < 0) break
                                total += read; require(total <= 10 * 1024 * 1024) { S.errTooLarge }
                                buffer.write(chunk, 0, read)
                            }
                            buffer.toByteArray()
                        } ?: error("Cannot read the selected document")
                        iconBitmap = renderIcon(bytes)
                        iconData = "data:image/png;base64," + Base64.encodeToString(iconBitmapToPng(iconBitmap!!), Base64.NO_WRAP)
                        runOnUiThread { if (screen == "builder") render() }
                    }
                    "build" -> {
                        contentResolver.openOutputStream(uri, "wt").use { output ->
                            requireNotNull(output) { "Unable to save document" }
                            op.file!!.inputStream().use { it.copyTo(output) }
                        }
                        runOnUiThread { busy = false; render(); toast(S.toastSavedApk) }
                    }
                    "export-key" -> {
                        contentResolver.openOutputStream(uri, "wt").use { output ->
                            requireNotNull(output) { "Unable to save document" }
                            output.write(op.bytes!!)
                        }
                        runOnUiThread { toast(S.toastKeyDone) }
                    }
                    "import-key" -> {
                        val bytes = contentResolver.openInputStream(uri).use { input ->
                            requireNotNull(input) { "Unable to read document" }
                            dev.folio.shared.LocalServer.limitedRead(input, 1_048_576)
                        }
                        SigningKeys(this).restore(bytes, op.payload.getString("password"))
                        runOnUiThread { toast(S.toastKeyDone) }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { if (op.action == "build") { busy = false; render() }; toast(e.message ?: "Operation failed") }
            } finally {
                op.file?.parentFile?.deleteRecursively()
                op.bytes?.fill(0)
            }
        }
    }

    private fun renderIcon(bytes: ByteArray): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth in 1..4096 && bounds.outHeight in 1..4096) { S.errTooLarge }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("Invalid image")
        val output = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.rgb(225, 235, 210))
        val scale = minOf(168f / bitmap.width, 168f / bitmap.height)
        val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, width, height, true)
        canvas.drawBitmap(scaled, (192 - width) / 2f, (192 - height) / 2f, null)
        if (scaled !== bitmap) scaled.recycle()
        bitmap.recycle()
        return output
    }

    private fun iconBitmapToPng(bitmap: Bitmap): ByteArray =
        ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    private fun colors(enabled: Boolean): JSONObject {
        val fallback = JSONObject().put("primary", "#d5e7bd").put("primary-dark", "#304c37").put("hero", "#eaf0df").put("sidebar", "#f0f2e9").put("surface", "#f8f9f4")
        if (!enabled || Build.VERSION.SDK_INT < 31) return fallback
        return JSONObject().put("primary", hex(getColor(android.R.color.system_accent1_100))).put("primary-dark", hex(getColor(android.R.color.system_accent1_700))).put("hero", hex(getColor(android.R.color.system_accent1_50))).put("sidebar", hex(getColor(android.R.color.system_neutral1_50))).put("surface", hex(getColor(android.R.color.system_neutral1_10)))
    }
    private fun hex(color: Int) = String.format("#%06x", 0xffffff and color)

    private fun toast(message: String) { runOnUiThread { Toast.makeText(this, message, Toast.LENGTH_LONG).show() } }

    @Deprecated("Legacy back dispatch")
    override fun onBackPressed() {
        if (screen != "library") { screen = "library"; render() } else super.onBackPressed()
    }
    override fun onDestroy() { work.shutdownNow(); super.onDestroy() }
}
