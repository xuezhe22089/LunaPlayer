import java.time.LocalDate
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use(::load)
}

fun signingValue(key: String, vararg envKeys: String): String? =
    providers.gradleProperty(key).orNull?.takeIf { it.isNotBlank() }
        ?: envKeys.firstNotNullOfOrNull { envKey ->
            System.getenv(envKey)?.takeIf { it.isNotBlank() }
        }
        ?: localProps.getProperty(key)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("releaseStoreFile", "KEYSTORE_FILE", "RELEASE_STORE_FILE")
val releaseStorePassword = signingValue("releaseStorePassword", "KEYSTORE_PASSWORD", "RELEASE_STORE_PASSWORD")
val releaseKeyAlias = signingValue("releaseKeyAlias", "KEY_ALIAS", "RELEASE_KEY_ALIAS")
val releaseKeyPassword = signingValue("releaseKeyPassword", "KEY_PASSWORD", "RELEASE_KEY_PASSWORD")
val hasReleaseSigning = !releaseStoreFile.isNullOrBlank() &&
    !releaseStorePassword.isNullOrEmpty() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrEmpty()
val buildDate = LocalDate.now().toString().replace('-', '.')
// 打包变体：加 -PlunaNoSource=true 出「不接入音源」的包——剔除内置音源脚本，启动不注册任何音源。
// 不加该参数时行为与自用版完全一致。
val noBuiltinSource = providers.gradleProperty("lunaNoSource").orNull?.toBoolean() == true

android {
    namespace = "btm.m.auraplayer"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    localProps.getProperty("ndk.dir")?.takeIf { it.isNotBlank() }?.let { dir ->
        val srcProps = file("$dir/source.properties")
        if (srcProps.isFile) {
            val props = Properties().apply { srcProps.inputStream().use(::load) }
            props.getProperty("Pkg.Revision")?.takeIf { it.isNotBlank() }?.let { ndkVersion = it }
        }
    }
    defaultConfig {
        applicationId = "btm.m.auraplayer.luna"
        minSdk = 33
        targetSdk = 37
        versionCode = if (noBuiltinSource) 26121512 else 26121511
        versionName = if (noBuiltinSource) "1.0.2-luna-nosrc" else "1.0.2-luna-selfuse"
        buildConfigField("String", "BUILD_DATE", "\"$buildDate\"")
        buildConfigField("boolean", "BUILTIN_LX_SOURCE", if (noBuiltinSource) "false" else "true")
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
        externalNativeBuild {
            cmake {
                cppFlags += ""
            }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    // 打包时剔除内置音源脚本（源文件保留在仓库里）。aapt 只按文件名匹配，不能带路径。
    androidResources {
        ignoreAssetsPatterns += listOf("feichangdao.js")
        if (noBuiltinSource) ignoreAssetsPatterns += listOf("helloworld.js")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    if (hasReleaseSigning) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        getByName("debug") {
            // 独立包从第一版起就用正式签名，保证 debug 与 release 可以互相覆盖升级。
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    packaging {
        jniLibs {
            excludes += listOf(
                "**/libonnxruntime.so",
                "**/libonnxruntime4j_jni.so",
            )
        }
    }
}
dependencies {
    implementation("io.github.proify.lyricon:provider:0.1.85")
    implementation("com.github.Adonai:jaudiotagger:2.3.15")
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.work:work-runtime-ktx:2.11.0")
    implementation("com.mocharealm.accompanist:lyrics-core:0.4.7")
    implementation("com.materialkolor:material-color-utilities:6.1.0")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.31.0")
    val miuixVersion = "0.9.5-rc03"
    implementation("top.yukonga.miuix.kmp:miuix-ui-android:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-preference-android:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-icons-symbol-android:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-blur-android:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-material-android:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-glass-android:$miuixVersion")
    implementation("io.github.kyant0:backdrop:2.0.0")
    implementation("com.github.HaoZai000.SoftGlass:softglass:0.1.7")
    val mochiVersion = "0.3.0"
    implementation("io.github.feice11:mochi-compose:$mochiVersion") {
        exclude(group = "io.github.kyant0", module = "backdrop")
    }
    implementation("io.github.feice11:mochi-icons:$mochiVersion") {
        exclude(group = "io.github.kyant0", module = "backdrop")
    }
    implementation("io.github.kyant0:shapes:1.2.0")
    implementation("io.github.itoseo:coui:0.0.1-alpha9")
    implementation("org.jetbrains.compose.ui:ui:1.13.0-rc01")
    implementation("org.jetbrains.compose.foundation:foundation:1.13.0-rc01")
    implementation("org.jetbrains.compose.animation:animation:1.13.0-rc01")
    implementation("androidx.activity:activity-compose:1.12.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.media3:media3-exoplayer:1.9.0")
    implementation("androidx.media3:media3-session:1.9.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.9.0")
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    // 落雪自定义音源：嵌入式 QuickJS（16 KB 页对齐 + 协程化 async 绑定 + 可中断求值）。
    implementation("io.github.dokar3:quickjs-kt:1.1.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
