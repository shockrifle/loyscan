package com.bdaniel.loyscan.di

import com.bdaniel.loyscan.lock.ElapsedTime
import com.bdaniel.loyscan.lock.SystemElapsedTime
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
interface ElapsedTimeModule {

    @Binds
    fun bindElapsedTime(time: SystemElapsedTime): ElapsedTime
}
