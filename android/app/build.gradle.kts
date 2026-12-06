plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Supabase 값은 루트 .env 에서 읽음 (web/iOS 와 같은 값)
val env = rootProject.file("../.env").takeIf { it.exists() }?.readLines().orEmpty()
    .filter { "=" in it && !it.trimStart().startsWith("#") }
    .associate { it.substringBefore("=").trim() to it.substringAfter("=").trim().trim('"') }
fun need(k: String) = env[k]?.takeIf { it.isNotBlank() } ?: throw GradleException("루트 .env 에 $k 가 없음 (.env.example 참고)")

android {
    namespace = "com.example.voca"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "com.example.voca"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "SUPABASE_URL", "\"${need("SUPABASE_URL")}\"")
        buildConfigField("String", "SUPABASE_KEY", "\"${need("VITE_SUPABASE_PUBLISHABLE_KEY")}\"")
    }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("io.github.jan-tennert.supabase:auth-kt:3.9.0")
    implementation("io.ktor:ktor-client-okhttp:3.6.0")
}
