package dev.anurag.tuck

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.clerk.api.Clerk
import com.clerk.api.network.serialization.successOrNull
import com.clerk.ui.auth.AuthView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class AccountActivity : ComponentActivity() {
    private val app get() = application as ClerkApplication

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xffff8873))) {
                Surface(Modifier.fillMaxSize()) {
                    val ready by Clerk.isInitialized.collectAsState()
                    val failure by Clerk.initializationError.collectAsState()
                    val user by Clerk.userFlow.collectAsState()
                    Column(Modifier.safeDrawingPadding().imePadding()) {
                        TextButton(onClick = { finish() }) { Text("‹  Back to Tuck") }
                        when {
                            !ready && failure != null -> Text("Sign-in unavailable. Check your connection and try again.", Modifier.padding(24.dp))
                            !ready -> LinearProgressIndicator(Modifier.fillMaxWidth())
                            user == null -> AuthView()
                            else -> key(user!!.id) { Account(user!!.id, user!!.primaryEmailAddress?.emailAddress.orEmpty()) }
                        }
                    }
                }
            }
        }
    }

    private suspend fun open(book: String) {
        withContext(Dispatchers.IO) {
            if (book.isNotEmpty()) {
                val previous = app.notebook()
                app.select(book)
                try {
                    Notes.get(app).configure(book.substringAfter(':'), book)
                } catch (e: Exception) {
                    app.select(previous)
                    throw e
                }
            } else app.select("")
        }
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    @Composable
    private fun Account(owner: String, email: String) {
        var busy by remember { mutableStateOf(false) }
        var message by remember { mutableStateOf("") }
        var linked by remember { mutableStateOf<String?>(null) }
        var page by remember { mutableStateOf("") }
        var secret by remember { mutableStateOf("") }
        var disconnect by remember { mutableStateOf(false) }
        val scope = lifecycleScope
        fun runAction(block: suspend () -> Unit) {
            if (busy) return
            busy = true
            message = ""
            scope.launch {
                try { block() }
                catch (_: Exception) { message = "Could not reach Tuck. Check your connection and retry." }
                finally { busy = false }
            }
        }
        suspend fun update(payload: JSONObject) {
            val response = app.request(owner, payload)
            if (response.code != 200) {
                message = "Connection failed. Check your sign-in, page access and token."
                return
            }
            linked = JSONObject(response.body).optString("parent", "")
            secret = ""
        }
        fun refresh() = runAction { update(JSONObject().put("action", "status")) }
        val importer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == RESULT_FIRST_USER) message = "No usable connection in Tuck."
            if (result.resultCode == RESULT_OK && data != null && linked == "" && Clerk.user?.id == owner) {
                val parent = data.getStringExtra("parent") ?: return@rememberLauncherForActivityResult
                val token = data.getStringExtra("token") ?: return@rememberLauncherForActivityResult
                data.removeExtra("token")
                runAction { update(JSONObject().put("action", "connect").put("parent", parent).put("token", token)) }
            }
        }
        LaunchedEffect(owner) { refresh() }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Account & Notion", style = MaterialTheme.typography.headlineMedium)
            Text(email)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)
            if (linked == "") {
                if (email.isNotBlank() && TransferActivity.trusted(packageManager, "dev.anurag.tuck")) {
                    Button(enabled = !busy, onClick = {
                        try {
                            importer.launch(Intent().setClassName("dev.anurag.tuck", "dev.anurag.tuck.TransferActivity").putExtra("email", email))
                        } catch (_: android.content.ActivityNotFoundException) {
                            message = "Update the original Tuck app to import its connection."
                        }
                    }) { Text("Use connection from Tuck") }
                }
                Text("Connect the parent page shared with your dedicated Notion integration. Tuck encrypts the token on Convex.")
                OutlinedTextField(page, { page = it }, label = { Text("Parent page URL or ID") }, singleLine = true)
                OutlinedTextField(secret, { secret = it }, label = { Text("Notion connection token") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation())
                Button(enabled = !busy && secret.isNotBlank() && Notion.pageId(page).isNotEmpty(), onClick = {
                    runAction { update(JSONObject().put("action", "connect").put("parent", Notion.pageId(page)).put("token", secret.trim())) }
                }) { Text("Connect Notion") }
            }
            if (!linked.isNullOrEmpty()) {
                Text("Your web notebook is connected. Guest notes and drafts stay separate on this device.")
                Button(enabled = !busy, onClick = { runAction { open("$owner:$linked") } }) { Text("Open synced notes") }
            }
            if (!linked.isNullOrEmpty()) TextButton(enabled = !busy, onClick = { disconnect = true }) { Text("Disconnect Notion") }
            if (disconnect) AlertDialog(
                onDismissRequest = { disconnect = false },
                title = { Text("Disconnect Notion?") },
                text = { Text("This stops sync for this account on all devices. Your pages stay in Notion.") },
                dismissButton = { TextButton(onClick = { disconnect = false }) { Text("Cancel") } },
                confirmButton = {
                    TextButton(onClick = {
                        disconnect = false
                        runAction {
                            update(JSONObject().put("action", "disconnect"))
                            if (linked == "") open("")
                        }
                    }) { Text("Disconnect") }
                }
            )
            TextButton(enabled = !busy, onClick = { refresh() }) { Text("Refresh connection") }
            if (app.notebook().isNotEmpty()) TextButton(enabled = !busy, onClick = { runAction { open("") } }) { Text("Switch to guest notes") }
            TextButton(enabled = !busy, onClick = {
                runAction {
                    if (Clerk.auth.signOut().successOrNull() != null) open("")
                    else message = "Sign-out failed. Try again."
                }
            }) { Text("Sign out") }
        }
    }
}
