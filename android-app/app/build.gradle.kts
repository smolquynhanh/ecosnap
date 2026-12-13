import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.mobile.ecosnap"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.mobile.ecosnap"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        val configuredBaseUrl = ((project.findProperty("ECOSNAP_BASE_URL") as String?)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: System.getenv("ECOSNAP_BASE_URL")?.trim()?.takeIf { it.isNotEmpty() }
            ?: "http://10.0.2.2:3000/api/v1/")
            .let { raw ->
                val clean = raw.trimEnd('/')
                when {
                    clean.endsWith("/api/v1", ignoreCase = true) -> "$clean/"
                    clean.endsWith("/api", ignoreCase = true) -> "$clean/v1/"
                    else -> "$clean/api/v1/"
                }
            }

        buildConfigField("String", "DEFAULT_BASE_URL", "\"$configuredBaseUrl\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    androidResources {
        noCompress += "tflite"
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }

    testOptions {
        // Test-only: lets the Robolectric UI tour (src/test/.../screens/UiTourTest.kt) render real resources
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

/**
 * Tự động thiết lập `adb reverse tcp:3000 tcp:3000` cho mọi Emulator / điện thoại cắm cáp USB
 * mỗi khi build bản Debug từ Android Studio, giúp kết nối `127.0.0.1:3000` thông suốt tức thì
 * mà không bị kẹt bởi xung đột định tuyến `AndroidWifi (10.0.2.16)` hay Windows Firewall.
 */
val setupAdbReverse = tasks.register("setupAdbReverse") {
    val propsPath = layout.settingsDirectory.file("local.properties").asFile.absolutePath
    doLast {
        runCatching {
            val localPropsFile = File(propsPath)
            val sdkDir = if (localPropsFile.isFile) {
                Properties().apply { localPropsFile.inputStream().use(::load) }.getProperty("sdk.dir")
            } else {
                System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
            } ?: return@doLast

            val isWin = System.getProperty("os.name").lowercase().contains("win")
            val adbExe = File(sdkDir, "platform-tools/${if (isWin) "adb.exe" else "adb"}")
            if (!adbExe.isFile) return@doLast

            val devicesOut = ProcessBuilder(adbExe.absolutePath, "devices")
                .redirectErrorStream(true)
                .start()
                .inputStream.bufferedReader().readText()

            devicesOut.lineSequence()
                .drop(1)
                .map { it.trim() }
                .filter { it.endsWith("\tdevice") }
                .map { it.substringBefore("\t").trim() }
                .forEach { serial ->
                    ProcessBuilder(adbExe.absolutePath, "-s", serial, "reverse", "tcp:3000", "tcp:3000")
                        .redirectErrorStream(true)
                        .start()
                        .waitFor()
                    logger.lifecycle("EcoSnap: adb reverse tcp:3000 -> tcp:3000 configured on $serial")
                }
        }
    }
}

tasks.matching { it.name == "assembleDebug" }.configureEach {
    finalizedBy(setupAdbReverse)
}

dependencies {
    implementation(libs.core.ktx)
    implementation(libs.activity.ktx)
    implementation(libs.fragment.ktx)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.recyclerview)
    implementation(libs.cardview)
    implementation(libs.swiperefreshlayout)
    implementation(libs.exifinterface)
    implementation(libs.material)
    implementation(libs.lifecycle.viewmodel.ktx)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.coroutines.android)

    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.gson)

    implementation(libs.glide)
    implementation(libs.mpandroidchart)

    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.mediapipe.tasks.vision)

    implementation(libs.osmdroid.android)
    implementation(libs.play.services.location)
    implementation(libs.zxing.core)
    implementation(libs.zxing.embedded)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)
}
