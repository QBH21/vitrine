package io.github.qbh21.vitrine

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The Settings and Sources panel on its own, see-through, over whatever is on screen: Vitrine's header
 * buttons open it, and so do the remote's Settings and Input keys while RemoteKeysService is on.
 * Pressing the same key again closes it; the other key switches page.
 */
class PanelActivity : ComponentActivity() {
    private var page by mutableStateOf(SETTINGS)
    private var opened by mutableIntStateOf(0)   // bumped when reopened on another page, to start that page fresh

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = intent.getStringExtra(PAGE) ?: SETTINGS
        setContent { PanelScreen(page, opened, onClose = ::finish) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val next = intent.getStringExtra(PAGE) ?: SETTINGS
        if (next == page) finish() else { page = next; opened++ }
    }

    companion object {
        const val SETTINGS = "settings"
        const val SOURCES = "sources"
        const val NETWORK = "network"
        private const val PAGE = "page"

        fun open(context: Context, page: String) {
            context.startActivity(
                Intent(context, PanelActivity::class.java).putExtra(PAGE, page)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }
    }
}
