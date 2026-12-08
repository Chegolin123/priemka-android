import java.util.Properties

plugins {
    id("com.android.application")
}

// Адрес сервера по умолчанию можно переопределить в local.properties.
// На телефоне его всегда можно сменить в приложении: меню → «Сервер».
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val baseUrl: String = localProps.getProperty("PRIEMKA_BASE_URL", "https://nexgate.ru/priemka")

android {
    namespace = "com.priemka.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.priemka.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 10001
        versionName = "1.0.1"

        buildConfigField("String", "BASE_URL", "\"$baseUrl\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
}
