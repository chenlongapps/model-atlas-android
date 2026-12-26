import java.io.IOException
import java.nio.file.Files
import java.util.Properties
import org.gradle.work.DisableCachingByDefault

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
}

val releaseStoreFile = providers.gradleProperty("modelAtlas.release.storeFile").orNull

android {
    namespace = "io.github.chenlongapps.modelatlas"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "io.github.chenlongapps.modelatlas"
        minSdk = 33
        targetSdk = 37
        versionCode = 2
        versionName = "0.1.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = providers.gradleProperty("modelAtlas.release.storePassword").get()
                keyAlias = providers.gradleProperty("modelAtlas.release.keyAlias").get()
                keyPassword = providers.gradleProperty("modelAtlas.release.keyPassword").get()
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }

        release {
            signingConfig = signingConfigs.findByName("release")

            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    sourceSets.named("androidTest") {
        assets.directories.add("schemas")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

@CacheableTask
abstract class GenerateSimplifiedChineseResources : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val mainStrings: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val debugStrings: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:javax.inject.Inject
    abstract val fileSystem: FileSystemOperations

    @TaskAction
    fun generate() {
        // Android can match a later system locale before falling back to unqualified resources.
        // Give Simplified Chinese its own qualifier using the same source as the default copy.
        fileSystem.sync {
            into(outputDirectory)
            into("values-b+zh+Hans") {
                from(mainStrings)
                from(debugStrings) { rename { "debug_$it" } }
            }
        }
    }
}

@DisableCachingByDefault(because = "Only unpacks the checked-in offline logo snapshot")
abstract class ExtractAtlasLogos : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val resources: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:javax.inject.Inject
    abstract val fileSystem: FileSystemOperations

    @TaskAction
    fun extract() {
        fileSystem.sync {
            from(resources)
            into(outputDirectory)
        }
    }
}

androidComponents.onVariants { variant ->
    val logoFiles = zipTree("atlas-logos.zip")
    val logos = tasks.register<ExtractAtlasLogos>("extract${variant.name.replaceFirstChar(Char::uppercaseChar)}AtlasLogos") {
        resources.from(logoFiles)
    }
    variant.sources.res?.addGeneratedSourceDirectory(logos, ExtractAtlasLogos::outputDirectory)

    val generateChinese = tasks.register<GenerateSimplifiedChineseResources>(
        "generate${variant.name.replaceFirstChar(Char::uppercaseChar)}SimplifiedChineseResources",
    ) {
        mainStrings.from(fileTree("src/main/res/values") { include("*strings*.xml") })
        if (variant.buildType == "debug") {
            debugStrings.from(fileTree("src/debug/res/values") { include("*strings*.xml") })
        }
    }
    variant.sources.res?.addGeneratedSourceDirectory(generateChinese, GenerateSimplifiedChineseResources::outputDirectory)
}

@DisableCachingByDefault(because = "The generated Debug asset contains local credentials")
abstract class GenerateDebugLlmPrefill : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val localProperties: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val directory = outputDirectory.get().asFile.toPath()
        Files.createDirectories(directory)
        val asset = directory.resolve("llm-debug-prefill.properties")
        Files.deleteIfExists(asset)

        val source = localProperties.singleFile
        if (!source.isFile) return
        val local = Properties()
        try {
            source.bufferedReader(Charsets.UTF_8).use { local.load(it) }
        } catch (_: IOException) {
            return
        } catch (_: IllegalArgumentException) {
            return
        }
        val prefill = Properties()
        for (key in listOf("LLM_TEST_BASE_URL", "LLM_TEST_API_KEY", "LLM_TEST_MODEL_ID")) {
            val value = local.getProperty(key)?.takeIf(String::isNotBlank) ?: return
            prefill.setProperty(key, value)
        }
        asset.toFile().bufferedWriter(Charsets.UTF_8).use { prefill.store(it, null) }
    }
}

androidComponents.onVariants(androidComponents.selector().withBuildType("debug")) { variant ->
    val generatePrefill = tasks.register<GenerateDebugLlmPrefill>("generateDebugLlmPrefill") {
        localProperties.from(rootProject.layout.projectDirectory.file("local.properties"))
    }
    variant.sources.assets?.addGeneratedSourceDirectory(generatePrefill, GenerateDebugLlmPrefill::outputDirectory)
    // AGP 的合并与打包任务默认不缓存，压缩任务需单独排除。
    tasks.configureEach {
        if (name == "compressDebugAssets") {
            outputs.doNotCacheIf("The compressed Debug asset can contain local credentials") { true }
        }
    }
}

// 线上测试单独传递非敏感路径和开关，由测试 JVM 读取凭据。
val llmLiveTestEnabled = providers.gradleProperty("llmLiveTest").map { it.toBooleanStrict() }.orElse(false)
tasks.withType<Test>().configureEach {
    inputs.files(fileTree("src") {
        include("main/res/values*/*.xml", "debug/res/values*/*.xml")
    }).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("modelatlas.llm.liveTest.enabled", llmLiveTestEnabled.get())
    systemProperty("modelatlas.llm.localProperties", rootProject.file("local.properties").absolutePath)
    if (llmLiveTestEnabled.get()) {
        systemProperty("modelatlas.llm.liveTest.protocol", providers.gradleProperty("llmLiveProtocol").orElse("CHAT_COMPLETIONS").get())
        // 线上结果不可复用，且本地凭据文件不作为 Gradle 输入或缓存内容。
        outputs.upToDateWhen { false }
        outputs.doNotCacheIf("Live LLM requests must run explicitly each time") { true }
    }
}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)

    // Compose and lifecycle
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.material.kolor)
    implementation(libs.backdrop)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigationevent.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.markdown.renderer.m3)
    implementation(libs.highlights)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // Dependency injection
    implementation(libs.hilt.android)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    ksp(libs.hilt.compiler)

    // Networking and asynchronous work
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging.interceptor)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    // Local persistence
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.room3.runtime)
    implementation(libs.androidx.sqlite.framework)
    ksp(libs.androidx.room3.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    // Koog 多协议验证，仅使用已发布的客户端。
    testImplementation(libs.koog.anthropic)
    testImplementation(libs.koog.google)
    testImplementation(libs.koog.http.ktor)
    testImplementation(libs.koog.openai)
    testImplementation(libs.ktor.client.okhttp)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
