import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val localProps = Properties().also { props ->
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { props.load(it) }
}

android {
    namespace = "com.studyontv.tv"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.studyontv.tv"
        minSdk = 21          // Android 5.0
        targetSdk = 34
        testInstrumentationRunner = "com.studyontv.tv.RegressionInstrumentation"
        versionCode = 73
        versionName = "0.5.26"
        // Gói có màn hình chính TV được bật true trong buildType desktop
        buildConfigField("boolean", "DESKTOP", "false")
        // Phiên bản riêng tư chỉ cục bộ (EU Local-Only, Issue #175): truyền -PlocalOnly=true để tắt hoàn toàn kết nối/báo cáo ra Internet
        val localOnly = (project.findProperty("localOnly")?.toString()?.toBoolean() == true) ||
            (System.getenv("LOCAL_ONLY")?.equals("true", ignoreCase = true) == true)
        buildConfigField("boolean", "LOCAL_ONLY", localOnly.toString())
        // Địa chỉ/token mặc định để gửi log lỗi: lấy từ local.properties hoặc biến môi trường (không lưu vào repo),
        // để trống nghĩa là không cài sẵn — thiết bị chỉ giữ log cục bộ hoặc phụ huynh tự điền trong bảng quản trị.
        val crashEndpoint = if (localOnly) "" else (localProps.getProperty("CRASH_ENDPOINT") ?: System.getenv("CRASH_ENDPOINT") ?: "")
        val crashToken = if (localOnly) "" else (localProps.getProperty("CRASH_TOKEN") ?: System.getenv("CRASH_TOKEN") ?: "")
        buildConfigField("String", "CRASH_ENDPOINT", "\"$crashEndpoint\"")
        buildConfigField("String", "CRASH_TOKEN", "\"$crashToken\"")
    }

    flavorDimensions += "device"
    productFlavors {
        create("tv") {
            dimension = "device"
            applicationId = "com.studyontv.tv"
        }
        create("mobile") {
            dimension = "device"
            applicationId = "com.studyontv.mobile"
        }
    }

    signingConfigs {
        create("release") {
            val ks = localProps.getProperty("KEYSTORE_PATH", "")
            if (ks.isNotEmpty()) {
                storeFile = file(ks)
                storePassword = localProps.getProperty("KEYSTORE_PASS")
                keyAlias = localProps.getProperty("KEY_ALIAS")
                keyPassword = localProps.getProperty("KEY_PASS")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = false
            val cfg = signingConfigs.getByName("release")
            if (cfg.storeFile != null) signingConfig = cfg
        }
        // Gói có màn hình chính TV: gói mặc định không khai báo HOME (một số kho ứng dụng TV từ chối cài đặt),
        // người dùng cần màn hình chính có thể tải bản desktop trên GitHub Release (mã nguồn ở src/desktop/).
        // Package và versionCode trùng với bản thường để có thể cài đè qua lại mà không mất dữ liệu phụ huynh.
        create("desktop") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            // Gói thử nghiệm nội bộ: gắn hậu tố phiên bản và nhãn biểu tượng để phụ huynh dễ phân biệt với bản mặc định
            versionNameSuffix = "-beta"
            buildConfigField("boolean", "DESKTOP", "true")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    kotlinOptions {
        jvmTarget = "1.8"
    }

    lint {
        abortOnError = false
    }

    buildFeatures {
        buildConfig = true
    }

    testOptions {
        // Để các unit test thuần JVM trả về giá trị mặc định khi gặp phương thức rỗng của Android SDK thay vì ném RuntimeException("Stub!")
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    // Đã loại bỏ Tencent Bugly AAR để đảm bảo quyền riêng tư, không gửi log ra ngoài
    testImplementation("junit:junit:4.13.2")
}

// Đồng bộ trang web và ngân hàng câu hỏi vào assets (repo chỉ duy trì các nguồn gốc app/web, admin, data/seed.json, data/holidays)
val repoRoot = rootProject.projectDir.parentFile.parentFile
val syncWebAssets by tasks.registering(Sync::class) {
    from(File(repoRoot, "app/web")) { into("web") }
    from(File(repoRoot, "admin")) { into("admin") }
    from(File(repoRoot, "data/seed.json")) { rename { "questions.json" } }
    from(File(repoRoot, "shared/katex")) { into("web/assets/vendor/katex") }
    from(File(repoRoot, "shared/math.js")) { into("web/assets/js") }
    from(File(repoRoot, "data/holidays")) { into("holidays") }
    into(layout.projectDirectory.dir("src/main/assets"))
}

tasks.named("preBuild") { dependsOn(syncWebAssets) }
