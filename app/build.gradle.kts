import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.deathknell.vellumnovel"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.deathknell.vellumnovel"
        minSdk = 26
        targetSdk = 35
        versionCode = 16
        versionName = "2.5.2"
        buildConfigField("boolean", "TEST_APP", "false")
        // Where the app looks for a newer version of itself. ci/app-update.sh points it at a page of its own.
        val releases = providers.gradleProperty("vellum.updates").orNull
        buildConfigField("String", "UPDATE_FEED", "\"${releases?.plus("/latest") ?: "https://api.github.com/repos/DeathKnell837/VellumNovel/releases/latest"}\"")
        buildConfigField("String", "UPDATE_FILES", "\"${releases?.plus("/") ?: "https://github.com/DeathKnell837/VellumNovel/releases/download/"}\"")
        providers.gradleProperty("vellum.version").orNull?.let { versionName = it; versionCode = it.replace(".", "").toInt() }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    val keystorePath = System.getenv("VELLUM_KEYSTORE_PATH")
    val storePasswordEnv = System.getenv("VELLUM_STORE_PASSWORD")
    val keyAliasEnv = System.getenv("VELLUM_KEY_ALIAS")
    val keyPasswordEnv = System.getenv("VELLUM_KEY_PASSWORD")
    val keystoreFile = keystorePath?.let { File(it) }?.takeIf { it.exists() }
    val hasReleaseSigning = keystoreFile != null && !storePasswordEnv.isNullOrEmpty()

    signingConfigs {
        // Public key for the test app only, so one test build can update another.
        create("testApp") {
            storeFile = file("test-app-key.p12")
            storePassword = "testapp"
            keyAlias = "testapp"
            keyPassword = "testapp"
        }
        if (hasReleaseSigning) {
            create("release") {
                storeFile = keystoreFile
                storePassword = storePasswordEnv
                keyAlias = keyAliasEnv ?: "vellumnovel"
                keyPassword = keyPasswordEnv ?: storePasswordEnv
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
            applicationIdSuffix = ""
            isDebuggable = true
        }
        // Test app. It installs beside the real one under its own id and keeps its own
        // library, and it may not delete files on the phone (BuildConfig.TEST_APP).
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
            signingConfig = signingConfigs.getByName("testApp")
            matchingFallbacks += "release"
            buildConfigField("boolean", "TEST_APP", "true")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi"
        )
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            val capture = System.getProperty("vellum.captureScreenshots") == "true"
            it.systemProperty("vellum.captureScreenshots", capture.toString())
            // Asks the real sites. Only by hand: -Dvellum.live=true --tests '*LiveSitesCheck*'
            val live = System.getProperty("vellum.live") == "true"
            it.systemProperty("vellum.live", live.toString())
            if (live) it.testLogging.showStandardStreams = true else it.exclude("**/*LiveSitesCheck*")
            if (!capture) {
                it.exclude("**/*Pictures*", "**/*PhoneTest*")
            }
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

// Tests run on a computer, which needs the engine built for computers.
configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }.configureEach {
    exclude(group = "io.github.dokar3", module = "quickjs-kt-android")
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.02.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    testImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.6")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // Room persistence
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    // DataStore & WorkManager & Palette
    implementation("androidx.datastore:datastore-preferences:1.1.2")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.palette:palette-ktx:1.0.0")

    // Networking, HTML parsing, images, serialization, coroutines
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("io.coil-kt:coil-compose:2.7.0")

    // The anime and film player
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // The script engine for added plugins. Only :jsengine talks to it, and it uses the app's own Kotlin
    // libraries (see SpillingKt.java there) instead of bringing newer ones along.
    implementation(project(":jsengine"))
    runtimeOnly("io.github.dokar3:quickjs-kt-android:1.1.5") {
        exclude(group = "org.jetbrains.kotlin")
        exclude(group = "org.jetbrains.kotlinx")
    }
    testRuntimeOnly("io.github.dokar3:quickjs-kt-jvm:1.1.5") {
        exclude(group = "org.jetbrains.kotlin")
        exclude(group = "org.jetbrains.kotlinx")
    }

    // Unit testing & headless Compose screenshot capture
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test.ext:junit:1.2.1")

    // Tests of the in-app web page, which only exists on a phone
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
