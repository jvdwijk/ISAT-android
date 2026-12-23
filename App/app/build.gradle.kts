import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// nwcompat (MIT, copied from Omori-DS's submodule into vendor/nwcompat) is prebuilt in
// vendor/nwcompat/dist (tools/build-nwcompat.sh). Its files are served from APK assets; we
// never edit them.
val nwcompatDir = rootProject.file("../vendor/nwcompat")
val nwcompatAssets = layout.buildDirectory.dir("generated/nwcompat-assets")

val copyNwcompat by tasks.registering(Sync::class) {
    from(nwcompatDir) {
        include("nwcompat.js", "nwcompat.css")
    }
    from(nwcompatDir.resolve("dist")) {
        include("bundle.js")
    }
    // nwcompat's achievement list (names, descriptions): the fallback list before Steam sign-in.
    from(nwcompatDir.resolve("node/achievements.js")) {
        into("asat")
        rename { "nwcompat-achievements.js" }
    }
    from(nwcompatDir.resolve("nwcompat-loader-main.js")) {
        into("js")
        rename { "main.js" }
    }
    into(nwcompatAssets)
    doFirst {
        check(nwcompatDir.resolve("dist/bundle.js").exists()) {
            "vendor/nwcompat/dist/bundle.js missing — run tools/build-nwcompat.sh first"
        }
    }
}

android {
    namespace = "com.aynstars.companion"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.aynstars.companion"
        minSdk = 30
        targetSdk = 34
        versionCode = 63
        versionName = "0.1.34"
    }

    // One key for every build (debug included), so GitHub releases and builds from this PC
    // install over each other and the in-app updater (Updater.kt) can replace either. The key
    // lives outside the repo; App/keystore.properties (git-ignored) points to it. Without that
    // file (someone else building from source) Gradle's own debug key is used.
    val keyProps = rootProject.file("keystore.properties").takeIf { it.isFile }?.let { f ->
        Properties().apply { f.inputStream().use { load(it) } }
    }
    signingConfigs {
        if (keyProps != null) create("release") {
            storeFile = file(keyProps.getProperty("storeFile"))
            storePassword = keyProps.getProperty("storePassword")
            keyAlias = keyProps.getProperty("keyAlias")
            keyPassword = keyProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keyProps != null) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            if (keyProps != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    sourceSets["main"].assets.srcDir(nwcompatAssets)

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    // JavaSteam's dependencies ship the same license/version files.
    packaging {
        resources {
            excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES", "META-INF/INDEX.LIST", "META-INF/versions/**")
            pickFirsts += setOf("META-INF/*.kotlin_module")
        }
    }
}

tasks.named("preBuild") { dependsOn(copyNwcompat) }

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation("androidx.savedstate:savedstate-ktx:1.2.1")

    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")

    // Steam sign-in + achievements (same versions as Omori Dual Space: 1.5.0 is the last
    // JavaSteam built with Kotlin 1.9). protobuf: JavaSteam lists it as runtime only, our code
    // uses its message types. spongycastle: JavaSteam's CryptoHelper needs it on Android.
    implementation("in.dragonbra:javasteam:1.5.0")
    implementation("com.google.protobuf:protobuf-java:4.26.1")
    implementation("com.madgag.spongycastle:prov:1.58.0.0")
    // QR code for the Steam sign-in.
    implementation("com.google.zxing:core:3.5.3")
}
