package dev.anurag.tuck

import android.app.Activity
import android.app.Application
import android.content.Intent
import com.clerk.api.Clerk
import com.clerk.api.network.serialization.successOrNull
import com.clerk.api.session.GetTokenOptions
import com.clerk.api.session.fetchToken
import java.io.IOException
import java.net.ConnectException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

class ClerkApplication : Application(), Notes.AccountHost {
    private val profile by lazy { getSharedPreferences("account", MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        Clerk.initialize(this, publishableKey = getString(R.string.clerk_publishable_key))
        SyncJob.wire = Notion.Transport { method, path, book, body ->
            runBlocking {
                val owner = book.substringBefore(':')
                val payload = JSONObject().put("action", "request")
                    .put("parent", book.substringAfter(':')).put("method", method).put("path", path)
                if (body != null) payload.put("body", body.decodeToString())
                // Outlast Notion's own 60 seconds, so that a slow write has ended before its page is read again.
                val reply = request(owner, payload, 70000)
                // Notion also answers 409 when two writes collide. Only this body means the account is not connected.
                if (reply.code == 409 && reply.body.contains("\"connected\":false")) Notion.Reply(401, "") else reply
            }
        }
    }

    override fun account(activity: Activity) {
        activity.startActivity(Intent(activity, AccountActivity::class.java))
    }

    override fun notebook(): String {
        val book = profile.getString("book", "").orEmpty()
        // Clerk only knows the user after a network call. Until then, offline and in background sync, keep the chosen notebook.
        val user = Clerk.user?.id ?: return book
        return if (user == book.substringBefore(':')) book else ""
    }

    fun select(book: String) {
        if (!profile.edit().putString("book", book).commit()) throw IOException()
    }

    internal suspend fun request(owner: String, payload: JSONObject, wait: Int = 25000): Notion.Reply = withContext(Dispatchers.IO) {
        // ConnectException tells sync that nothing left the phone.
        if (withTimeoutOrNull(12000) { Clerk.isInitialized.first { it } } != true) throw ConnectException()
        val session = Clerk.session
        if (session == null || Clerk.user?.id != owner) return@withContext Notion.Reply(401, "")
        val jwt = session.fetchToken(GetTokenOptions(template = "convex")).successOrNull()?.jwt
            ?: throw ConnectException()
        val connection = URL("https://valuable-cobra-830.convex.site/tuck").openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = wait
            connection.requestMethod = "POST"
            connection.setRequestProperty("Authorization", "Bearer $jwt")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.doOutput = true
            connection.outputStream.use { it.write(payload.toString().encodeToByteArray()) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val result = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            Notion.Reply(status, result)
        } finally {
            connection.disconnect()
        }
    }
}
