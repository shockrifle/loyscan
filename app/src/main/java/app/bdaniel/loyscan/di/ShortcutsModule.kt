package app.bdaniel.loyscan.di

import app.bdaniel.loyscan.shortcuts.CardShortcutPublisher
import app.bdaniel.loyscan.shortcuts.ShortcutManagerCardShortcutPublisher
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** The launcher shortcuts (#23): Android's `ShortcutManager` behind the seam the updater is tested through. */
@Module
@InstallIn(SingletonComponent::class)
abstract class ShortcutsModule {

    @Binds
    abstract fun bindCardShortcutPublisher(impl: ShortcutManagerCardShortcutPublisher): CardShortcutPublisher
}
