plugins {
    `java-library`
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    // The app adds the Android build of the same version, see app/build.gradle.kts.
    compileOnly("io.github.dokar3:quickjs-kt-jvm:1.1.5")
    compileOnly("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
}
