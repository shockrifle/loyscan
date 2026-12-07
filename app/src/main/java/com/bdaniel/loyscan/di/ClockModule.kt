package com.bdaniel.loyscan.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import java.time.ZoneId

@Module
@InstallIn(SingletonComponent::class)
object ClockModule {

    @Provides
    fun provideClock(): Clock = Clock.systemUTC()

    /** The phone's time zone, for what a screen says in calendar days (#292). The [Clock] stays UTC. */
    @Provides
    fun provideZone(): ZoneId = ZoneId.systemDefault()
}
