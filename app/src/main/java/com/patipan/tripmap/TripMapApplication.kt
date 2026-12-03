package com.patipan.tripmap

import android.app.Application
import com.patipan.tripmap.data.TripDatabase

class TripMapApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        MapsKey.apply(this)
    }

    val database by lazy { TripDatabase.create(this) }
}
