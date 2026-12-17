plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 组织签名密钥：CI 从 organization secrets 读取 KEYSTORE_BASE64 / KEYSTORE_PASSWORD /
// KEY_ALIAS / KEY_PASSWORD，解码后注入以下环境变量；本地不设置则自动回退 debug 签名。
//   KEYSTORE_FILE      签名文件路径（CI 中由 Secret 解码到临时目录）
//   KEYSTORE_PASSWORD  签名文件密码
//   KEY_ALIAS          密钥别名
//   KEY_PASSWORD       密钥密码
// 使用固定密钥后，各版本签名一致，可直接覆盖安装升级，无需先卸载。
val releaseKeystorePath: String? = System.getenv("KEYSTORE_FILE")?.trim()?.takeIf { it.isNotEmpty() }

android {
    namespace = "com.ippceo.floattimer"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ippceo.floattimer"
        minSdk = 24
        targetSdk = 35
        versionCode = 10
        versionName = "1.2.7"
    }

    signingConfigs {
        // 仅当提供了组织签名密钥时才创建 release 签名配置
        if (releaseKeystorePath != null) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")?.trim()
                keyAlias = System.getenv("KEY_ALIAS")?.trim()
                // 为空时交给 AGP 回退为 storePassword（PKCS12 密钥密码与库密码一致）
                keyPassword = System.getenv("KEY_PASSWORD")?.trim()?.takeIf { it.isNotEmpty() }
            }
        }
    }

    buildTypes {
        release {
            // 使用 R8 压缩代码并裁剪无用资源，GitHub Releases 直接安装
            isMinifyEnabled = true
            isShrinkResources = true
            // 有组织签名密钥时用 release 签名（版本间可覆盖升级）；本地无密钥时回退 debug 签名
            signingConfig = if (releaseKeystorePath != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    // 输出包名带上软件名与版本号，例如 FloatTimer-v1.2.4.apk
    applicationVariants.all {
        val apkName = "FloatTimer-v${versionName}.apk"
        outputs.forEach { output ->
            (output as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName = apkName
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
