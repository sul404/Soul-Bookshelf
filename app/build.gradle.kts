import java.security.KeyStore
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Keep the published identity independent of Android Studio's disposable debug key.
val signingFolder = file(System.getProperty("user.home") + "/SoulBookshelf-Signing")
val signingKey = signingFolder.resolve("bookshelf.p12")
val signingPassword = signingFolder.resolve("signing-password.txt")

android {
    namespace = "com.example.myapplication"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "com.soul.pdf"
        minSdk = 24
        targetSdk = 36
        versionCode = 16
        versionName = "1.15"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (signingKey.isFile && signingPassword.isFile) {
            create("bookshelf") {
                storeFile = signingKey
                storeType = "PKCS12"
                keyAlias = "bookshelf"
                storePassword = signingPassword.readText().trim()
                keyPassword = storePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("bookshelf")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED", "--add-opens=java.base/java.util=ALL-UNNAMED",
                "--add-opens=java.base/java.io=ALL-UNNAMED", "--add-opens=java.base/java.net=ALL-UNNAMED",
                "--add-opens=java.base/java.security=ALL-UNNAMED", "--add-opens=java.base/java.text=ALL-UNNAMED",
                "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED", "--add-opens=java.desktop/java.awt.font=ALL-UNNAMED",
                "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED")
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    testImplementation(libs.junit)
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// Public clones can build unsigned APKs. A configured release key must match the published certificate.
val checkBookshelfKey by tasks.registering {
    doLast {
        if (signingKey.exists() || signingPassword.exists()) {
            val keys = KeyStore.getInstance("PKCS12")
            signingKey.inputStream().use { keys.load(it, signingPassword.readText().trim().toCharArray()) }
            val cert = keys.getCertificate("bookshelf") ?: error("Missing Bookshelf certificate")
            val fingerprint = MessageDigest.getInstance("SHA-256")
                .digest(cert.encoded).joinToString("") { "%02x".format(it) }
            check(fingerprint == "4965766e63876e92618faa820026b615037b7e37d878b010b6777a24f8cac19a") {
                "Wrong signing identity. Restore the original Bookshelf key."
            }
        }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(checkBookshelfKey) }
