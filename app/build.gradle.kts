import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Version is derived from the git tag on CI (v1.2.3 → 1.2.3); local builds use the default.
val versionNameProp = (findProperty("versionName") as String?) ?: "1.0.0"
val versionCodeProp = (findProperty("versionCode") as String?)?.toIntOrNull() ?: 1

// Release signing: from environment variables (CI secrets) or an untracked keystore.properties.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use(::load)
}
fun signingValue(env: String, prop: String): String? = System.getenv(env)?.takeIf { it.isNotBlank() } ?: keystoreProps.getProperty(prop)
val releaseStoreFile = signingValue("MUSICFLOW_KEYSTORE_PATH", "storeFile")
val hasReleaseSigning = releaseStoreFile != null && file(releaseStoreFile).exists()
// Stable *test* key for beta builds (CI keeps it in the Actions cache; never in git). Without it,
// beta builds fall back to the machine's debug key, which cannot update a CI-built beta.
val testStoreFile = System.getenv("MUSICFLOW_TEST_KEYSTORE")?.takeIf { it.isNotBlank() && file(it).exists() }

android {
    namespace = "app.musicflow"

    defaultConfig {
        applicationId = "app.musicflow"
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = versionCodeProp
        versionName = versionNameProp
        vectorDrawables { useSupportLibrary = true }
        // Repository whose GitHub Releases the in-app update check follows (CI: the building repo).
        buildConfigField("String", "NEWPIPE_EXTRACTOR", "\"${libs.versions.newpipeExtractor.get()}\"")
        buildConfigField("String", "UPDATE_REPO", "\"${System.getenv("GITHUB_REPOSITORY") ?: "Baniak88/MusicFlow"}\"")
    }

    signingConfigs {
        if (testStoreFile != null) {
            create("test") {
                storeFile = file(testStoreFile)
                storePassword = "musicflow-test"
                keyAlias = "musicflow-test"
                keyPassword = "musicflow-test"
            }
        }
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = signingValue("MUSICFLOW_KEYSTORE_PASSWORD", "storePassword")
                keyAlias = signingValue("MUSICFLOW_KEY_ALIAS", "keyAlias")
                keyPassword = signingValue("MUSICFLOW_KEY_PASSWORD", "keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
        }
        // The published build: optimised like release (R8, ~9 MB instead of ~84 MB) but signed
        // with the project's test key (no store key is configured). The ".beta" id is kept so
        // installed copies keep updating in place; the version shown has no "-beta" suffix.
        create("beta") {
            initWith(getByName("release"))
            applicationIdSuffix = ".beta"
            signingConfig = signingConfigs.getByName(if (testStoreFile != null) "test" else "debug")
            matchingFallbacks += listOf("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        generateLocaleConfig = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES", "META-INF/*.kotlin_module")
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        warningsAsErrors = false
        disable += setOf("MissingTranslation", "GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }

    // No dependency metadata blob in the APK (reproducibility & privacy).
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:common"))
    implementation(project(":core:network"))
    implementation(project(":core:database"))
    implementation(project(":core:designsystem"))
    implementation(project(":data:providers"))
    implementation(project(":data:repositories"))
    implementation(project(":playback"))
    implementation(project(":feature:home"))
    implementation(project(":feature:explore"))
    implementation(project(":feature:search"))
    implementation(project(":feature:library"))
    implementation(project(":feature:player"))
    implementation(project(":feature:settings"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.hilt.compiler)

    // Device smoke tests (run on an emulator in CI, see .github/workflows/android-device-tests.yml)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
}
