package com.example

import android.app.Application
import android.util.Log
import com.google.firebase.FirebaseApp

/** Initializes the default Firebase app at process startup, before any Firebase SDK use. */
class ShinaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            if (FirebaseApp.getApps(this).isEmpty()) {
                val initialized = FirebaseApp.initializeApp(this)
                if (initialized == null) {
                    Log.e(TAG, "Firebase default app was not created. Check google-services.json and applicationId.")
                } else {
                    Log.i(TAG, "Firebase default app initialized.")
                }
            }
        } catch (error: Exception) {
            Log.e(TAG, "Firebase initialization failed at application startup.", error)
        }
    }

    companion object {
        private const val TAG = "ShinaApplication"
    }
}
