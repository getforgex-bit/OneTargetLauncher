import org.gradle.internal.os.OperatingSystem

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// ---------------------------------------------------------------------------
// Núcleo Rust (../core) -> libonetarget_core.so, empaquetada como jniLib.
// Requisitos: rustup target add aarch64-linux-android + NDK (ndkVersion abajo).
// ---------------------------------------------------------------------------
val rustDir = rootProject.file("core")
val rustJniLibs = layout.buildDirectory.dir("rustJniLibs")
val rustTarget = "aarch64-linux-android"
val rustAbi = "arm64-v8a"
val rustApi = 26

android {
    namespace = "com.forgex.onetarget"
    compileSdk = 35
    ndkVersion = "27.3.13750724"

    defaultConfig {
        applicationId = "com.forgex.onetarget"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "0.3.0"
        // El Redmi Note 13 Pro (y casi todo Android actual) es arm64.
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    sourceSets["main"].jniLibs.srcDir(rustJniLibs)

    // estandar: sin servicio de accesibilidad (se instala sin que Play Protect lo bloquee).
    // gestos:   añade el servicio opcional que reproduce Atrás/Inicio/Notificaciones en los bordes.
    flavorDimensions += "variante"
    productFlavors {
        create("estandar") {
            dimension = "variante"
            buildConfigField("boolean", "GESTURE_SERVICE", "false")
        }
        create("gestos") {
            dimension = "variante"
            versionNameSuffix = "-gestos"
            buildConfigField("boolean", "GESTURE_SERVICE", "true")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Firmado con la clave debug para poder instalarlo directamente (uso personal).
            // Para distribuirlo, sustituir por una signingConfig propia.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
}

val cargoBuild by tasks.registering(Exec::class) {
    description = "Compila el núcleo Rust para Android ($rustAbi)."
    group = "build"
    val ndkDir = android.ndkDirectory
    val os = OperatingSystem.current()
    val host = when {
        os.isWindows -> "windows-x86_64"
        os.isMacOsX -> "darwin-x86_64"
        else -> "linux-x86_64"
    }
    val bin = File(ndkDir, "toolchains/llvm/prebuilt/$host/bin")
    val clang = File(bin, "$rustTarget$rustApi-clang" + if (os.isWindows) ".cmd" else "")
    val envKey = rustTarget.uppercase().replace('-', '_')

    workingDir = rustDir
    environment("CARGO_TARGET_${envKey}_LINKER", clang.absolutePath)
    environment("CC_${rustTarget.replace('-', '_')}", clang.absolutePath)
    environment("AR_${rustTarget.replace('-', '_')}", File(bin, "llvm-ar").absolutePath)
    // Alineación de 16 KB: obligatoria en dispositivos Android 15+ con páginas de 16 KB.
    environment("CARGO_TARGET_${envKey}_RUSTFLAGS", "-C link-arg=-Wl,-z,max-page-size=16384")
    commandLine("cargo", "build", "--release", "--locked", "--target", rustTarget)

    inputs.dir(rustDir.resolve("src"))
    inputs.files(rustDir.resolve("Cargo.toml"), rustDir.resolve("Cargo.lock"))
    outputs.file(rustDir.resolve("target/$rustTarget/release/libonetarget_core.so"))
}

val copyRustLib by tasks.registering(Copy::class) {
    dependsOn(cargoBuild)
    from(rustDir.resolve("target/$rustTarget/release/libonetarget_core.so"))
    into(rustJniLibs.map { it.dir(rustAbi) })
}

tasks.named("preBuild") { dependsOn(copyRustLib) }
