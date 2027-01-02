import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.StringReader
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.gradle.api.DefaultTask
import org.gradle.api.attributes.Attribute
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.compile.JavaCompile
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.androidx.room)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

abstract class UtcEpochDayValueSource : ValueSource<Int, ValueSourceParameters.None> {
    override fun obtain(): Int = LocalDate.now(ZoneOffset.UTC).toEpochDay().toInt()
}

val localProperties = Properties().apply {
    val content = providers.fileContents(rootProject.layout.projectDirectory.file("local.properties")).asText.orNull
    if (content != null) {
        StringReader(content).use { load(it) }
    }
}

fun resolveBuildConfigValue(key: String): String? =
    providers.environmentVariable(key).orNull?.takeIf { it.isNotBlank() }
        ?: providers.gradleProperty(key).orNull?.takeIf { it.isNotBlank() }
        ?: localProperties.getProperty(key)?.takeIf { it.isNotBlank() }

// Shared UTC epoch-day default so local builds and GitHub Actions produce compatible
// versionCodes that update in-place without forcing reinstalls or busting the build cache.
val defaultVersionCode = providers.of(UtcEpochDayValueSource::class) {}.get()

android {
    namespace = "com.betterbgu.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.betterbgu.app"
        minSdk = 26
        targetSdk = 35
        versionCode = resolveBuildConfigValue("versionCode")?.toIntOrNull() ?: defaultVersionCode
        versionName = providers.gradleProperty("versionName").orNull ?: "1.0.0-alpha.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val releaseStoreFilePath = resolveBuildConfigValue("RELEASE_STORE_FILE")
    val releaseStorePassword = resolveBuildConfigValue("RELEASE_STORE_PASSWORD")
    val releaseKeyAlias = resolveBuildConfigValue("RELEASE_KEY_ALIAS")
    val releaseKeyPassword = resolveBuildConfigValue("RELEASE_KEY_PASSWORD")
    val releaseStoreFile = releaseStoreFilePath?.let { path ->
        val candidate = File(path)
        if (candidate.isAbsolute) candidate else rootProject.file(path)
    }
    val hasReleaseSigning = releaseStoreFile != null &&
        releaseStorePassword != null &&
        releaseKeyAlias != null &&
        releaseKeyPassword != null

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    androidResources {
        localeFilters += listOf("en", "iw", "he")
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = false
        renderScript = false
        resValues = false
        shaders = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    val configuredTestParallelForks = providers.gradleProperty("testMaxParallelForks").orNull?.toIntOrNull()

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            val defaultForks = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 2)
            val forks = (configuredTestParallelForks ?: defaultForks).coerceAtLeast(1)
            it.maxParallelForks = forks
            it.maxHeapSize = if (forks > 1) "1536m" else "2048m"
            it.inputs.dir(layout.projectDirectory.dir("schemas"))
                .withPropertyName("roomSchemasDir")
                .withPathSensitivity(PathSensitivity.RELATIVE)
        }
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

