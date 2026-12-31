import org.gradle.jvm.tasks.Jar
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    compileOnly(project(":core:media-contract"))
    implementation(project(":extractor:facebook"))

    // Shared dependencies already bundled in :app remain compileOnly so extractors.dex stays minimal
    compileOnly(libs.okhttp)
    compileOnly(libs.org.json)
    compileOnly(libs.jsoup)
    compileOnly(libs.gson)
    compileOnly(libs.kotlinx.coroutines.core)
}

val buildExtractorDex = tasks.register<JavaExec>("buildExtractorDex") {
    group = "build"
    description = "Compiles :vedinsta-library and :extractor:facebook into a standalone extractors.dex"

    val libJarTask = tasks.named<Jar>("jar")
    val fbJarTask = project(":extractor:facebook").tasks.named<Jar>("jar")
    dependsOn(libJarTask, fbJarTask)

    val outputDir = layout.buildDirectory.dir("outputs/dex")
    val outputDex = outputDir.map { it.file("extractors.dex") }
    outputs.file(outputDex)

    val localPropsFile = rootProject.file("local.properties")
    val sdkDirPath: String? = if (localPropsFile.exists()) {
        Properties().apply {
            FileInputStream(localPropsFile).use { load(it) }
        }.getProperty("sdk.dir")
    } else {
        System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
    }

    val sdkDir = sdkDirPath?.let { File(it) }
    val buildToolsDir = sdkDir?.let { File(it, "build-tools") }
    val d8Jar = buildToolsDir
        ?.listFiles()
        ?.filter { it.isDirectory }
        ?.sortedByDescending { it.name }
        ?.map { File(it, "lib/d8.jar") }
        ?.firstOrNull { it.exists() }
        ?: throw GradleException("Android SDK d8.jar not found in ${buildToolsDir?.absolutePath}")

    val androidJar = sdkDir
        .let { File(it, "platforms") }
        .listFiles()
        ?.filter { it.isDirectory && File(it, "android.jar").exists() }
        ?.sortedByDescending { it.name }
        ?.map { File(it, "android.jar") }
        ?.firstOrNull()

    classpath = files(d8Jar)
    mainClass.set("com.android.tools.r8.D8")

    doFirst {
        val dir = outputDir.get().asFile
        dir.mkdirs()
        File(dir, "classes.dex").delete()
        File(dir, "extractors.dex").delete()

        val compileClasspathFiles = configurations.getByName("compileClasspath").files
        val d8Args = mutableListOf(
            "--release",
            "--min-api", "26",
            "--output", dir.absolutePath
        )
        if (androidJar != null) {
            d8Args.add("--lib")
            d8Args.add(androidJar.absolutePath)
        }
        compileClasspathFiles.forEach { depFile ->
            if (depFile.exists()) {
                d8Args.add("--classpath")
                d8Args.add(depFile.absolutePath)
            }
        }
        d8Args.add(libJarTask.get().archiveFile.get().asFile.absolutePath)
        d8Args.add(fbJarTask.get().archiveFile.get().asFile.absolutePath)

        args = d8Args
    }

    doLast {
        val dir = outputDir.get().asFile
        val generated = File(dir, "classes.dex")
        val target = outputDex.get().asFile
        if (!generated.exists()) {
            throw GradleException("d8 did not produce ${generated.absolutePath}")
        }
        if (target.exists()) {
            target.delete()
        }
        if (!generated.renameTo(target)) {
            generated.copyTo(target, overwrite = true)
            generated.delete()
        }
        logger.lifecycle("Built standalone DEX: ${target.absolutePath} (${target.length() / 1024} KB)")
    }
}
