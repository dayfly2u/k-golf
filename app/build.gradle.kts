import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.serialization)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// store 빌드의 지도 키. mine 키로 대신하지 않는다 — 콘솔에서 패키지명+서명으로 제한한 키라 섞이면 지도가 안 뜨거나
// 내 폰용 키가 배포된다. 카카오 SDK는 빈 키면 앱을 시작할 때 바로 죽으므로, 키가 없으면 debug는 임시 값으로 지도만
// 안 나오게 하고 release는 빌드를 막는다.
fun storeKey(name: String): String {
    val value = localProperties.getProperty(name, "").trim()
    if (value.isNotEmpty()) return value
    val tasks = gradle.startParameter.taskNames
    if (tasks.any { it.contains("release", ignoreCase = true) && !it.contains("mine", ignoreCase = true) }) {
        throw GradleException("local.properties에 $name 값이 없어 store release를 만들 수 없습니다.")
    }
    if (tasks.any { it.contains("store", ignoreCase = true) }) {
        logger.warn("경고: local.properties에 $name 값이 없어 store 빌드에서 지도가 나오지 않습니다.")
    }
    return "KEY_NOT_SET"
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

// 폰/워치 공용 버전 — 값은 루트 gradle.properties 한 곳에서만 올린다.
val appVersionName: String by project
val appVersionCode: String by project

// Google Play용 store 빌드만 따로 쓰는 버전(루트 gradle.properties).
val storeVersionName: String by project
val storePhoneVersionCode: String by project

android {
    namespace = "com.golfrecorder"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.golfrecorder"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode.toInt()
        versionName = appVersionName

        buildConfigField(
            "String",
            "KAKAO_NATIVE_APP_KEY",
            "\"${localProperties.getProperty("kakao.native.app.key", "")}\"",
        )
        buildConfigField(
            "String",
            "YOUTUBE_API_KEY",
            "\"${localProperties.getProperty("youtube.api.key", "")}\"",
        )
        manifestPlaceholders["googleMapsApiKey"] =
            localProperties.getProperty("google.maps.api.key", "")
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

    // mine: 내 폰용. applicationId가 바뀌면 다른 앱으로 설치돼 쌓인 라운딩 기록을 못 보므로 com.golfrecorder를
    //       절대 바꾸지 않는다.
    // store: Google Play용. 한 번 올리면 applicationId를 바꿀 수 없다. 워치(:wear)의 store와 항상 같아야 한다.
    flavorDimensions += "dist"
    productFlavors {
        create("mine") {
            dimension = "dist"
            isDefault = true
            // 매달 1일 k-drive 백업(월간 리포트용) 접속 정보. 비어 있으면 백업을 하지 않는다.
            buildConfigField("String", "KDRIVE_BACKUP_URL", "\"${localProperties.getProperty("kdrive.backup.url", "").trim()}\"")
            buildConfigField("String", "KDRIVE_BACKUP_USER", "\"${localProperties.getProperty("kdrive.backup.user", "").trim()}\"")
            buildConfigField("String", "KDRIVE_BACKUP_PASSWORD", "\"${localProperties.getProperty("kdrive.backup.password", "").trim()}\"")
        }
        create("store") {
            dimension = "dist"
            applicationId = "com.dayfly2u.kgolf"
            versionCode = storePhoneVersionCode.toInt()
            versionName = storeVersionName
            // release에만 쓰인다 — debug 빌드는 지금처럼 디버그 키로 서명한다.
            signingConfig = signingConfigs.findByName("upload")
            buildConfigField("String", "KAKAO_NATIVE_APP_KEY", "\"${storeKey("store.kakao.native.app.key")}\"")
            // search.list 하루 할당량을 모든 사용자가 나눠 쓰게 되므로 store에는 유튜브 키를 넣지 않는다 — 키가 비어
            // 있으면 앱 안 검색이 숨고, 대신 유튜브 앱의 공유(ShareLinkActivity)로 영상을 받는다.
            buildConfigField("String", "YOUTUBE_API_KEY", "\"\"")
            manifestPlaceholders["googleMapsApiKey"] = storeKey("store.google.maps.api.key")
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

    // 앱 언어를 폰 언어와 다르게 고를 수 있으니 Play가 한 언어만 내려보내지 않게 한다.
    bundle {
        language { enableSplit = false }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// 평문 http를 k-drive 한 곳에만 허용하는 네트워크 설정. 공개 저장소라 서버 주소를 적지 않고 local.properties에서 만든다.
abstract class KDriveNetworkConfigTask : DefaultTask() {
    @get:Input abstract val host: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun write() {
        val domain = if (host.get().isEmpty()) "" else
            "<domain-config cleartextTrafficPermitted=\"true\"><domain>${host.get()}</domain></domain-config>"
        outputDir.file("xml/kdrive_network_security.xml").get().asFile.apply { parentFile.mkdirs() }
            .writeText("<network-security-config>$domain</network-security-config>")
    }
}

androidComponents {
    onVariants(selector().withFlavor("dist" to "mine")) { variant ->
        val task = tasks.register<KDriveNetworkConfigTask>("${variant.name}KDriveNetworkConfig") {
            host.set(localProperties.getProperty("kdrive.backup.url", "").trim().substringAfter("://").substringBefore(":").substringBefore("/"))
        }
        variant.sources.res?.addGeneratedSourceDirectory(task, KDriveNetworkConfigTask::outputDir)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.core)
    debugImplementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kakao.maps.sdk)
    implementation(libs.play.services.location)
    implementation(libs.play.services.wearable)
    implementation(libs.play.services.maps)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.retrofit.core)
    implementation(libs.retrofit.kotlinx.serialization.converter)
    implementation(libs.okhttp.core)
    implementation(libs.coil.compose)
    // 월간 k-drive 백업(mine 빌드 전용)
    "mineImplementation"(libs.androidx.work.runtime.ktx)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.junit)
}
