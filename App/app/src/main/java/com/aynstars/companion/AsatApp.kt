package com.aynstars.companion

import android.app.Application

/**
 * Runs before any other app code. Caps Kotlin's IO thread pool (default up to 64 threads) at 8:
 * JavaSteam's VZipUtil keeps an 8 MB unpack buffer per thread (ThreadLocal) and the depot
 * downloader unpacks on Dispatchers.IO, so a download spread over all 64 threads can fill the
 * heap (OutOfMemoryError in Omori Dual Space, 2026-12-22). Read once, when Dispatchers.IO is first
 * used: so it must be set here, first.
 */
class AsatApp : Application() {
    override fun onCreate() {
        System.setProperty("kotlinx.coroutines.io.parallelism", "8")
        super.onCreate()
    }
}
