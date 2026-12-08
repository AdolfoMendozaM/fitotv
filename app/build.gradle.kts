import java.util.Base64
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Dos versiones de la misma app, del mismo código (todo lo de pantallas, guía y ajustes es compartido):
// - BETA (la de siempre): cada quien agrega y administra sus listas.
// - Lanzamiento (-Pfitotv.lanzamiento=true): se entra con el usuario y la contraseña que da Fito,
//   las listas llegan del portal y los perfiles se guardan en la cuenta.
val lanzamiento = (findProperty("fitotv.lanzamiento") as String?) == "true"

android {
    namespace = "com.fitotv"
    compileSdk = 36

    defaultConfig {
        // Cada versión con su propio nombre de paquete: se pueden tener las dos instaladas en la misma tele.
        applicationId = if (lanzamiento) "com.fitotv.familia" else "com.fitotv.app"
        // Android 6 o más nuevo: Compose 1.10 lo pide (los Fire TV Stick de 1.ª y 2.ª generación, de 2014 a 2017, se
        // quedan con la versión que ya tienen).
        minSdk = 23
        targetSdk = 36
        versionCode = (System.getenv("FITOTV_VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("FITOTV_VERSION_NAME") ?: "1.0.0"
        buildConfigField("boolean", "LANZAMIENTO", lanzamiento.toString())
        // Dirección del portal (cuentas y listas). Se cambia al publicar sin tocar el código.
        buildConfigField("String", "PORTAL_URL", "\"" + (System.getenv("FITOTV_PORTAL_URL") ?: "https://fitotv-portal.workers.dev") + "\"")
        manifestPlaceholders["appName"] = if (lanzamiento) "FitoTV" else "FitoTV Beta"
    }

    // Firma de la familia: llave privada guardada en los secretos de GitHub (nunca en el repositorio).
    // Todas las versiones se firman con ella para que se instalen encima sin borrar nada.
    val keystoreB64 = System.getenv("FITOTV_KEYSTORE_B64")
    val hasFamilyKey = !keystoreB64.isNullOrBlank()
    signingConfigs {
        if (hasFamilyKey) {
            create("familia") {
                val out = layout.buildDirectory.file("fitotv-release.keystore").get().asFile
                out.parentFile.mkdirs()
                out.writeBytes(Base64.getDecoder().decode(keystoreB64!!.trim()))
                storeFile = out
                storePassword = System.getenv("FITOTV_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("FITOTV_KEY_ALIAS")
                keyPassword = System.getenv("FITOTV_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Sin la llave el instalable sale sin firmar y el flujo de GitHub se detiene antes de publicarlo.
            if (hasFamilyKey) signingConfig = signingConfigs.getByName("familia")
        }
        // Igual a la que se publica (compactada y sin depuración) pero firmada con la llave de prueba:
        // solo sirve para medir en el emulador qué tan fluida va la app.
        create("medicion") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".medicion"
            matchingFallbacks += listOf("release")
        }
        debug {
            // Versión de prueba (com.fitotv.app.dev): llave de depuración normal de Android.
            applicationIdSuffix = ".dev"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Dos versiones del mismo código:
    // - github: se instala por Downloader y se actualiza desde Ajustes → Actualizar FitoTV.
    // - amazon: se publica en la tienda de Amazon y se actualiza por la tienda.
    flavorDimensions += "tienda"
    productFlavors {
        create("github") {
            dimension = "tienda"
            buildConfigField("boolean", "SELF_UPDATE", "true")
        }
        create("amazon") {
            dimension = "tienda"
            buildConfigField("boolean", "SELF_UPDATE", "false")
        }
    }

    lint {
        // Media3 marca varias funciones como "inestables"; no deben frenar la compilación.
        checkReleaseBuilds = false
        abortOnError = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Compose 1.10 (dic 2025): las filas que vienen se arman por partes en los ratos libres de cada cuadro («pausable
    // composition» en el prefetch), en lugar de armarse completas en el cuadro en que entran a la pantalla.
    val composeBom = platform("androidx.compose:compose-bom:2025.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.annotation:annotation-experimental:1.4.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    // Instala los perfiles de compilación (los de Compose y los de la app) aunque la app no venga de una tienda.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    val media3 = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")
    // Sonido que muchas teles no saben tocar solas (Dolby AC-3/E-AC-3, MP2, DTS), con FFmpeg.
    // Versión armada por Jellyfin para Media3 1.5 (sirve para 1.5.x); al subir Media3 hay que subir esta.
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("org.nanohttpd:nanohttpd:2.3.1")

    testImplementation("junit:junit:4.13.2")
}
