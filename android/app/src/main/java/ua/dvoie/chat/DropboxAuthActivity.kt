package ua.dvoie.chat

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.dvoie.chat.data.BackupDest
import ua.dvoie.chat.data.Repo

/**
 * Сюди повертає браузер після входу в Dropbox (адреса db-<DROPBOX_KEY>://1/connect?code=…).
 * Міняємо код на токен і повертаємось у застосунок. Логіка — [BackupDest.Dropbox].
 */
class DropboxAuthActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val code = intent?.data?.getQueryParameter("code")
        val err = intent?.data?.getQueryParameter("error")
        if (code == null) {
            Toast.makeText(this, if (err != null) L("Dropbox: доступ не надано") else L("Dropbox не повернув код"), Toast.LENGTH_LONG).show()
            finish(); return
        }
        val app = applicationContext
        Repo.scope.launch {
            val r = runCatching { withContext(Dispatchers.IO) { BackupDest.Dropbox.finishAuth(app, code) } }
            withContext(Dispatchers.Main) {
                Toast.makeText(app, r.exceptionOrNull()?.let { ua.dvoie.chat.data.human(it, "dropbox") } ?: L("Dropbox підключено"), Toast.LENGTH_LONG).show()
            }
        }
        startActivity(android.content.Intent(this, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
}
