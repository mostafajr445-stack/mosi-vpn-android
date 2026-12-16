package com.rakhsh.vpn

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

class MainActivity : Activity() {

    private lateinit var configEdit: EditText
    private lateinit var statusText: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val configFile get() = File(filesDir, "entry.toml")

    private val poll = object : Runnable {
        override fun run() {
            statusText.text = "Status: ${VpnState.status}"
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        statusText = TextView(this).apply {
            text = "Status: ${VpnState.status}"
            textSize = 16f
        }
        configEdit = EditText(this).apply {
            hint = "Paste the entry config (TOML) here"
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            gravity = Gravity.TOP or Gravity.START
            minLines = 8
            if (configFile.exists()) setText(configFile.readText())
        }
        val importBtn = Button(this).apply { text = "Import .toml file" }
        val connectBtn = Button(this).apply { text = "Connect" }
        val disconnectBtn = Button(this).apply { text = "Disconnect" }
        val scroll = ScrollView(this).apply { addView(configEdit) }

        root.addView(statusText)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        root.addView(importBtn)
        root.addView(connectBtn)
        root.addView(disconnectBtn)
        setContentView(root)

        importBtn.setOnClickListener {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(i, REQ_IMPORT)
        }
        connectBtn.setOnClickListener { connect() }
        disconnectBtn.setOnClickListener {
            startService(
                Intent(this, RakhshVpnService::class.java)
                    .setAction(RakhshVpnService.ACTION_STOP)
            )
            VpnState.set("Disconnected")
        }
    }

    private fun connect() {
        val text = configEdit.text.toString()
        if (text.isBlank()) {
            statusText.text = "Status: paste a config first"
            return
        }
        configFile.writeText(text)
        val prep = VpnService.prepare(this)
        if (prep != null) {
            startActivityForResult(prep, REQ_VPN)
        } else {
            startVpnService()
        }
    }

    private fun startVpnService() {
        val i = Intent(this, RakhshVpnService::class.java)
            .putExtra(RakhshVpnService.EXTRA_CONFIG, configFile.absolutePath)
        startForegroundService(i)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_VPN -> {
                if (resultCode == RESULT_OK) {
                    startVpnService()
                } else {
                    statusText.text = "Status: VPN permission denied"
                }
            }
            REQ_IMPORT -> {
                if (resultCode == RESULT_OK) {
                    data?.data?.let { uri ->
                        try {
                            contentResolver.openInputStream(uri)?.bufferedReader()?.use { r ->
                                configEdit.setText(r.readText())
                            }
                        } catch (e: Exception) {
                            statusText.text = "Import failed: ${e.message}"
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(poll)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(poll)
    }

    companion object {
        private const val REQ_VPN = 1
        private const val REQ_IMPORT = 2
    }
}
