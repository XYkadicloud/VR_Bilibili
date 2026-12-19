import com.android.build.gradle.internal.api.ApkVariantOutputImpl
import org.jetbrains.kotlin.konan.properties.Properties

plugins {
    id("com.android.application")
    // The Flutter Gradle Plugin must be applied after the Android and Kotlin Gradle plugins.
    id("dev.flutter.flutter-gradle-plugin")
}

val agpMajorVersion = com.android.Version.ANDROID_GRADLE_PLUGIN_VERSION
    .substringBefore('.')
    .toInt()
val builtInKotlinProperty = providers.gradleProperty("android.builtInKotlin").orNull
val isBuiltInKotlinEnabled = agpMajorVersion >= 9 &&
        (builtInKotlinProperty == null || builtInKotlinProperty.toBoolean())
if (!isBuiltInKotlinEnabled) {
    apply(plugin = "org.jetbrains.kotlin.android")
}

val vrbiliAbi = providers.gradleProperty("vrbiliAbi").orElse("arm64-v8a").get()
require(vrbiliAbi in setOf("arm64-v8a", "armeabi-v7a", "x86_64")) {
    "Unsupported vrbiliAbi '$vrbiliAbi'. Expected arm64-v8a, armeabi-v7a, or x86_64."
}

android {
    namespace = "com.example.pilinara"
    compileSdk = 35
    ndkVersion = flutter.ndkVersion

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        applicationId = "dev.vrbili.client"
        // ffmpeg_kit_flutter_new_min 要求 Android API 24+（自带预编译 .so，
        // 用来把下载到本地的 DASH 分离流无转码合并成一个 MP4）。
        minSdk = maxOf(flutter.minSdkVersion, 24)
        targetSdk = 35
        versionCode = flutter.versionCode
        versionName = flutter.versionName

        // 每个产物只包含一种 ABI，控制手机下载体积并支持 x86_64 模拟器。
        ndk {
            // Flutter's plugin applies its default three-ABI filter before this block.
            // Clear it so the cloud matrix really produces one ABI per APK.
            abiFilters.clear()
            abiFilters += vrbiliAbi
        }
    }

    packagingOptions.jniLibs.useLegacyPackaging = true

    val keyProperties = Properties().also {
        val properties = rootProject.file("key.properties")
        if (properties.exists())
            it.load(properties.inputStream())
    }

    val config = keyProperties.getProperty("storeFile")?.let {
        signingConfigs.create("release") {
            storeFile = file(it)
            storePassword = keyProperties.getProperty("storePassword")
            keyAlias = keyProperties.getProperty("keyAlias")
            keyPassword = keyProperties.getProperty("keyPassword")
            enableV1Signing = true
            enableV2Signing = true
        }
    }

    buildFeatures {
        if (project.hasProperty("dev")) {
            resValues = true
        }
    }

    buildTypes {
        all {
            signingConfig = config ?: signingConfigs["debug"]
        }
        release {
            if (project.hasProperty("dev")) {
                applicationIdSuffix = ".dev"
                resValue(
                    type = "string",
                    name = "app_name",
                    value = "PiliPlus dev",
                )
            }
//            proguardFiles(
//                getDefaultProguardFile("proguard-android-optimize.txt"),
//                "proguard-rules.pro"
//            )
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    applicationVariants.all {
        val variant = this
        variant.outputs.forEach { output ->
            (output as ApkVariantOutputImpl).versionCodeOverride = flutter.versionCode
        }
    }
}

dependencies {
    // Google Cardboard SDK 1.36.0 is built from the pinned OpenNOW-VR source in GitHub Actions.
    // The ABI-matched AAR is downloaded into this directory before the Flutter APK step.
    implementation(files("libs/cardboard-sdk.aar"))
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.gms:play-services-vision:20.1.3")
    implementation("com.google.android.material:material:1.12.0")
    implementation("com.google.protobuf:protobuf-javalite:3.19.4")
    implementation("org.jspecify:jspecify:1.0.0")
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

flutter {
    source = "../.."
}
