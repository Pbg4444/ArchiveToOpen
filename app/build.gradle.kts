plugins { id("com.android.application") }

android {
    namespace = "eu.pbg4444.archivetoopen"
    compileSdk = 37

    defaultConfig {
        applicationId = "eu.pbg4444.archivetoopen"
        minSdk = 31
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            // Signed with the debug key so the APK installs straight from a file manager.
            signingConfig = signingConfigs.getByName("debug")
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