// Keep all 11,398 Material extended icons available for IDE autocomplete and compilation
// (debugCompileOnly), but package only the icon classes actually used by our debug sources
// into the debug APK via debugRuntimeOnly (saves ~11 MB without enabling R8 on debug).
@CacheableTask
abstract class FilterDebugMaterialIconsTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceFiles: ConfigurableFileCollection

    @get:InputFiles
    @get:Classpath
    abstract val compileClasspathClasses: ConfigurableFileCollection

    @get:OutputFile
    abstract val outputJar: RegularFileProperty

    @TaskAction
    fun filterIcons() {
        val extendedIconsJar = findLibraryClassesJar(
            compileClasspathClasses.files,
            "material-icons-extended"
        ) ?: error(
            "Could not find material-icons-extended JAR on debugCompileClasspath. " +
                "Ensure debugCompileOnly(libs.androidx.compose.material.icons.extended) is configured."
        )

        val iconsPrefix = "androidx/compose/material/icons/"
        val iconMemberRegex = Regex(
            """(?:Icons\s*\.\s*)?(AutoMirrored\s*\.\s*)?(Default|Filled|Outlined|Rounded|Sharp|TwoTone)\s*\.\s*`?([A-Za-z0-9_]+)`?"""
        )
        val iconImportRegex = Regex(
            """import\s+androidx\.compose\.material\.icons\.((?:automirrored\.)?(?:filled|outlined|rounded|sharp|twotone))\.(\*|`?[A-Za-z0-9_]+`?)"""
        )
        val identifierRegex = Regex("""\b[A-Za-z_][A-Za-z0-9_]*\b""")

        val referencedIcons = LinkedHashSet<String>()
        val wildcardFilesByStyle = HashMap<String, MutableList<String>>()

        for (sourceFile in sourceFiles.files) {
            if (!sourceFile.isFile || (sourceFile.extension != "kt" && sourceFile.extension != "java")) {
                continue
            }
            val content = sourceFile.readText(Charsets.UTF_8)
            if (!content.contains("androidx.compose.material.icons") && !content.contains("Icons.")) {
                continue
            }

            for (match in iconMemberRegex.findAll(content)) {
                val isAutoMirrored = match.groupValues[1].isNotEmpty()
                val styleDir = when (val rawStyle = match.groupValues[2]) {
                    "Default", "Filled" -> "filled"
                    "Outlined" -> "outlined"
                    "Rounded" -> "rounded"
                    "Sharp" -> "sharp"
                    "TwoTone" -> "twotone"
                    else -> rawStyle.lowercase()
                }
                val stylePath = if (isAutoMirrored) "automirrored/$styleDir" else styleDir
                val iconName = match.groupValues[3]
                referencedIcons.add("$iconsPrefix$stylePath/${iconName}Kt")
            }

            for (match in iconImportRegex.findAll(content)) {
                val stylePath = match.groupValues[1].replace('.', '/')
                val imported = match.groupValues[2].trim('`')
                if (imported == "*") {
                    wildcardFilesByStyle.getOrPut(stylePath) { ArrayList() }.add(content)
                } else {
                    referencedIcons.add("$iconsPrefix$stylePath/${imported}Kt")
                }
            }
        }

        val outFile = outputJar.get().asFile
        outFile.parentFile.mkdirs()

        ZipFile(extendedIconsJar).use { sourceZip ->
            val entriesByClassName = HashMap<String, MutableList<ZipEntry>>()
            val entries = sourceZip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (!entry.isDirectory && entry.name.endsWith(".class")) {
                    val topLevelName = entry.name.removeSuffix(".class").substringBefore('$')
                    entriesByClassName.getOrPut(topLevelName) { ArrayList(1) }.add(entry)
                }
            }

            // Resolve wildcard imports like `import androidx.compose.material.icons.outlined.*`
            for ((stylePath, fileContents) in wildcardFilesByStyle) {
                val stylePrefix = "$iconsPrefix$stylePath/"
                for (content in fileContents) {
                    for (token in identifierRegex.findAll(content)) {
                        val candidate = "${stylePrefix}${token.value}Kt"
                        if (candidate in entriesByClassName) {
                            referencedIcons.add(candidate)
                        }
                    }
                }
            }

            // Include transitive references if any extended icon delegates to another extended icon
            val queue = ArrayDeque<String>()
            val selectedClasses = LinkedHashSet<String>()
            for (iconClass in referencedIcons) {
                if (iconClass in entriesByClassName && selectedClasses.add(iconClass)) {
                    queue.addLast(iconClass)
                }
            }
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                val nested = LinkedHashSet<String>()
                for (entry in entriesByClassName[current].orEmpty()) {
                    sourceZip.getInputStream(entry).buffered().use { input ->
                        extractMaterialIconRefs(input, nested)
                    }
                }
                for (dep in nested) {
                    if (dep in entriesByClassName && selectedClasses.add(dep)) {
                        queue.addLast(dep)
                    }
                }
            }

            val entriesToWrite = selectedClasses
                .flatMap { entriesByClassName[it].orEmpty() }
                .sortedBy { it.name }

            ZipOutputStream(outFile.outputStream().buffered()).use { zipOut ->
                val metaEntry = ZipEntry("META-INF/used-material-icons.properties").apply {
                    time = 0L
                }
                zipOut.putNextEntry(metaEntry)
                zipOut.write("count=${selectedClasses.size}\n".toByteArray(Charsets.UTF_8))
                zipOut.closeEntry()

                for (srcEntry in entriesToWrite) {
                    val newEntry = ZipEntry(srcEntry.name).apply {
                        time = 0L
                    }
                    zipOut.putNextEntry(newEntry)
                    sourceZip.getInputStream(srcEntry).use { it.copyTo(zipOut) }
                    zipOut.closeEntry()
                }
            }

            logger.lifecycle(
                "filterDebugMaterialIcons: packaged {} of {} extended icon classes into {} ({} KB)",
                selectedClasses.size,
                entriesByClassName.size,
                outFile.name,
                (outFile.length() + 1023) / 1024
            )
        }
    }

    companion object {
        internal fun findLibraryClassesJar(files: Iterable<File>, nameFragment: String): File? =
            files.firstOrNull { file ->
                file.isFile &&
                    file.extension.equals("jar", ignoreCase = true) &&
                    file.absolutePath.contains(nameFragment, ignoreCase = true)
            }

        internal fun extractMaterialIconRefs(input: InputStream, out: MutableSet<String>) {
            val data = DataInputStream(input)
            val magic = try {
                data.readInt()
            } catch (_: EOFException) {
                return
            }
            if (magic != 0xCAFEBABE.toInt()) return
            data.skipBytes(4) // minor + major class version
            val cpCount = data.readUnsignedShort()
            var index = 1
            while (index < cpCount) {
                val tag = data.readUnsignedByte()
                when (tag) {
                    1 -> { // CONSTANT_Utf8
                        val raw = data.readUTF()
                        val normalized = if (raw.startsWith("L") && raw.endsWith(";")) {
                            raw.substring(1, raw.length - 1)
                        } else {
                            raw
                        }
                        if (normalized.startsWith("androidx/compose/material/icons/") && normalized.endsWith("Kt")) {
                            out.add(normalized)
                        }
                    }
                    3, 4, 9, 10, 11, 12, 17, 18 -> data.skipBytes(4)
                    5, 6 -> {
                        data.skipBytes(8)
                        index++ // Long and Double occupy two constant pool slots
                    }
                    7, 8, 16, 19, 20 -> data.skipBytes(2)
                    15 -> data.skipBytes(3)
                    else -> return
                }
                index++
            }
        }
    }
}

