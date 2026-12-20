package app.bdaniel.loyscan.shortcuts

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import app.bdaniel.loyscan.openAppIntent
import app.bdaniel.loyscan.openCard
import app.bdaniel.loyscan.openCardIntent

/**
 * Where a launcher shortcut lands (#23). A launcher starts a shortcut's intent in a new, cleared task: aimed at
 * `MainActivity`, it would close a running LoyScan, losing what was open and locking it again. This activity takes that
 * start in a task of its own and hands the card on as a widget tap does, `SINGLE_TOP` in LoyScan's task, so a running
 * LoyScan opens it over its list (#213), and a closed one starts with it. Draws nothing, and closes at once.
 */
class OpenCardShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val card = intent.openCard()
        val next = if (card == null) openAppIntent(this) else openCardIntent(this, card.cardId, card.color)
        startActivity(next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
