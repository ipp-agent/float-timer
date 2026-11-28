plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.ippceo.floattimer"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ippceo.floattimer"
        minSdk = 24
        targetSdk = 35
        versionCode = 4
        versionName = "1.2.1"
    }

    buildTypes {
        release {
            // 使用 R8 压缩代码并裁剪无用资源，GitHub Releases 直接安装
            isMinifyEnabled = true
            isShrinkResources = true
            // 侧载分发使用 debug 签名；如需上架应用商店请替换为正式签名
            signingConfig = signingConfigs.getByName("debug")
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
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