// Bytecode safety net: after debug compilation finishes, verify that every Material icon
// referenced by compiled app classes exists in material-icons-core or the filtered debug JAR.
// Intentionally kept non-@CacheableTask so fresh worktrees always verify the packaged JAR against
// compiled bytecode (still participates in local UP-TO-DATE checks).
abstract class VerifyDebugMaterialIconsTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val filteredIconsJar: RegularFileProperty

    @get:InputFiles
    @get:Classpath
    abstract val compileClasspathClasses: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val compiledClassesDirs: ConfigurableFileCollection

    @get:OutputFile
    abstract val reportFile: RegularFileProperty

    @TaskAction
    fun verifyIcons() {
        val referencedIcons = LinkedHashSet<String>()
        for (dir in compiledClassesDirs.files) {
            if (!dir.exists()) continue
            for (classFile in dir.walkTopDown()) {
                if (classFile.isFile && classFile.extension == "class") {
                    classFile.inputStream().buffered().use { input ->
                        FilterDebugMaterialIconsTask.extractMaterialIconRefs(input, referencedIcons)
                    }
                }
            }
        }

        val availableClasses = HashSet<String>()
        val coreJar = FilterDebugMaterialIconsTask.findLibraryClassesJar(
            compileClasspathClasses.files,
            "material-icons-core"
        )
        for (jarFile in listOfNotNull(coreJar, filteredIconsJar.get().asFile)) {
            if (!jarFile.isFile) continue
            ZipFile(jarFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (!entry.isDirectory && entry.name.endsWith(".class")) {
                        availableClasses.add(entry.name.removeSuffix(".class"))
                    }
                }
            }
        }

        val missing = referencedIcons.filterNot { it in availableClasses }.sorted()
        if (missing.isNotEmpty()) {
            error(
                "Missing ${missing.size} Material icon class(es) from debug APK packaging:\n" +
                    missing.joinToString("\n") { "  - $it" } +
                    "\nUpdate FilterDebugMaterialIconsTask in app/build.gradle.kts to recognize their usage."
            )
        }

        val outReport = reportFile.get().asFile
        outReport.parentFile.mkdirs()
        outReport.writeText(
            "Verified ${referencedIcons.size} Material icon references in debug bytecode (0 missing).\n",
            Charsets.UTF_8
        )
    }
}

