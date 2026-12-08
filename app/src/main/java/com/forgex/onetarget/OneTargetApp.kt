package com.forgex.onetarget

import android.app.Application
import com.forgex.onetarget.data.AppRepository

class OneTargetApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppRepository.init(this)
    }
}
