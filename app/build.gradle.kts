plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    // Screenshots of the real composables on the JVM: ./gradlew recordPaparazziDebug
    id("app.cash.paparazzi")
}

android {
    namespace = "dev.field.desk"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.field.desk"
        // 30: Context.getDisplay() and a settled SECONDARY_HOME (added in 29).
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
    }

    signingConfigs {
        // Same scheme as the rest of the kit: a stable key when FIELD_KEYSTORE_PATH
        // is set (CI secret), otherwise the debug key.
        create("field") {
            System.getenv("FIELD_KEYSTORE_PATH")?.let { path ->
                storeFile = file(path)
                storePassword = System.getenv("FIELD_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("FIELD_KEY_ALIAS")
                keyPassword = System.getenv("FIELD_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (System.getenv("FIELD_KEYSTORE_PATH") != null) {
                signingConfigs.getByName("field")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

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
}

dependencies {
    implementation(project(":field"))

    testImplementation("junit:junit:4.13.2")
}