val filteredDebugIconsJar = layout.buildDirectory.file("generated/used-material-icons/used-material-icons-debug.jar")
val verifyDebugIconsReport = layout.buildDirectory.file("generated/used-material-icons/verify-debug.txt")

val filterDebugMaterialIcons = tasks.register<FilterDebugMaterialIconsTask>("filterDebugMaterialIcons") {
    sourceFiles.from(
        fileTree(layout.projectDirectory.dir("src/main/java")) { include("**/*.kt", "**/*.java") },
        fileTree(layout.projectDirectory.dir("src/main/kotlin")) { include("**/*.kt", "**/*.java") },
        fileTree(layout.projectDirectory.dir("src/debug/java")) { include("**/*.kt", "**/*.java") },
        fileTree(layout.projectDirectory.dir("src/debug/kotlin")) { include("**/*.kt", "**/*.java") },
    )
    outputJar.set(filteredDebugIconsJar)
}

val verifyDebugMaterialIcons = tasks.register<VerifyDebugMaterialIconsTask>("verifyDebugMaterialIcons") {
    filteredIconsJar.set(filterDebugMaterialIcons.flatMap { it.outputJar })
    reportFile.set(verifyDebugIconsReport)
}

afterEvaluate {
    val debugCompileClasspath = configurations.named("debugCompileClasspath")
    val debugCompileClasses = debugCompileClasspath.map { cfg ->
        cfg.incoming.artifactView {
            attributes {
                attribute(Attribute.of("artifactType", String::class.java), "android-classes-jar")
            }
        }.files
    }
    filterDebugMaterialIcons.configure {
        compileClasspathClasses.from(debugCompileClasses)
    }
    verifyDebugMaterialIcons.configure {
        compileClasspathClasses.from(debugCompileClasses)
        compiledClassesDirs.from(
            tasks.named<KotlinCompile>("compileDebugKotlin").flatMap { it.destinationDirectory },
            tasks.named<JavaCompile>("compileDebugJavaWithJavac").flatMap { it.destinationDirectory },
        )
    }
    tasks.named("assembleDebug").configure {
        dependsOn(verifyDebugMaterialIcons)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.windowsize)
    implementation(libs.androidx.compose.material.icons.core)
    debugCompileOnly(libs.androidx.compose.material.icons.extended)
    debugRuntimeOnly(files(filterDebugMaterialIcons.flatMap { it.outputJar }))
    releaseImplementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.browser)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.common)

    implementation(libs.okhttp)
    implementation(libs.jsoup)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.pdfbox.android)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.compose.material.icons.extended)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core.ktx)
    testImplementation(libs.androidx.test.ext.junit.ktx)
    testImplementation(libs.androidx.work.testing)
}
