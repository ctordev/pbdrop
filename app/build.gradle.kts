import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing configuration, loaded from an untracked keystore.properties.
// Lookup order: PBDROP_KEYSTORE_PROPS environment variable (absolute path),
// then keystore.properties in the repository root. When absent, release
// builds stay unsigned.
val keystorePropsFile = System.getenv("PBDROP_KEYSTORE_PROPS")
    ?.let { file(it) }
    ?: rootProject.file("keystore.properties")
val hasReleaseKeystore = keystorePropsFile.isFile

android {
    namespace = "org.pbdrop.android"
    compileSdk = 34

    defaultConfig {
        applicationId = "org.pbdrop.android"
        minSdk = 21
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                val props = Properties()
                keystorePropsFile.inputStream().use { props.load(it) }
                val propsDir = keystorePropsFile.parentFile
                    ?: error("keystore.properties has no directory")
                // storeFile is resolved relative to the properties file, so the
                // same config works on the host and inside the build container.
                storeFile = propsDir.resolve(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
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
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.0")
    implementation("com.google.android.material:material:1.11.0")
    implementation("org.nanohttpd:nanohttpd:2.3.1")

    testImplementation("junit:junit:4.13.2")
}