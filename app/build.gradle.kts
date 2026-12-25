plugins { id("com.android.application") }

android {
    namespace = "eu.pbg4444.archivetoopen"
    compileSdk = 37
    enableKotlin = false    // Java only: keeps the 2 MB Kotlin standard library out of the APK

    defaultConfig {
        applicationId = "eu.pbg4444.archivetoopen"
        minSdk = 31
        targetSdk = 37
        versionCode = 2
        versionName = "1.1.0"
    }
    // Stable signing key: when KEYSTORE_FILE (+ KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD) are set
    // the release APK is signed with it, so new builds install over old ones.
    // Without them it falls back to the debug key.
    val ksFile = System.getenv("KEYSTORE_FILE")
    if (!ksFile.isNullOrEmpty() && file(ksFile).exists()) {
        signingConfigs {
            create("release") {
                storeFile = file(ksFile)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { abortOnError = false; checkReleaseBuilds = false }
}

tasks.withType<JavaCompile>().configureEach { options.encoding = "UTF-8" }

dependencies {
    compileOnly(project(":libxposed-api"))
    compileOnly("androidx.annotation:annotation:1.9.1")
}
