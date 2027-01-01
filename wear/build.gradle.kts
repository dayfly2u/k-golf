import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// store release 서명 — 키 파일 위치와 비밀번호는 local.properties에만 둔다. 폰(:app)과 워치(:wear)는 반드시 같은
// 키로 서명해야 서로 데이터가 오간다(두 모듈이 같은 값을 읽는다). 값이 없으면 store release만 막고 나머지는 그대로다.
val uploadSigning = listOf("store.upload.keystore.file", "store.upload.keystore.password", "store.upload.key.alias", "store.upload.key.password")
    .associateWith { localProperties.getProperty(it, "").trim() }
val hasUploadSigning = uploadSigning.values.all { it.isNotEmpty() }
if (!hasUploadSigning &&
    gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) && !it.contains("mine", ignoreCase = true) }
) {
    val missing = uploadSigning.filterValues { it.isEmpty() }.keys.joinToString()
    throw GradleException("local.properties에 $missing 값이 없어 store release를 서명할 수 없습니다.")
}

// 폰/워치 공용 버전 — 값은 루트 gradle.properties 한 곳에서만 올린다(폰 앱과 같은 버전을 써야 서로 맞는
// 빌드인지 바로 알 수 있다).
val appVersionName: String by project
val appVersionCode: String by project

// Google Play용 store 빌드만 따로 쓰는 버전(루트 gradle.properties).
val storeVersionName: String by project
val storeWearVersionCode: String by project

android {
    namespace = "com.golfrecorder.wear"
    compileSdk = 36

    defaultConfig {
        // Play Services의 Wearable Data Layer(DataClient/MessageClient)는 DataItem/메시지를
        // "패키지명(applicationId) + 서명"이 같은 앱에게만 전달한다 — 워치 앱을 별도
        // 모듈(namespace는 다르게 유지)로 만들었더라도 applicationId는 폰 앱과 반드시
        // 같아야 두 기기 간 데이터가 실제로 전달된다. 이전에 com.golfrecorder.wear로
        // 다르게 잡았다가 조용히(에러 없이) 동기화가 전혀 안 되는 문제가 있었다.
        //
        // 주의: 서명도 폰과 같아야 한다 — debug는 둘 다 디버그 키로, store release는 둘 다
        // local.properties의 같은 업로드 키로 서명한다. 한쪽만 바꿔 서명이 갈라지면 이 버그가
        // 에러 없이 그대로 재발한다. 또한 두 모듈이 이제 같은 applicationId를 쓰므로, adb로
        // 설치할 때는 항상 `-s <기기 시리얼>`을 명시해서 엉뚱한 기기에 잘못 설치되지
        // 않게 한다(폰용 APK를 워치에, 혹은 그 반대로 설치하면 그 기기의 기존 앱을
        // 덮어써버릴 수 있다).
        applicationId = "com.golfrecorder"
        minSdk = 30
        targetSdk = 34
        versionCode = appVersionCode.toInt()
        versionName = appVersionName
    }

    signingConfigs {
        if (hasUploadSigning) {
            create("upload") {
                storeFile = rootProject.file(uploadSigning.getValue("store.upload.keystore.file"))
                storePassword = uploadSigning.getValue("store.upload.keystore.password")
                keyAlias = uploadSigning.getValue("store.upload.key.alias")
                keyPassword = uploadSigning.getValue("store.upload.key.password")
            }
        }
    }

    // 폰 앱(:app)과 같은 flavor — applicationId가 폰의 같은 flavor와 똑같아야 데이터가 오간다(위 주의 참고).
    // mine은 com.golfrecorder 그대로, store는 Google Play용.
    flavorDimensions += "dist"
    productFlavors {
        create("mine") {
            dimension = "dist"
            isDefault = true
        }
        create("store") {
            dimension = "dist"
            applicationId = "com.dayfly2u.kgolf"
            versionCode = storeWearVersionCode.toInt()
            versionName = storeVersionName
            // 2026-08-31부터 Play는 Wear OS 앱에 API 35 이상을 요구한다.
            targetSdk = 35
            // release에만 쓰인다 — debug 빌드는 지금처럼 디버그 키로 서명한다.
            signingConfig = signingConfigs.findByName("upload")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.wear.compose.material)
    implementation(libs.wear.compose.foundation)
    implementation(libs.play.services.wearable)
    implementation(libs.play.services.location)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
