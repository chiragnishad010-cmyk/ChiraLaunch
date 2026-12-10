import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

fun escapeBuildConfig(raw: String?): String {
    val clean = (raw ?: "").replace("\\", "\\\\").replace("\"", "\\\"")
    return "\"$clean\""
}

android {
    namespace = "com.chira.launch"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.chira.launch"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val azureClientId = System.getenv("AZURE_CLIENT_ID")
            ?: (project.findProperty("AZURE_CLIENT_ID") as String?)
            ?: ""
        val curseForgeApiKey = System.getenv("CURSEFORGE_API_KEY")
            ?: (project.findProperty("CURSEFORGE_API_KEY") as String?)
            ?: ""

        val githubRepo = System.getenv("GITHUB_REPOSITORY")
            ?: (project.findProperty("GITHUB_REPOSITORY") as String?)
            ?: "chiragnishad010-cmyk/ChiraLaunch"
        val githubBranch = System.getenv("GITHUB_BRANCH")
            ?: (project.findProperty("GITHUB_BRANCH") as String?)
            ?: "main"
        val gitCommitSha = System.getenv("GITHUB_SHA")
            ?: (project.findProperty("GITHUB_SHA") as String?)
            ?: "local"

        buildConfigField("String", "AZURE_CLIENT_ID", escapeBuildConfig(azureClientId))
        buildConfigField("String", "CURSEFORGE_API_KEY", escapeBuildConfig(curseForgeApiKey))
        buildConfigField("String", "GITHUB_REPO", escapeBuildConfig(githubRepo))
        buildConfigField("String", "GITHUB_BRANCH", escapeBuildConfig(githubBranch))
        buildConfigField("String", "GIT_COMMIT_SHA", escapeBuildConfig(gitCommitSha))

        val includeX86 = (System.getenv("INCLUDE_X86_64") ?: "false").equals("true", ignoreCase = true)
        ndk {
            abiFilters.clear()
            abiFilters += "arm64-v8a"
            if (includeX86) {
                abiFilters += "x86_64"
            }
        }
    }

    signingConfigs {
        create("release") {
            val keystoreFile = file("release.jks")
            if (keystoreFile.exists()) {
                storeFile = keystoreFile
                storePassword = System.getenv("KEYSTORE_PASSWORD") ?: ""
                keyAlias = System.getenv("KEY_ALIAS") ?: ""
                keyPassword = System.getenv("KEY_PASSWORD") ?: ""
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val keystoreFile: File = file("release.jks")
            if (keystoreFile.exists()) {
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

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    androidResources {
        noCompress += listOf("xz")
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1,LICENSE*,NOTICE*,DEPENDENCIES}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.security.crypto)
    implementation(libs.commons.compress)
    implementation(libs.tukaani.xz)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
