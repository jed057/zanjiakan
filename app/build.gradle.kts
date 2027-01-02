import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.yyplayer.elder"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.yyplayer.elder"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "1.9"

        // 公开凭证：AppKey 可进 APK；SecretKey 绝不进 APK，只存云函数环境变量
        buildConfigField("String", "BAIDU_APP_ID", "\"125142362\"")
        buildConfigField("String", "BAIDU_APP_KEY", "\"123raE0mwKC4B2Fh1zIA3h6baTqDMjyO\"")
        // 固定为 localhost 占位回调：App 内 WebView 拦截取 code，与云环境彻底解耦
        buildConfigField("String", "BAIDU_REDIRECT_URI", "\"http://localhost/oauth/baidu\"")
        buildConfigField("String", "BAIDU_APP_NAME", "\"YYPlayer\"")
        // 仅作 code 兑换与凭证同步的连接服务入口，不再是百度 OAuth 回调地址
        buildConfigField(
            "String", "OAUTH_ENDPOINT",
            "\"https://jd-env-1-d2gji8shned0b13a5.service.tcloudbase.com/yyplayer-oauth\""
        )
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // 沿用已有调试签名，确保从 debug 覆盖安装到 release 时授权、进度与缓存不丢失
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
    buildFeatures {
        buildConfig = true
    }

    // 离线构建环境不拉取 lint-gradle，release 打包跳过 Vital Lint
    lint {
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-ktx:1.8.1")
    implementation("androidx.media3:media3-exoplayer:1.9.2")
    implementation("androidx.media3:media3-exoplayer-hls:1.9.2")
}
