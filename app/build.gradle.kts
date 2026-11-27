import java.util.Properties

plugins {
  id("com.android.application")
  id("org.jetbrains.kotlin.android")
}

val keyProps = Properties().apply {
  val f = rootProject.file("key.properties")
  if (f.exists()) f.inputStream().use { load(it) }
}

android {
  namespace = "au.travis.weatherwidget"
  compileSdk = 35

  defaultConfig {
    applicationId = "au.travis.weatherwidget"
    minSdk = 26
    targetSdk = 35
    versionCode = (System.getenv("BUILD_NUMBER") ?: "1").toInt()
    versionName = "1.0.${System.getenv("BUILD_NUMBER") ?: "0"}"
  }

  signingConfigs {
    create("release") {
      if (keyProps.isNotEmpty()) {
        storeFile = rootProject.file(keyProps.getProperty("storeFile"))
        storePassword = keyProps.getProperty("storePassword")
        keyAlias = keyProps.getProperty("keyAlias")
        keyPassword = keyProps.getProperty("keyPassword")
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      signingConfig = signingConfigs.getByName("release")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  kotlinOptions { jvmTarget = "17" }
}
