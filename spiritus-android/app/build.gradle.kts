plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "ru.spiritus.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "ru.spiritus.android"
        minSdk = 26
        // targetSdk 35 — только вместе с #11: на Android 15 сервис dataSync (SSE-демон) живёт не больше 6 ч в сутки.
        targetSdk = 34
        versionCode = 43
        versionName = "1.23.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // GitHub-репозиторий, из релизов которого приложение проверяет обновления (owner/name).
        buildConfigField("String", "UPDATE_REPO", "\"${System.getenv("SPIRITUS_UPDATE_REPO") ?: "Lazarus-Tech-lab/spiritus"}\"")
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        // Ключ подписи release берётся из переменных окружения (CI, секреты GitHub):
        //   SPIRITUS_KEYSTORE_FILE, SPIRITUS_KEYSTORE_PASSWORD, SPIRITUS_KEY_ALIAS, SPIRITUS_KEY_PASSWORD.
        // Без них (локальная сборка) — debug-keystore пользователя, как раньше: release ставится
        // поверх debug без потери данных. Автообновление работает, только если CI подписывает
        // тем же ключом, что и уже установленные у людей APK.
        create("release") {
            val ciKeystore = System.getenv("SPIRITUS_KEYSTORE_FILE")
            if (!ciKeystore.isNullOrBlank()) {
                storeFile = file(ciKeystore)
                storePassword = System.getenv("SPIRITUS_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SPIRITUS_KEY_ALIAS")
                keyPassword = System.getenv("SPIRITUS_KEY_PASSWORD")
            } else {
                storeFile = file("${System.getProperty("user.home")}/.android/debug.keystore")
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isDebuggable = false
            // R8 (#6): правила kotlinx.serialization и OkHttp идут внутри библиотек, свои — в proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
            isIncludeAndroidResources = true
            all {
                it.systemProperty("snapshots", (project.findProperty("snapshots") ?: "").toString())
                it.systemProperty("snapshotsDir", layout.buildDirectory.dir("snapshots").get().asFile.absolutePath)
            }
        }
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.video)
    implementation(libs.androidx.camera.view)
    implementation(libs.zxing.core)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    // #31: повтор очереди исходящих при появлении сети (Constraint CONNECTED).
    implementation(libs.androidx.work.runtime)
    // #253: UI на View — ленты на RecyclerView.
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.swiperefreshlayout)
    testImplementation(libs.junit)
    // #253: снимки экранов UI на View в JVM (запуск: ./gradlew testDebugUnitTest -Psnapshots=1).
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
