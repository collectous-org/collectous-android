plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("com.vanniktech.maven.publish")
}

group = "com.collectous"
version = "1.0.0"

android {
    namespace = "com.collectous"
    compileSdk = 36
    defaultConfig {
        minSdk = 21
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("String", "SDK_VERSION", "\"1.0.0\"")
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlin { jvmToolchain(17) }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8) }
}

dependencies {
    // Compose اختياريّ: Modifier.collectousMask() يُصرَّف ضدّه ولا يُفرض على تطبيقٍ بلا Compose
    compileOnly("androidx.compose.ui:ui:1.7.8")
}

// Maven Central (Central Portal) — يرفض أيَّ حزمةٍ ينقصها توقيعٌ أو javadoc أو developers/scm في
// الـPOM. الإضافةُ تُكمل الثلاثة وترفع وتُطلق بأمرٍ واحد:
//   ./gradlew :collectous:publishAndReleaseToMavenCentral
// المفاتيحُ (mavenCentralUsername/Password وsigningInMemoryKey…) في ~/.gradle/gradle.properties
// لا هنا — ⚠️ لو دخلت هذا الملفَّ لنُشرت مع المستودع العام.
mavenPublishing {
    configure(
        com.vanniktech.maven.publish.AndroidSingleVariantLibrary(
            variant = "release",
            sourcesJar = true,
            publishJavadocJar = true,
        )
    )
    publishToMavenCentral(automaticRelease = true)
    signAllPublications()
    coordinates("com.collectous", "collectous-android", "1.0.0")
    pom {
        name.set("Collectous for Android")
        description.set("In-app bug reports and feedback — screenshot, device details and logs.")
        url.set("https://collectous.com/docs/mobile/android/")
        inceptionYear.set("2026")
        licenses { license { name.set("MIT"); url.set("https://opensource.org/licenses/MIT"); distribution.set("repo") } }
        developers { developer { id.set("collectous"); name.set("Collectous"); url.set("https://collectous.com") } }
        scm {
            url.set("https://github.com/collectous-org/collectous-android")
            connection.set("scm:git:https://github.com/collectous-org/collectous-android.git")
            developerConnection.set("scm:git:ssh://git@github.com/collectous-org/collectous-android.git")
        }
    }
}
