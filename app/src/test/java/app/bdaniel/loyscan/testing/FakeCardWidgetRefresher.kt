package app.bdaniel.loyscan.testing

import app.bdaniel.loyscan.widget.CardWidgetRefresher
import java.util.concurrent.atomic.AtomicInteger

/**
 * A fake [CardWidgetRefresher]: counts refreshes, says whether a widget is placed, can throw once. The count may be read
 * from another thread than the updater's.
 */
class FakeCardWidgetRefresher(@Volatile var hasWidget: Boolean = true) : CardWidgetRefresher {
    private val count = AtomicInteger()
    val refreshes: Int get() = count.get()

    @Volatile
    var failNextRefresh = false

    override suspend fun hasWidget() = hasWidget

    override suspend fun refresh() {
        if (failNextRefresh) { failNextRefresh = false; throw RuntimeException("boom") }
        count.incrementAndGet()
    }
}
