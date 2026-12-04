import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use(::load)
}

val mapsApiKey = localProperties.getProperty("MAPS_API_KEY")?.trim()
    ?.takeIf { it.isNotBlank() && !it.contains("YOUR_GOOGLE_MAPS_API_KEY") }
    ?: "DUMMY_KEY_BUILD_WITHOUT_MAPS"

if (mapsApiKey.startsWith("DUMMY_KEY")) {
    logger.warn(
        """
        ⚠️ ไม่พบ MAPS_API_KEY ใน local.properties — แผนที่จะแสดงเป็นพื้นสีเทา
        วิธีตั้งค่า: สร้างไฟล์ local.properties ที่รากโปรเจกต์ แล้วใส่
            MAPS_API_KEY=คีย์ของคุณ
        (ดูตัวอย่างได้ใน local.properties.example) แล้วกด Sync ใหม่
        """.trimIndent()
    )
}

android {
    testOptions { unitTests.all { it.testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL } } }
    namespace = "com.patipan.tripmap"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.patipan.tripmap"
        minSdk = 26
        targetSdk = 35
        // CI ส่ง -PappVersionCode=run_number+100 มา (ต้องเพิ่มขึ้นเสมอ เพื่ออัพเดตทับได้); build ในเครื่องใช้ 17
        val vc = (project.findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 17
        versionCode = vc
        versionName = "1.8.0 (build $vc)"
        manifestPlaceholders["MAPS_API_KEY"] = mapsApiKey
    }

    // ลงชื่อด้วย keystore ถาวรเสมอ (debug และ release ใช้คีย์เดียวกัน) — แอปจึงอัพเดตทับตัวเดิมได้ทุกเวอร์ชัน
    // shortcut: คีย์ฝังใน repo สาธารณะ ใครก็ปลอมอัพเดตได้ ถ้าจะเข้มงวดให้ใส่ secret ANDROID_KEYSTORE_B64 (CI ใช้แทน) แล้วเปลี่ยนคีย์
    val ksEnv = System.getenv("KEYSTORE_PATH")?.let(::File)?.takeIf { it.exists() }
    signingConfigs.create("app") {
        storeFile = ksEnv ?: file("tripmap-release.jks")
        storePassword = if (ksEnv != null) System.getenv("KEYSTORE_PASSWORD") else "tripmap-release"
        keyAlias = if (ksEnv != null) System.getenv("KEY_ALIAS") else "tripmap"
        keyPassword = if (ksEnv != null) System.getenv("KEY_PASSWORD") else "tripmap-release"
    }
    buildTypes {
        getByName("debug").signingConfig = signingConfigs.getByName("app")
        getByName("release").signingConfig = signingConfigs.getByName("app")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    kotlinOptions { jvmTarget = "17" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.10.0")

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")

    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("com.google.maps.android:maps-compose:6.4.1")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("org.locationtech.jts:jts-core:1.19.0")
}