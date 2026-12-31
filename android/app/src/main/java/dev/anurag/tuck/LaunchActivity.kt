package dev.anurag.tuck

import android.content.Intent
import android.net.ConnectivityManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.clerk.api.Clerk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class LaunchActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        lifecycleScope.launch {
            val book = getSharedPreferences("account", MODE_PRIVATE).getString("book", "").orEmpty()
            if (book.isNotEmpty()) {
                val online = getSystemService(ConnectivityManager::class.java).activeNetwork != null
                if (online) withTimeoutOrNull(3000) { Clerk.userFlow.first { it != null } }
                if (Clerk.isInitialized.value && Clerk.user?.id != book.substringBefore(':')) {
                    startActivity(Intent(this@LaunchActivity, AccountActivity::class.java))
                    finish()
                    return@launch
                }
            }
            startActivity(Intent(this@LaunchActivity, MainActivity::class.java))
            finish()
        }
    }
}
