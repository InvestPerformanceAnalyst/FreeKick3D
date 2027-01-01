plugins {
  alias(libs.plugins.android.application)
}

val natives: Configuration by configurations.creating

android {
  namespace = "com.pixel.freekick3d"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.pixel.freekick3d"
    minSdk = 26
    targetSdk = 36
    versionCode = 1
    versionName = "1.0"
    ndk {
      abiFilters += listOf("arm64-v8a", "armeabi-v7a")
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    aidl = false
    buildConfig = false
    shaders = false
  }

  sourceSets {
    getByName("main") {
      jniLibs.srcDirs("src/main/jniLibs")
    }
  }

  packaging {
    jniLibs {
      useLegacyPackaging = false
    }
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  compilerOptions {
    jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
  }
}

val gdxVersion = libs.versions.gdx.get()

dependencies {
  implementation(libs.androidx.core.ktx)
  implementation(libs.gdx.core)
  implementation(libs.gdx.backend.android)
  implementation(libs.gdx.bullet)

  natives("com.badlogicgames.gdx:gdx-platform:$gdxVersion:natives-arm64-v8a")
  natives("com.badlogicgames.gdx:gdx-platform:$gdxVersion:natives-armeabi-v7a")
  natives("com.badlogicgames.gdx:gdx-bullet-platform:$gdxVersion:natives-arm64-v8a")
  natives("com.badlogicgames.gdx:gdx-bullet-platform:$gdxVersion:natives-armeabi-v7a")

  testImplementation(libs.junit)
}

val copyAndroidNatives by tasks.registering {
  notCompatibleWithConfigurationCache("Extracts libGDX and Bullet .so natives into jniLibs")
  doFirst {
    val jniDir = file("src/main/jniLibs")
    file("$jniDir/arm64-v8a").mkdirs()
    file("$jniDir/armeabi-v7a").mkdirs()

    natives.files.forEach { jar ->
      val targetAbi = when {
        jar.name.endsWith("natives-arm64-v8a.jar") -> "arm64-v8a"
        jar.name.endsWith("natives-armeabi-v7a.jar") -> "armeabi-v7a"
        else -> null
      }
      if (targetAbi != null) {
        copy {
          from(zipTree(jar))
          into(file("$jniDir/$targetAbi"))
          include("*.so")
        }
      }
    }
  }
}

tasks.named("preBuild") {
  dependsOn(copyAndroidNatives)
}
