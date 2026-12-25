plugins {
    id("com.android.application")
}

android {
    namespace = "dev.flowtest.resolver.harness"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }
    defaultConfig {
        applicationId = "dev.flowtest.resolver.native"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0-lab"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        buildConfig = false
    }
    signingConfigs {
        create("lab") {
            val store = System.getenv("RESOLVER_LAB_KEYSTORE")
            if (!store.isNullOrBlank() && file(store).exists()) {
                storeFile = file(store)
                storePassword = System.getenv("RESOLVER_LAB_STORE_PASS")
                keyAlias = System.getenv("RESOLVER_LAB_KEY_ALIAS")
                keyPassword = System.getenv("RESOLVER_LAB_KEY_PASS")
            }
        }
    }
    buildTypes {
        named("debug") {
            val store = System.getenv("RESOLVER_LAB_KEYSTORE")
            if (!store.isNullOrBlank() && file(store).exists()) {
                signingConfig = signingConfigs.getByName("lab")
            }
        }
    }
    sourceSets {
        getByName("main") {
            assets.srcDirs(rootDir.resolve("resolver-fixtures"))
        }
    }
}

configurations.configureEach {
    resolutionStrategy {
        force("androidx.annotation:annotation:1.10.0")
        force("androidx.annotation:annotation-experimental:1.5.1")
        force("androidx.exifinterface:exifinterface:1.4.2")
        force("androidx.lifecycle:lifecycle-common:2.11.0")
        force("androidx.tracing:tracing:1.3.0")
        force("com.google.errorprone:error_prone_annotations:2.36.0")
    }
}

dependencies {
    add("implementation", project(":resolver-native"))
    add("implementation", "org.jetbrains.kotlin:kotlin-stdlib:2.4.10")
    add("implementation", "org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    add("implementation", "org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    add("implementation", "androidx.media3:media3-exoplayer:1.11.0")
    add("implementation", "androidx.media3:media3-common:1.11.0")
    add("implementation", "androidx.media3:media3-datasource:1.11.0")
    add("implementation", "androidx.media3:media3-exoplayer-hls:1.11.0")
    add("implementation", "androidx.media3:media3-exoplayer-dash:1.11.0")
    add("androidTestImplementation", project(":resolver-native"))
    add("androidTestImplementation", "org.jetbrains.kotlin:kotlin-stdlib:2.4.10")
    add("androidTestImplementation", "androidx.media3:media3-exoplayer:1.11.0")
    add("androidTestImplementation", "androidx.media3:media3-common:1.11.0")
    add("androidTestImplementation", "androidx.test.ext:junit:1.3.0")
    add("androidTestImplementation", "androidx.test:core:1.7.0")
    add("androidTestImplementation", "androidx.test:runner:1.7.0")
}
