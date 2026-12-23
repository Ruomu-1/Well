import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// 正式签名：密钥库和密码放在工程根的 keystore.properties（不入仓库、不入开源包）。
// 没有这个文件也能编译 debug 包；release 会被下面的硬校验挡住。
val keystorePropsFile = rootProject.file("keystore.properties")

/**
 * 自己读 key=value，**不要用 `Properties.load`**：
 * 它把反斜杠当转义符，`storeFile=<你的目录>\a.jks` 读出来是 `<你的目录>a.jks`，
 * `\.` 之类还会被吃成别的字符。这一步发生在 read 阶段，之后再怎么 `replace('\\','/')` 都救不回来
 * —— 字符在那之前就已经没了。
 *
 * 这个文件只有四个 key=value，没有嵌套、没有多行值，逐行切第一个 `=` 就够。
 */
fun readFlatProps(f: java.io.File): Map<String, String> {
    if (!f.exists()) return emptyMap()
    return f.readLines()
        // `trim()` **不去 BOM**：Windows 记事本 / 某些编辑器存 UTF-8 时会写一个 U+FEFF，
        // 第一行就变成 "\uFEFFstoreFile=…"，于是 key 认不出来、构建报「storeFile 没配」，
        // 而错误信息里完全看不出是 BOM。先削掉它再 trim 一次。
        .map { it.trim().removePrefix("\uFEFF").trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains('=') }
        .associate { line ->
            val i = line.indexOf('=')
            line.substring(0, i).trim() to line.substring(i + 1).trim()
        }
}

val keystoreProps = readFlatProps(keystorePropsFile)
val hasReleaseKey = keystorePropsFile.exists()

/** 手写的 Windows 路径两种斜杠都认。 */
fun keystorePathOf(key: String): String? =
    keystoreProps[key]?.replace('\\', '/')?.takeIf { it.isNotBlank() }

android {
    namespace = "com.ruomu.well"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.ruomu.well"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "Well-1.0"
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = keystorePathOf("storeFile")?.let { file(it) }
                storePassword = keystoreProps["storePassword"]
                keyAlias = keystoreProps["keyAlias"]
                keyPassword = keystoreProps["keyPassword"]
            }
        }
    }

    buildTypes {
        release {
            // 混淆仍然关着：这个项目本身开源，藏不住东西（见 README）。
            // 但签名一定要有——分发的包不能是 debuggable 的 debug 变体。
            isMinifyEnabled = false
            if (hasReleaseKey) signingConfig = signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

/**
 * 没有 keystore.properties 时，AGP 会**静默**产出一个 `app-release-unsigned.apk`：
 * 构建成功、体积正常、文件名正常，只有装到手机上才会被系统拒绝。
 * 这和「分发 debug 包」是同一个风险的另一个入口，所以在这里拦。
 *
 * 外人 clone 下来只想验证能编：跑 `assembleDebug` 就行；确实要一个未签名的 release，
 * 显式加 `-PallowUnsignedRelease=true`，让这件事变成一个需要打字的决定，而不是默认结果。
 *
 * 这是**第一道闸**（早失败、省时间），下面还有第二道挂在产出文件的任务上。
 */
tasks.matching { it.name == "assembleRelease" || it.name == "bundleRelease" }.configureEach {
    doFirst {
        val allowed = project.hasProperty("allowUnsignedRelease")
        if (!hasReleaseKey && !allowed) {
            throw GradleException(
                "没有 keystore.properties，拒绝产出未签名的 release 包。\n" +
                    "要发版：在工程根放 keystore.properties（storeFile / storePassword / keyAlias / keyPassword）。\n" +
                    "只想验证能不能编：用 assembleDebug。\n" +
                    "确实需要未签名的 release：加 -PallowUnsignedRelease=true。",
            )
        }
    }
}

/**
 * 第二道闸：挂在**真正产出文件**的任务上。
 *
 * 上面那道 `assembleRelease` 的 `doFirst` 拦不住文件落盘：`packageRelease` 是
 * `assembleRelease` 的依赖，**先跑完并写出了** `app-release-unsigned.apk`，
 * 之后才轮到 `doFirst` 抛异常。构建确实 FAILED，可产物已经躺在
 * `app/build/outputs/apk/release/` 里了——CI 只要取这个目录，就拿到一个装不上的包，
 * 而人看日志又只会看到「构建失败」，没人会想到目录里还有东西。
 *
 * 所以在产出任务上加一道 `doLast`：把刚生成的那个（未签名的）包删掉，再抛同一句话。
 * 这样即使 CI 忽略退出码、只看文件，也拿不到那半个包。
 */
val buildOut = layout.buildDirectory
tasks.matching { it.name == "packageRelease" || it.name == "packageBundleRelease" }.configureEach {
    doLast {
        val allowed = project.hasProperty("allowUnsignedRelease")
        if (hasReleaseKey || allowed) return@doLast
        // apk 是 app-release-unsigned.apk；aab 没有签名时名字里不带 unsigned，所以两个目录都清
        val produced = listOf("outputs/apk/release", "outputs/bundle/release")
            .map { buildOut.dir(it).get().asFile }
            .flatMap { dir -> dir.listFiles()?.toList().orEmpty() }
            .filter { it.isFile && (it.name.endsWith(".apk") || it.name.endsWith(".aab")) }
        produced.forEach { it.delete() }
        throw GradleException(
            "没有 keystore.properties，拒绝产出未签名的 release 包。" +
                "刚生成的未签名产物已删除（${produced.size} 个），别让 CI 把它当成品拿走。\n" +
                "要发版：在工程根放 keystore.properties（storeFile / storePassword / keyAlias / keyPassword）。\n" +
                "只想验证能不能编：用 assembleDebug。\n" +
                "确实需要未签名的 release：加 -PallowUnsignedRelease=true。",
        )
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.core)

    debugImplementation(libs.androidx.ui.tooling)

    // 纯函数单测（日期 / 积分规则）。只影响 testDebugUnitTest，不进 APK。
    testImplementation("junit:junit:4.13.2")
}
