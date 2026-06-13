plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.example.sleepless"
    compileSdk = 36 // Sürüm tanımını buradaki gibi sadeleştirmek Gradle senkronizasyonunu rahatlatır

    defaultConfig {
        applicationId = "com.example.sleepless"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    // Çakışma hatasını çözen paketleme bloğu (Kotlin DSL formatında)
    packaging {
        resources {
            pickFirsts.add("META-INF/native-image/org.mongodb/bson/native-image.properties")
        }
    }
}

dependencies {
    implementation(libs.activity.ktx)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)
    implementation("androidx.cardview:cardview:1.0.0")
    // Yapay Zeka ve Kamera Kütüphaneleri
    implementation("com.google.mediapipe:tasks-vision:0.10.14")
    implementation("androidx.camera:camera-camera2:1.3.0")
    implementation("androidx.camera:camera-lifecycle:1.3.0")
    implementation("androidx.camera:camera-view:1.3.0")
    implementation("com.android.volley:volley:1.2.1")
    // MongoDB Sürücüsü (Volley kaldırıldı)
    implementation("org.mongodb:mongodb-driver-sync:4.11.1")
}