// Kotlin 2.2 because JavaSteam 1.8.0 (+ its depot downloader) is built with Kotlin 2.2.21
// (same stack as Omori Dual Space; PLAN, in-app game download).
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.2.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21" apply false
}
