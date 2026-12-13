package com.eyzflow.push.example

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.eyzflow.push.EYZFlowPush
import com.eyzflow.push.EYZFlowPushException
import com.eyzflow.push.EYZFlowPushPermission
import kotlinx.coroutines.launch

/** One screen with every call of the library. */
class MainActivity : ComponentActivity() {
    private lateinit var output: TextView
    private lateinit var consent: CheckBox
    private lateinit var permission: EYZFlowPushPermission

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permission = EYZFlowPushPermission.register(this) { granted ->
            log(if (granted) "Notifications allowed" else "Notifications not allowed")
        }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val token = EditText(this).apply {
            hint = "Viewer access token"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        consent = CheckBox(this).apply { text = "Get news and offers as notifications" }
        output = TextView(this)

        column.addView(token)
        column.addView(button("Sign in") {
            Session.accessToken = token.text.toString().trim().ifEmpty { null }
            log(if (Session.accessToken == null) "Signed out" else "Signed in")
        })
        column.addView(button("Allow notifications") { permission.request() })
        column.addView(consent)
        column.addView(button("Turn on push") { run("enable") { EYZFlowPush.enable(consent.isChecked).toString() } })
        column.addView(button("Save consent") { run("setConsent") { EYZFlowPush.setConsent(consent.isChecked).toString() } })
        column.addView(button("Show state") { run("state") { EYZFlowPush.state().toString() } })
        column.addView(button("Sign out") {
            run("disable") {
                EYZFlowPush.disable()
                Session.accessToken = null
                "Removed this device's token and signed out"
            }
        })
        column.addView(output)
        setContentView(ScrollView(this).apply { addView(column) })

        log("Device id ${EYZFlowPush.deviceId()}")
        lifecycleScope.launch {
            Session.lastOpen.collect { open -> if (open != null) log("Opened campaign ${open.campaignId} journey ${open.journeyId} step ${open.journeyStepId} link ${open.link}") }
        }
        EYZFlowPush.handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        EYZFlowPush.handleIntent(intent)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
    }

    private fun run(name: String, block: suspend () -> String) {
        lifecycleScope.launch {
            val result = try {
                block()
            } catch (e: EYZFlowPushException) {
                "${e.javaClass.simpleName}: ${e.message}"
            }
            log("$name: $result")
        }
    }

    private fun log(line: String) {
        output.append(line + "\n")
    }
}
