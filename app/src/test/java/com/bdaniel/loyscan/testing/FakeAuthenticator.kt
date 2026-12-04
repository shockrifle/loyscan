package com.bdaniel.loyscan.testing

import com.bdaniel.loyscan.di.AuthenticatorModule
import com.bdaniel.loyscan.lock.Authenticator
import dagger.Module
import dagger.Provides
import dagger.hilt.android.components.ActivityComponent
import dagger.hilt.testing.TestInstallIn
import javax.inject.Inject
import javax.inject.Singleton

/**
 * An [Authenticator] the test answers (#20). [able] is what [canAuthenticate] says; each prompt is kept in [requests]
 * until the test calls [answer]. In `@HiltAndroidTest`s it is one singleton every activity gets, so a test injects it.
 */
@Singleton
class FakeAuthenticator @Inject constructor() : Authenticator {

    var able = true

    /** Every prompt opened, oldest first. */
    val requests = mutableListOf<Request>()

    data class Request(val title: String, val onResult: (Boolean) -> Unit)

    override fun canAuthenticate() = able

    override fun authenticate(title: String, onResult: (Boolean) -> Unit) {
        requests += Request(title, onResult)
    }

    /** Answers the last prompt opened: [recognised] or cancelled. */
    fun answer(recognised: Boolean) = requests.last().onResult(recognised)
}

/** In `@HiltAndroidTest`s, every activity gets the one [FakeAuthenticator]. */
@Module
@TestInstallIn(components = [ActivityComponent::class], replaces = [AuthenticatorModule::class])
object FakeAuthenticatorModule {

    @Provides
    fun provideAuthenticator(fake: FakeAuthenticator): Authenticator = fake
}
