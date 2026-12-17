import java.io.File
import java.time.Duration
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

/**
 * release 签名材料不放在仓库里。查找顺序：
 * 1. `-PreleaseKeystoreProperties=/绝对路径/keystore.properties`
 * 2. 环境变量 `RELEASE_KEYSTORE_PROPERTIES`
 * 3. 本目录的 `keystore.properties`（已被 .gitignore 忽略）
 * 文件里的 storeFile 用绝对路径（keystore 本身也在仓库外）。
 */
val releaseKeystorePropertiesFile: File? = run {
    val explicit = providers.gradleProperty("releaseKeystoreProperties").orNull
        ?: System.getenv("RELEASE_KEYSTORE_PROPERTIES")
    when {
        !explicit.isNullOrBlank() -> file(explicit)
        rootProject.file("keystore.properties").isFile -> rootProject.file("keystore.properties")
        else -> null
    }
}

val releaseKeystoreProperties = Properties().apply {
    releaseKeystorePropertiesFile
        ?.takeIf { it.isFile }
        ?.inputStream()
        ?.use { load(it) }
}

val releaseSigningKeys = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
val releaseSigningReady = releaseKeystorePropertiesFile?.isFile == true &&
    releaseSigningKeys.all { !releaseKeystoreProperties.getProperty(it).isNullOrBlank() }

android {
    namespace = "cn.edu.swun.badminton"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "cn.edu.swun.badminton"
        minSdk = 26
        targetSdk = 36
        versionCode = 7
        versionName = "0.2.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    /**
     * 两个产品风味共用同一个 applicationId、签名和 versionName：
     * - trial：值守夜自己用的测试版，设置页多「运行日志」入口和「测试版」小字；
     * - prod：对外发布的正式版，日志页物理上不在包里，只留连点版本号的隐蔽导出。
     * 手机上只能靠设置页的小字区分，构建产物靠任务名区分。
     */
    flavorDimensions += "channel"
    productFlavors {
        create("trial") {
            dimension = "channel"
        }
        create("prod") {
            dimension = "channel"
        }
    }

    signingConfigs {
        create("release") {
            if (releaseSigningReady) {
                storeFile = file(releaseKeystoreProperties.getProperty("storeFile"))
                storePassword = releaseKeystoreProperties.getProperty("storePassword")
                keyAlias = releaseKeystoreProperties.getProperty("keyAlias")
                keyPassword = releaseKeystoreProperties.getProperty("keyPassword")
                // minSdk 26，只签 v2/v3；v1 是给 Android 6 及更早版本的。
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // 只有签名材料齐全时才挂上；否则由下面的 checkReleaseSigning 明确报错，
            // 绝不回退到 debug 签名。
            signingConfig = if (releaseSigningReady) {
                signingConfigs.getByName("release")
            } else {
                null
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
            isIncludeAndroidResources = false
            isReturnDefaultValues = true
            all {
                // 防止单个无限协程测试卡死整个测试进程。
                it.timeout.set(Duration.ofMinutes(3))
            }
        }
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }

    lint {
        // 已知工具链问题：AGP 8.7.3 的 Compose lint 检测器在 Kotlin 2.2 的 UAST 上
        // 会抛 IncompatibleClassChangeError（与业务代码无关）。不把 lint 挂在构建链上；
        // 本工单的验收命令是 assembleDebug + testDebugUnitTest。
        checkReleaseBuilds = false
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.okhttp)
    implementation(libs.androidx.datastore.preferences)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.htmlunit)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

tasks.withType<Test>().configureEach {
    testLogging {
        events("passed", "skipped", "failed")
    }
}

/**
 * release 构建前统一检查签名材料。缺文件、缺字段、keystore 路径不存在都在这里
 * 直接失败并说明怎么补，避免产出未签名包或悄悄换成 debug 签名。
 */
val checkReleaseSigning = tasks.register("checkReleaseSigning") {
    group = "verification"
    description = "检查 release 签名配置是否齐全"
    doLast {
        val propsFile = releaseKeystorePropertiesFile
            ?: throw GradleException(
                "release 构建需要签名配置，但没有找到 keystore.properties。\n" +
                    "请放在 work/app/android/keystore.properties，或用 " +
                    "-PreleaseKeystoreProperties=/绝对路径/keystore.properties 指定。\n" +
                    "生成方法见 docs/RELEASE.md。",
            )
        if (!propsFile.isFile) {
            throw GradleException(
                "release 签名配置不存在：${propsFile.absolutePath}。\n" +
                    "用 -PreleaseKeystoreProperties 指定正确的文件，或按 docs/RELEASE.md 生成。",
            )
        }
        val missing = releaseSigningKeys.filter {
            releaseKeystoreProperties.getProperty(it).isNullOrBlank()
        }
        if (missing.isNotEmpty()) {
            throw GradleException(
                "release 签名配置缺少字段：${missing.joinToString("、")}。\n" +
                    "需要 storeFile、storePassword、keyAlias、keyPassword，见 docs/RELEASE.md。",
            )
        }
        val store = file(releaseKeystoreProperties.getProperty("storeFile"))
        if (!store.isFile) {
            throw GradleException(
                "keystore 文件不存在：${store.absolutePath}（storeFile 应写绝对路径）。",
            )
        }
    }
}

/** 加了风味后任务名变成 assembleTrialRelease / assembleProdRelease 等，按前缀收口。 */
val releaseTaskPrefixes = listOf("assemble", "bundle", "install", "package")
tasks.matching { task ->
    task.name.endsWith("Release") && releaseTaskPrefixes.any { task.name.startsWith(it) }
}.configureEach {
    dependsOn(checkReleaseSigning)
}
