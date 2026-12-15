import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// 本机开发配置（android/local.properties 不在版本库里）：
//   pixeltune.aiBase=http://<your-gateway>/v1/chat/completions
//   pixeltune.aiModel=<model-id>
// 只用于 debug 构建；release 的默认值为空，用户自己在应用内填写。
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun localQuoted(key: String): String =
    "\"" + localProps.getProperty(key).orEmpty().trim()
        .replace("\\", "\\\\").replace("\"", "\\\"") + "\""

// 发布签名：文件路径 / 别名可放在 local.properties（非机密）；
// 密码只从环境变量读取（本地由 Avibe Vault 注入，CI 用仓库 Secret），不进仓库。
val releaseStorePath: String? =
    System.getenv("PIXELTUNE_KEYSTORE") ?: localProps.getProperty("pixeltune.storeFile")
val releaseStorePassword: String? = System.getenv("PIXELTUNE_KEYSTORE_PASSWORD")
val releaseKeyAlias: String =
    System.getenv("PIXELTUNE_KEY_ALIAS") ?: localProps.getProperty("pixeltune.keyAlias") ?: "pixeltune"
val releaseKeyPassword: String? =
    System.getenv("PIXELTUNE_KEY_PASSWORD") ?: releaseStorePassword
val hasReleaseSigning: Boolean = !releaseStorePath.isNullOrBlank() &&
    !releaseStorePassword.isNullOrBlank() &&
    rootProject.file(releaseStorePath).exists()

android {
    namespace = "com.pixeltune.app"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.pixeltune.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 10611
        versionName = "1.6.11"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseStorePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            // 本机开发用的默认接口地址，来自 android/local.properties（已被 .gitignore 忽略）。
            // 只注入 debug，release 保持空白，避免把内网地址/自建网关带进发布包。
            buildConfigField("String", "AI_DEFAULT_BASE", localQuoted("pixeltune.aiBase"))
            buildConfigField("String", "AI_DEFAULT_MODEL", localQuoted("pixeltune.aiModel"))
        }
        release {
            // 没有配置生产 keystore 时产出未签名 APK，避免再次误用 debug 签名。
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            buildConfigField("String", "AI_DEFAULT_BASE", "\"\"")
            buildConfigField("String", "AI_DEFAULT_MODEL", "\"\"")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }
}

dependencies {
    implementation(project(":audioengine"))

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.navigation:navigation-compose:2.8.5")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("androidx.datastore:datastore-preferences:1.1.1")

    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-common:1.5.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
