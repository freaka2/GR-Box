package io.github.freaka2.grbox

import android.app.Application

class GrBoxApplication : Application() {
    val session by lazy { CameraSession(this) }
}
