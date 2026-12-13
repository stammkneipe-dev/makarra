package dev.stammkneipe.makarra.wear

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

/**
 * Enough to compile and to prove the outbox exists on the watch (issue #168). The watch UI is
 * issue #169; this shows only that queued commands are stored locally.
 */
class WatchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val outbox = WatchOutbox.create(this)
        setContentView(
            TextView(this).apply {
                text = if (outbox.pending().isEmpty()) "Makarra" else "Makarra: ${outbox.pending().size}"
            },
        )
    }
}
