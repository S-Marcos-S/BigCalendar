import java.util.Properties

// Caminho: app/build.gradle.kts

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    // Required with recent Kotlin/Compose versions
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.protobuf)
}

val gitCommitSha: String = providers.environmentVariable("GITHUB_SHA").orNull?.ifBlank { null } ?: runCatching {
    providers.exec {
        commandLine("git", "rev-parse", "HEAD")
    }.standardOutput.asText.get().trim()
}.getOrDefault("")

val gitBranchName: String = providers.environmentVariable("GITHUB_REF_NAME").orNull?.ifBlank { null } ?: runCatching {
    providers.exec {
        commandLine("git", "rev-parse", "--abbrev-ref", "HEAD")
    }.standardOutput.asText.get().trim()
}.getOrDefault("")

val isBetaBuild: Boolean = gitBranchName == "test" || gitBranchName.startsWith("test/") || gitBranchName.contains("beta")

val buildTimeMillis: Long = System.currentTimeMillis()

fun escapeBuildConfigString(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"")

val aptabaseAppKey: String = (System.getenv("APTABASE_APP_KEY")
    ?: providers.gradleProperty("APTABASE_APP_KEY").orNull
    ?: "").trim()
val aptabaseHost: String = (System.getenv("APTABASE_HOST")
    ?: providers.gradleProperty("APTABASE_HOST").orNull
    ?: "").trim()
val sentryDsn: String = (System.getenv("SENTRY_DSN")
    ?: providers.gradleProperty("SENTRY_DSN").orNull
    ?: "").trim()

android {
    namespace = "com.mss.thebigcalendar"
    compileSdk = 36

    sourceSets {
        getByName("main") {
            java.srcDirs("build/generated/source/proto/main/java")
        }
    }

    defaultConfig {
        applicationId = "com.mss.thebigcalendar"
        minSdk = 26
        targetSdk = 36
        versionCode = 65
        versionName = "1.8.20"

        buildConfigField("String", "GIT_SHA", "\"$gitCommitSha\"")
        buildConfigField("Long", "BUILD_TIME_MILLIS", "${buildTimeMillis}L")
        buildConfigField("Boolean", "IS_BETA_BUILD", "$isBetaBuild")
        buildConfigField("String", "APTABASE_APP_KEY", "\"${escapeBuildConfigString(aptabaseAppKey)}\"")
        buildConfigField("String", "APTABASE_HOST", "\"${escapeBuildConfigString(aptabaseHost)}\"")
        buildConfigField("String", "SENTRY_DSN", "\"${escapeBuildConfigString(sentryDsn)}\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        resourceConfigurations += listOf("pt", "en", "es", "fr", "de", "it", "ja", "ru", "zh-rCN")
    }

    // Adicione este bloco para carregar as propriedades da sua keystore
    val keystorePropertiesFile = when {
        rootProject.file("keystore.properties").exists() -> rootProject.file("keystore.properties")
        file("keystore.properties").exists() -> file("keystore.properties")
        rootProject.file("app/keystore.properties").exists() -> rootProject.file("app/keystore.properties")
        else -> rootProject.file("keystore.properties")
    }
    val keystoreProperties = Properties()
    if (keystorePropertiesFile.exists()) {
        keystoreProperties.load(keystorePropertiesFile.inputStream())
    }

    signingConfigs {
        create("release") {
            keyAlias = keystoreProperties.getProperty("keyAlias") ?: ""
            keyPassword = keystoreProperties.getProperty("keyPassword") ?: ""
            val storeFilePath = keystoreProperties.getProperty("storeFile")
            if (!storeFilePath.isNullOrBlank()) {
                val candidate1 = file(storeFilePath)
                val candidate2 = rootProject.file(storeFilePath)
                val candidate3 = file("key01.jks")
                val candidate4 = rootProject.file("app/key01.jks")
                storeFile = when {
                    candidate1.exists() -> candidate1
                    candidate2.exists() -> candidate2
                    candidate3.exists() -> candidate3
                    candidate4.exists() -> candidate4
                    else -> candidate1
                }
            }
            storePassword = keystoreProperties.getProperty("storePassword") ?: ""
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Adicione esta linha para usar a configuração de assinatura
            signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        // Esta linha continua sendo necessária para o Android Gradle Plugin
        compose = true
        buildConfig = true
    }

    // CORREÇÃO: Este bloco foi removido, pois o novo plugin gerencia isso.
    // composeOptions {
    //     kotlinCompilerExtensionVersion = "1.5.10"
    // }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1,DEPENDENCIES}"
            excludes += "/META-INF/LICENSE*"
            excludes += "/META-INF/NOTICE*"
            excludes += "/META-INF/*.version"
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

protobuf {
    protoc {
        artifact = libs.protobuf.protoc.get().toString()
    }
    generateProtoTasks {
        all().forEach { task ->
            task.builtins {
                findByName("java")?.option("lite") ?: create("java") {
                    option("lite")
                }
            }
        }
    }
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

    // Open-source opt-in telemetry and error monitoring (Aptabase + GlitchTip/Sentry SDK)
    implementation(libs.aptabase.kotlin)
    implementation(libs.sentry.android)

    // Dependências de ViewModel e Ícones
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.0")
    implementation("androidx.compose.material:material-icons-extended")

    // Dependências do DataStore
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.datastore.core)

    // Dependência do Protobuf para o Proto DataStore
    implementation(libs.protobuf.kotlin.lite)
    implementation(libs.places)

    // Dependências para o Login com Google e API do Calendar
    implementation(libs.google.auth)
    implementation(libs.google.api.client.android)
    implementation("com.google.http-client:google-http-client-android:1.42.3")
    implementation(libs.google.api.services.calendar)
    implementation("com.google.apis:google-api-services-drive:v3-rev20220815-2.0.0")
    
    // WorkManager para sincronização em background
    implementation("androidx.work:work-runtime-ktx:2.9.0")
    
    // Biblioteca para gráficos
    implementation("com.github.PhilJay:MPAndroidChart:v3.1.0")
    
    // Dependência do Gson para leitura do arquivo JSON
    implementation("com.google.code.gson:gson:2.10.1")
    implementation(libs.androidx.tools.core)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui)
    
    // Dependências para geração de PDF
    implementation("com.itextpdf:itext7-core:7.2.5")
    implementation("com.itextpdf:kernel:7.2.5")
    implementation("com.itextpdf:io:7.2.5")
    implementation("com.itextpdf:layout:7.2.5")
    implementation(libs.slf4j.android)
    implementation(libs.androidx.compose.ui.text)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.room.ktx)
    implementation(libs.play.services.drive)

    // Test dependencies
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}