package com.rakhsh.vpn

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.File
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private lateinit var configEdit: EditText
    private lateinit var dnsField: EditText
    private lateinit var mtuField: EditText
    private lateinit var statusText: TextView
    private lateinit var pingChip: TextView
    private lateinit var statusDot: View
    private lateinit var connectButton: Button
    private lateinit var splitLabel: TextView
    private lateinit var ipv6Switch: Switch
    private lateinit var serverName: TextView
    private lateinit var serverMeta: TextView
    private lateinit var configContainer: LinearLayout
    private lateinit var editConfigButton: Button
    private var bypassSwitch: Switch? = null
    private var configExpanded = false

    private val handler = Handler(Looper.getMainLooper())
    private val configFile get() = File(filesDir, "entry.toml")

    private var lastConnected: Boolean? = null
    private var lastBusy: Boolean? = null

    private val cBg = Color.parseColor("#0B0F14")
    private val cCard = Color.parseColor("#141A22")
    private val cStroke = Color.parseColor("#222C38")
    private val cInput = Color.parseColor("#0F151D")
    private val cText = Color.parseColor("#E6EDF3")
    private val cMuted = Color.parseColor("#8B98A9")
    private val cAccent = Color.parseColor("#3DDC84")
    private val cAccentInk = Color.parseColor("#07130C")
    private val cRed = Color.parseColor("#FF6B6B")
    private val cAmber = Color.parseColor("#F2B84B")
    private val cGray = Color.parseColor("#5A6675")

    private val poll = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cBg)
            setPadding(dp(18), dp(20), dp(18), dp(28))
        }
        root.addView(buildHeader())
        root.addView(buildStatusCard(), lp(top = 18))
        root.addView(buildSettingsCard(), lp(top = 14))
        root.addView(buildServerCard(), lp(top = 14))
        root.addView(
            TextView(this).apply {
                text = "Settings apply on the next connect.\nRakhsh VPN 0.2.1"
                textSize = 11.5f
                setTextColor(cMuted)
                gravity = Gravity.CENTER
            },
            lp(top = 18)
        )

        setContentView(
            ScrollView(this).apply {
                isFillViewport = true
                fitsSystemWindows = true
                setBackgroundColor(cBg)
                addView(root)
            }
        )

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
        }
    }

    // ---------------------------------------------------------------- views

    private fun buildHeader(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            background = box(cCard, 15f, cStroke, 1f)
            setPadding(dp(7), dp(7), dp(7), dp(7))
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
        }
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(12) }
        }
        titles.addView(
            TextView(this).apply {
                text = "Rakhsh VPN"
                textSize = 22f
                setTextColor(cText)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
        )
        titles.addView(
            TextView(this).apply {
                text = "Encrypted tunnel client"
                textSize = 12f
                setTextColor(cMuted)
            }
        )
        row.addView(logo)
        row.addView(titles)
        return row
    }

    private fun buildStatusCard(): View {
        val card = card()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        statusDot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(10), dp(10))
            background = oval(cGray)
        }
        statusText = TextView(this).apply {
            text = VpnState.status
            textSize = 16f
            setTextColor(cText)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(10) }
        }
        pingChip = TextView(this).apply {
            text = "—"
            textSize = 13f
            setTextColor(cMuted)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = box(cInput, 20f)
        }
        row.addView(statusDot)
        row.addView(statusText)
        row.addView(pingChip)

        connectButton = Button(this).apply {
            isAllCaps = false
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            minHeight = 0
            minimumHeight = 0
            stateListAnimator = null
            setPadding(dp(16), 0, dp(16), 0)
            setOnClickListener {
                if (VpnState.connected || VpnState.busy) disconnect() else connect()
            }
        }
        applyConnectStyle(false, false)
        card.addView(row)
        card.addView(connectButton, lp(top = 16, height = dp(52)))
        return card
    }

    private fun buildSettingsCard(): View {
        val prefs = Prefs.load(this)
        val card = card()
        card.addView(section("CONNECTION"))

        card.addView(fieldLabel("DNS servers"))
        dnsField = EditText(this).apply {
            setText(prefs.dns)
            hint = Prefs.DEFAULT_DNS
            textSize = 14f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(cText)
            setHintTextColor(cMuted)
            background = box(cInput, 12f, cStroke, 1f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        card.addView(dnsField, lp(top = 6))
        card.addView(hintText("Numeric DNS servers, comma-separated. They resolve through the tunnel."))

        val mtuRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val mtuLabels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        mtuLabels.addView(fieldLabel("MTU"))
        mtuLabels.addView(hintText("1280–9000. Use 1400 if large transfers stall."))
        mtuField = EditText(this).apply {
            setText(prefs.mtu.toString())
            textSize = 14f
            inputType = InputType.TYPE_CLASS_NUMBER
            gravity = Gravity.CENTER
            setTextColor(cText)
            setHintTextColor(cMuted)
            background = box(cInput, 12f, cStroke, 1f)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(dp(86), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        mtuRow.addView(mtuLabels)
        mtuRow.addView(mtuField)
        card.addView(mtuRow, lp(top = 14))

        ipv6Switch = addSwitch(
            card,
            "Route IPv6",
            "Keep off unless your exit server has working IPv6. IPv4-only exits stall on IPv6-first sites (Google, Speedtest).",
            prefs.ipv6
        )

        if (Build.VERSION.SDK_INT >= 33) {
            bypassSwitch = addSwitch(
                card,
                "Bypass local network",
                "Keep LAN, printers and casting traffic outside the VPN.",
                prefs.bypassLan
            )
        }

        card.addView(divider(), lp(height = dp(1), top = 14, bottom = 14))
        card.addView(section("PER-APP PROXY"))
        val splitRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        splitLabel = TextView(this).apply {
            text = Prefs.splitLabel(this@MainActivity)
            textSize = 14f
            setTextColor(cText)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val change = Button(this).apply {
            text = "Change"
            isAllCaps = false
            textSize = 13f
            minHeight = 0
            minimumHeight = 0
            stateListAnimator = null
            setTextColor(cText)
            background = box(cInput, 14f, cStroke, 1f)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { showSplitDialog() }
        }
        splitRow.addView(splitLabel)
        splitRow.addView(change)
        card.addView(splitRow, lp(top = 4))
        card.addView(hintText("Send all apps, only chosen apps, or all except chosen apps through the tunnel."))
        return card
    }

    private fun buildServerCard(): View {
        val card = card()
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            section("SERVER"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        editConfigButton = smallButton("Edit") { setConfigExpanded(!configExpanded) }
        header.addView(editConfigButton)
        card.addView(header)

        serverName = TextView(this).apply {
            text = "No config yet"
            textSize = 18f
            setTextColor(cText)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, dp(3), 0, 0)
        }
        serverMeta = TextView(this).apply {
            text = "Tap Edit to paste the Rakhsh entry config."
            textSize = 11.5f
            setTextColor(cMuted)
            setPadding(0, dp(4), 0, 0)
        }
        card.addView(serverName)
        card.addView(serverMeta)

        configContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        configEdit = EditText(this).apply {
            hint = "Paste the entry config here"
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            gravity = Gravity.TOP or Gravity.START
            minLines = 9
            maxLines = 16
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(cText)
            setHintTextColor(cMuted)
            background = box(cInput, 12f, cStroke, 1f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            if (configFile.exists()) setText(configFile.readText())
        }
        configContainer.addView(configEdit, lp(top = 10))

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val importBtn = smallButton("Import file") { importConfig() }
        val pasteBtn = smallButton("Paste") { pasteConfig() }
        buttons.addView(
            importBtn,
            LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(5) }
        )
        buttons.addView(
            pasteBtn,
            LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(5) }
        )
        configContainer.addView(buttons, lp(top = 10))
        configContainer.addView(hintText("Must contain a mixed inbound on 127.0.0.1:1080."))
        card.addView(configContainer, lp(top = 4))

        refreshServerSummary()
        setConfigExpanded(configEdit.text.isBlank())
        return card
    }

    private fun setConfigExpanded(expanded: Boolean) {
        configExpanded = expanded
        configContainer.visibility = if (expanded) View.VISIBLE else View.GONE
        editConfigButton.text = if (expanded) "Done" else "Edit"
        if (!expanded) refreshServerSummary()
    }

    private fun refreshServerSummary() {
        val text = if (::configEdit.isInitialized) configEdit.text.toString() else ""
        if (text.isBlank()) {
            serverName.text = "No config yet"
            serverMeta.text = "Tap Edit to paste the Rakhsh entry config."
            return
        }
        val tunnel = Regex("""(?m)^\s*tunnel_connect\s*=\s*["']([^"']+)["']""")
            .find(text)?.groupValues?.get(1)
        val peer = Regex("""(?m)^\s*connect\s*=\s*["']([^"']+)["']""")
            .find(text)?.groupValues?.get(1)
        val address = tunnel ?: peer
        if (address.isNullOrBlank()) {
            serverName.text = "Config loaded"
            serverMeta.text = "Tap Edit to inspect the TOML."
            return
        }
        val role = Regex("""(?m)^\s*role\s*=\s*["']([^"']+)["']""")
            .find(text)?.groupValues?.get(1)
        val carrier = Regex("""(?m)^\s*carrier\s*=\s*["']([^"']+)["']""")
            .find(text)?.groupValues?.get(1)
        val meta = listOfNotNull(role, carrier).joinToString(" · ")
        serverName.text = address
        serverMeta.text = meta.ifEmpty { "Rakhsh entry" }
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = box(cCard, 20f, cStroke, 1f)
        setPadding(dp(18), dp(16), dp(18), dp(16))
    }

    private fun addSwitch(
        parent: LinearLayout,
        title: String,
        subtitle: String,
        checked: Boolean
    ): Switch {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(2))
        }
        val labels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        labels.addView(
            TextView(this).apply {
                text = title
                textSize = 14f
                setTextColor(cText)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
        )
        labels.addView(
            TextView(this).apply {
                text = subtitle
                textSize = 11.5f
                setTextColor(cMuted)
                setLineSpacing(dp(2).toFloat(), 1f)
            }
        )
        val sw = Switch(this).apply {
            isChecked = checked
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(cAccent, cGray)
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Color.parseColor("#2E6B4C"), Color.parseColor("#2A3340"))
            )
        }
        row.addView(labels)
        row.addView(sw)
        parent.addView(row)
        return sw
    }

    private fun section(title: String): TextView = TextView(this).apply {
        text = title
        textSize = 11f
        letterSpacing = 0.12f
        setTextColor(cMuted)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(0, 0, 0, dp(2))
    }

    private fun fieldLabel(title: String): TextView = TextView(this).apply {
        text = title
        textSize = 14f
        setTextColor(cText)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun hintText(title: String): TextView = TextView(this).apply {
        text = title
        textSize = 11.5f
        setTextColor(cMuted)
        setLineSpacing(dp(2).toFloat(), 1f)
        setPadding(0, dp(5), 0, 0)
    }

    private fun divider(): View = View(this).apply { setBackgroundColor(cStroke) }

    private fun smallButton(title: String, click: () -> Unit): Button = Button(this).apply {
        text = title
        isAllCaps = false
        textSize = 13f
        minHeight = 0
        minimumHeight = 0
        stateListAnimator = null
        setTextColor(cText)
        background = box(cInput, 14f, cStroke, 1f)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        setOnClickListener { click() }
    }

    private fun applyConnectStyle(connected: Boolean, busy: Boolean) {
        connectButton.text = when {
            connected -> "DISCONNECT"
            busy -> "CANCEL"
            else -> "CONNECT"
        }
        when {
            connected -> {
                connectButton.setTextColor(cRed)
                connectButton.background = box(Color.parseColor("#1A1013"), 26f, cRed, 1.5f)
            }
            busy -> {
                connectButton.setTextColor(cMuted)
                connectButton.background = box(cCard, 26f, cStroke, 1f)
            }
            else -> {
                connectButton.setTextColor(cAccentInk)
                connectButton.background = box(cAccent, 26f)
            }
        }
    }

    // --------------------------------------------------------------- state

    private fun render() {
        val status = VpnState.status
        statusText.text = status
        statusText.setTextColor(if (status.startsWith("Error")) cRed else cText)
        statusDot.background = oval(
            when {
                VpnState.connected -> cAccent
                VpnState.busy -> cAmber
                status.startsWith("Error") -> cRed
                else -> cGray
            }
        )
        val ping = VpnState.pingMs
        when {
            VpnState.connected && ping != null -> {
                pingChip.text = "$ping ms"
                pingChip.setTextColor(cAccent)
            }
            VpnState.connected || VpnState.busy -> {
                pingChip.text = "…"
                pingChip.setTextColor(cMuted)
            }
            else -> {
                pingChip.text = "—"
                pingChip.setTextColor(cMuted)
            }
        }
        if (lastConnected != VpnState.connected || lastBusy != VpnState.busy) {
            lastConnected = VpnState.connected
            lastBusy = VpnState.busy
            applyConnectStyle(VpnState.connected, VpnState.busy)
        }
    }

    // ------------------------------------------------------------- actions

    private fun connect() {
        val text = configEdit.text.toString().trim()
        if (text.isEmpty()) {
            toast("Paste or import the entry config first")
            return
        }
        if (!text.contains("127.0.0.1:1080")) {
            toast("Config needs a mixed inbound on 127.0.0.1:1080")
            return
        }
        val current = Prefs.load(this)
        val settings = current.copy(
            dns = dnsField.text.toString().trim().ifEmpty { Prefs.DEFAULT_DNS },
            mtu = mtuField.text.toString().toIntOrNull()?.coerceIn(1280, 9000) ?: Prefs.DEFAULT_MTU,
            ipv6 = ipv6Switch.isChecked,
            bypassLan = bypassSwitch?.isChecked ?: false
        )
        if (settings.splitMode == Settings.MODE_ONLY && settings.splitApps.isEmpty()) {
            toast("Select at least one app for per-app proxy")
            return
        }
        Prefs.save(this, settings)
        configFile.writeText(text + "\n")
        if (configExpanded) setConfigExpanded(false)

        val prep = VpnService.prepare(this)
        if (prep != null) {
            startActivityForResult(prep, REQ_VPN)
        } else {
            startVpnService()
        }
    }

    private fun startVpnService() {
        val intent = Intent(this, RakhshVpnService::class.java)
            .putExtra(RakhshVpnService.EXTRA_CONFIG, configFile.absolutePath)
        startForegroundService(intent)
    }

    private fun disconnect() {
        VpnState.set("Disconnecting…")
        VpnState.markBusy(true)
        startService(
            Intent(this, RakhshVpnService::class.java)
                .setAction(RakhshVpnService.ACTION_STOP)
        )
    }

    private fun importConfig() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, REQ_IMPORT)
    }

    private fun pasteConfig() {
        val manager = getSystemService(ClipboardManager::class.java)
        val clip = manager?.primaryClip
        if (clip == null || clip.itemCount == 0) {
            toast("Clipboard is empty")
            return
        }
        val text = clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
        if (text.isBlank()) {
            toast("Clipboard is empty")
            return
        }
        configEdit.setText(text)
        toast("Pasted")
    }

    private fun showSplitDialog() {
        val current = Prefs.load(this)
        val modes = arrayOf<CharSequence>("All apps", "Only selected apps", "All apps except selected")
        var chosen = when (current.splitMode) {
            Settings.MODE_ONLY -> 1
            Settings.MODE_EXCLUDE -> 2
            else -> 0
        }
        AlertDialog.Builder(this)
            .setTitle("Per-app proxy")
            .setSingleChoiceItems(modes, chosen) { _, which -> chosen = which }
            .setPositiveButton("Continue") { _, _ ->
                when (chosen) {
                    0 -> {
                        Prefs.save(this, current.copy(splitMode = Settings.MODE_ALL))
                        updateSplitLabel()
                    }
                    1 -> pickApps(Settings.MODE_ONLY, current)
                    else -> pickApps(Settings.MODE_EXCLUDE, current)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickApps(mode: String, current: Settings) {
        toast("Loading apps…")
        thread(name = "rakhsh-app-list") {
            val apps = loadLaunchableApps()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (apps.isEmpty()) {
                    toast("No launchable apps found")
                    return@runOnUiThread
                }
                val labels = Array<CharSequence>(apps.size) { apps[it].label }
                val selected = BooleanArray(apps.size) { apps[it].pkg in current.splitApps }
                AlertDialog.Builder(this)
                    .setTitle(
                        if (mode == Settings.MODE_ONLY) "Apps that use the VPN"
                        else "Apps that bypass the VPN"
                    )
                    .setMultiChoiceItems(labels, selected) { _, index, value ->
                        selected[index] = value
                    }
                    .setPositiveButton("Save") { _, _ ->
                        val picked = apps.filterIndexed { index, _ -> selected[index] }
                            .map { it.pkg }
                            .toSet()
                        if (mode == Settings.MODE_ONLY && picked.isEmpty()) {
                            toast("Select at least one app")
                        } else {
                            Prefs.save(this, current.copy(splitMode = mode, splitApps = picked))
                            updateSplitLabel()
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }
    }

    private fun updateSplitLabel() {
        splitLabel.text = Prefs.splitLabel(this)
    }

    private fun loadLaunchableApps(): List<AppEntry> {
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(launcher, 0)
            .asSequence()
            .mapNotNull { it.activityInfo?.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != packageName }
            .map { AppEntry(it.packageName, pm.getApplicationLabel(it).toString()) }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    // ------------------------------------------------------------- helpers

    private fun lp(
        width: Int = ViewGroup.LayoutParams.MATCH_PARENT,
        height: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
        top: Int = 0,
        bottom: Int = 0,
        start: Int = 0,
        end: Int = 0
    ): LinearLayout.LayoutParams = LinearLayout.LayoutParams(width, height).apply {
        topMargin = top
        bottomMargin = bottom
        marginStart = start
        marginEnd = end
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun dpf(value: Float): Float = value * resources.displayMetrics.density

    private fun box(fill: Int, radiusDp: Float, stroke: Int? = null, strokeDp: Float = 0f) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpf(radiusDp)
            setColor(fill)
            if (stroke != null) {
                setStroke(dpf(strokeDp).toInt().coerceAtLeast(1), stroke)
            }
        }

    private fun oval(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_VPN -> {
                if (resultCode == RESULT_OK) {
                    startVpnService()
                } else {
                    VpnState.set("VPN permission denied")
                    VpnState.markBusy(false)
                }
            }
            REQ_IMPORT -> {
                if (resultCode == RESULT_OK) {
                    data?.data?.let { uri ->
                        try {
                            contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                                configEdit.setText(reader.readText())
                            }
                            toast("Config imported")
                        } catch (e: Exception) {
                            toast("Import failed: ${e.message}")
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(poll)
        render()
        handler.post(poll)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(poll)
    }

    private data class AppEntry(val pkg: String, val label: String)

    companion object {
        private const val REQ_VPN = 1
        private const val REQ_IMPORT = 2
        private const val REQ_NOTIF = 3
    }
}
