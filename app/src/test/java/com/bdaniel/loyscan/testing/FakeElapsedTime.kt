package com.bdaniel.loyscan.testing

import com.bdaniel.loyscan.di.ElapsedTimeModule
import com.bdaniel.loyscan.lock.ElapsedTime
import dagger.Module
import dagger.Provides
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton

/** [ElapsedTime] that moves only when the test calls [advance] (#20). One singleton in `@HiltAndroidTest`s. */
@Singleton
class FakeElapsedTime @Inject constructor() : ElapsedTime {

    private var now: Duration = Duration.ofHours(1)

    override fun now(): Duration = now

    fun advance(by: Duration) {
        now += by
    }
}

/** In `@HiltAndroidTest`s, the app lock times its time away with the one [FakeElapsedTime]. */
@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [ElapsedTimeModule::class])
object FakeElapsedTimeModule {

    @Provides
    fun provideElapsedTime(fake: FakeElapsedTime): ElapsedTime = fake
}
