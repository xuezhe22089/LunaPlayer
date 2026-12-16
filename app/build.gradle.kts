import java.time.LocalDate
import java.time.format.DateTimeFormatter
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
val buildDateValue = LocalDate.now()
val buildDate = buildDateValue.toString().replace('-', '.')
val versionDateFormatter = DateTimeFormatter.ofPattern("yyMMdd")
fun versionDatePrefix(date: LocalDate = LocalDate.now()): Int = date.format(versionDateFormatter).toInt()
// 版本号规则：yymmddNN。26121511 = 2026-12-15 的第 11 次打包。
// 日期每加一天，后两位必须归零（例：26121511 的下一天是 26121600，不是 26121612）；
// 同一天再次打包才 +1。更新版本请运行 .\gradlew.bat bumpVersion。
// release 构建会校验日期前缀，日期不对会直接失败并提示这条规则。
val versionCodeBase = 26121511
val todayVersionPrefix = versionDatePrefix(buildDateValue)
if (versionCodeBase / 100 != todayVersionPrefix) {
    logger.warn(
        "版本号日期不是今天：versionCodeBase=$versionCodeBase，今天=$todayVersionPrefix。" +
            "规则是 yymmddNN，跨天后后两位要归零。运行 .\\gradlew.bat bumpVersion 更新。",
    )
}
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
        versionCode = versionCodeBase + if (noBuiltinSource) 1 else 0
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

tasks.register("verifyVersionCode") {
    group = "versioning"
    description = "校验版本号日期前缀，跨天后必须把后两位归零。"
    doLast {
        if (providers.gradleProperty("allowStaleVersion").orNull == "true") return@doLast
        val today = versionDatePrefix()
        val configuredDate = versionCodeBase / 100
        if (configuredDate != today) {
            throw GradleException(
                "版本号日期不是今天：versionCodeBase=$versionCodeBase，今天=$today。\n" +
                    "规则：yymmddNN；日期每加一天，后两位必须归零。\n" +
                    "例如 26121511 的下一天应写 ${today}00，而不是 ${today}12。\n" +
                    "运行 .\\gradlew.bat bumpVersion 自动更新；临时跳过加 -PallowStaleVersion=true。",
            )
        }
    }
}

tasks.register("bumpVersion") {
    group = "versioning"
    description = "按 yymmddNN 规则递增版本号；跨天后后两位自动归零。"
    doLast {
        val scriptFile = project.buildFile
        val text = scriptFile.readText()
        val match = Regex("""versionCodeBase = (\d+)""").find(text)
            ?: throw GradleException("找不到 versionCodeBase，无法自动更新版本号。")
        val current = match.groupValues[1].toInt()
        val today = versionDatePrefix()
        val next = if (current / 100 == today) {
            val sequence = current % 100 + 1
            if (sequence > 99) throw GradleException("同一天版本号已到 99，无法继续递增。")
            today * 100 + sequence
        } else {
            today * 100
        }
        scriptFile.writeText(text.replaceRange(match.range, "versionCodeBase = $next"))
        logger.lifecycle("版本号：$current -> $next（规则 yymmddNN，跨天归零）")
    }
}

tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    dependsOn("verifyVersionCode")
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
