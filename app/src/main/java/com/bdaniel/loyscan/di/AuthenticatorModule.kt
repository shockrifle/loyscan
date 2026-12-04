package com.bdaniel.loyscan.di

import android.app.Activity
import androidx.fragment.app.FragmentActivity
import com.bdaniel.loyscan.lock.Authenticator
import com.bdaniel.loyscan.lock.BiometricAuthenticator
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityComponent
import dagger.hilt.android.scopes.ActivityScoped

/** The app lock's [Authenticator] (#20): the phone's biometric prompt over the activity, which is a FragmentActivity. */
@Module
@InstallIn(ActivityComponent::class)
object AuthenticatorModule {

    @Provides
    @ActivityScoped
    fun provideAuthenticator(activity: Activity): Authenticator = BiometricAuthenticator(activity as FragmentActivity)
}
