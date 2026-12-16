// Подключаем Android-приложение и компилятор Kotlin.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
// SDK 30+: доступен MediaStore.createWriteRequest; target 34 поддерживает частичный доступ.
android {
    namespace = "ru.lab.photoexif"
    compileSdk = 35
    defaultConfig {
        applicationId = "ru.lab.photoexif"
        minSdk = 30
        targetSdk = 34
        versionName = "1.3"
        versionCode = 4
        // Запуск инструментальных тестов на эмуляторе или телефоне.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // AGP 8.x требует JDK 17; Kotlin и Java используют одинаковый JVM target.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
// AndroidX для EXIF; JUnit для проверки валидатора без Android.
dependencies {
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    testImplementation("junit:junit:4.13.2")
    // Инструментальные тесты используют настоящий ContentResolver и MediaStore.
    androidTestImplementation("androidx.test:runner:1.6.2")
    // ActivityScenario запускает настоящее главное окно для проверки навигации.
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
