import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.coffeelabs.monitor"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.coffeelabs.helio"
        minSdk = 29
        targetSdk = 35
        versionCode = 6
        versionName = "1.4.0"

        // Canal do APK. "teste" (padrão): o Hélio se atualiza sozinho pelo repositório privado.
        // "vitrine" (-Pcanal=vitrine): versão pública; as atualizações chegam pelo app CoffeeLabs
        // e o nome do repositório privado nem entra no APK.
        val vitrine = (project.findProperty("canal") as String?) == "vitrine"
        buildConfigField("boolean", "VITRINE", vitrine.toString())

        // ouvido do Hélio (Vosk) tem biblioteca nativa: só as versões de celular ARM entram no APK (menos peso)
        // 1.17.1: só 64 bits (todo celular atual; o S25 FE é arm64). O APK passou de 80 MB e a atualização sozinha parou;
        // tirar o armeabi-v7a corta uns 17 MB (Vosk, OCR e C++ em dobro)
        ndk { abiFilters += listOf("arm64-v8a") }
        buildConfigField("String", "UPDATE_REPO", if (vitrine) "\"\"" else "\"vtferrari99-hub/Helio-Monitor\"")

        // óculos Ray-Ban Meta (0.99.0): no modo desenvolvedor do Meta AI o registro não usa credencial (os dois ficam "0")
        manifestPlaceholders["mwdat_application_id"] = "0"
        manifestPlaceholders["mwdat_client_token"] = "0"
    }

    // Chave fixa para o APK instalar por cima da versão anterior.
    // Vem de variáveis de ambiente (segredos do GitHub); sem elas, usa a chave de teste.
    // Chave fixa, própria do Hélio: vem dos segredos do GitHub (HELIO_KEYSTORE_B64 e HELIO_KEYSTORE_PASSWORD).
    // Sem eles, usa a chave de teste (aí precisa desinstalar antes de atualizar).
    val ksPath = System.getenv("HELIO_KEYSTORE")
    signingConfigs {
        if (ksPath != null && file(ksPath).exists()) {
            create("helio") {
                storeFile = file(ksPath)
                storePassword = System.getenv("HELIO_KEYSTORE_PASSWORD")?.trim()
                keyAlias = System.getenv("HELIO_KEY_ALIAS") ?: "helio"
                keyPassword = (System.getenv("HELIO_KEY_PASSWORD") ?: System.getenv("HELIO_KEYSTORE_PASSWORD"))?.trim()
            }
        }
    }

    buildTypes {
        release {
            // R8 tira o código que não é usado e encolhe o app (de ~29 MB para poucos MB)
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("helio") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // testes de JVM: as classes do Android respondem com valores padrão (o Hélio só precisa da lógica)
    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    // 2.5.0: os blocos do mapa do chat Earth são lidos direto do APK, pela posição (não podem ser comprimidos)
    androidResources { noCompress += "bin" }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Bouncy Castle (Wallet, 1.2.0) e jspecify trazem o mesmo manifesto OSGi: o app não usa, fica fora do APK
    packaging {
        // 1.17.1: as tabelas do Picnic (assinatura pós-quântica do Bouncy Castle, ~1 MB) não são usadas pelo Hélio
        resources { excludes += setOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF", "org/bouncycastle/pqc/crypto/picnic/**") }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.06.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.0")
    implementation("androidx.work:work-runtime-ktx:2.10.1")

    // câmeras ao vivo (RTSP)
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-rtsp:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")

    // backup no Drive: só a tela de permissão do Google (o Hélio pede apenas a pasta do próprio app)
    implementation("com.google.android.gms:play-services-auth:21.6.0")

    // escuta "Hélio, …": reconhecimento de voz offline (Vosk, Apache 2.0). O pacote de português não vem no APK:
    // entra pela pasta Download ou pelo conector "Ouvido do Hélio", conferido pelo SHA-256.
    implementation("com.alphacephei:vosk-android:0.3.47@aar")
    // cérebro do Hélio (0.69.0): LiteRT-LM roda o EmbeddingGemma 2 no celular (o modelo é baixado à parte, conferido pelo SHA-256)
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.19.1")
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    // chat Campo (0.95.0): mapa pela câmera. Só o rastreio do celular (sem nuvem); o componente de RA vem da loja do Google
    implementation("com.google.ar:core:1.45.0")
    // óculos Ray-Ban Meta (0.99.0): kit oficial da Meta (Device Access Toolkit), só o núcleo e a câmera
    implementation("com.meta.wearable:mwdat-core:1.1.0")
    implementation("com.meta.wearable:mwdat-camera:1.1.0")
    // "ler isso": texto lido no celular (modelo embutido no APK, sem download e sem internet)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // "ler QR": ZXing, Java puro, sem internet (1.2.0: também desenha o QR do endereço da Wallet)
    implementation("com.google.zxing:core:3.5.3")
    // Wallet (1.2.0): Bouncy Castle, Java puro e sem internet. Só a API leve: Ed25519 (endereço Solana) e scrypt (senha do backup)
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

// mostra no log do GitHub quais comandos falharam
tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = true
    }
}
