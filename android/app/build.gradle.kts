import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.namulabs.sncnow"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.namulabs.sncnow"
        minSdk = 26
        targetSdk = 35
        // 새 버전을 낼 때마다 둘 다 올림 (versionCode 가 그대로면 업데이트가 설치되지 않음)
        versionCode = (findProperty("testCode") as String?)?.toInt() ?: 5
        versionName = (findProperty("testVersion") as String?) ?: "1.3.2"
        // 업데이트 시험에서만: 가짜 릴리스 서버 주소 (배포판은 빈칸 = 실제 주소)
        buildConfigField("String", "UPDATE_BASE", "\"" + ((findProperty("updateBase") as String?) ?: "") + "\"")
    }
    // 배포 키: android/signing/keystore.properties + release.jks (저장소에 넣지 말 것 · 잃어버리면 업데이트 불가). 없으면 debug 키
    val ksFile = rootProject.file("signing/keystore.properties")
    val ks = Properties().apply { if (ksFile.exists()) ksFile.inputStream().use { load(it) } }
    signingConfigs {
        if (ksFile.exists()) create("release") {
            storeFile = rootProject.file("signing/" + ks.getProperty("storeFile"))
            storePassword = ks.getProperty("storePassword")
            keyAlias = ks.getProperty("keyAlias")
            keyPassword = ks.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    // 실제 서버와 주고받는 시험 (-Pe2e). 배포판에는 들어가지 않음
    if (project.hasProperty("e2e")) sourceSets.getByName("release") { java.srcDir("src/e2e/java"); manifest.srcFile("src/e2e/AndroidManifest.xml") }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    testOptions { unitTests.isReturnDefaultValues = true }
    packaging {
        resources {
            excludes += listOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.md", "META-INF/INDEX.LIST")
        }
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // 프로토콜
    implementation("com.github.mwiede:jsch:0.2.21")            // SFTP (curve25519 · ed25519 · aes-gcm)
    implementation("commons-net:commons-net:3.11.1")           // FTP · FTPS
    implementation("com.squareup.okhttp3:okhttp:4.12.0")       // WebDAV
    implementation("com.hierynomus:smbj:0.13.0")               // SMB 2/3 (+ bouncycastle · mbassador · asn-one)
    implementation("com.google.zxing:core:3.5.3")              // 접속 주소 QR 코드

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")               // 단위 시험에서 진짜 org.json (Android 스텁 대신)
}

