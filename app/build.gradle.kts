import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.gradle.api.artifacts.Configuration
import org.gradle.api.attributes.Attribute
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.compile.JavaCompile
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) {
        file.inputStream().use { load(it) }
    }
}

fun resolveBuildConfigValue(key: String): String? =
    System.getenv(key)?.takeIf { it.isNotBlank() }
        ?: (project.findProperty(key) as? String)?.takeIf { it.isNotBlank() }
        ?: localProperties.getProperty(key)?.takeIf { it.isNotBlank() }

// Shared UTC epoch-day default so local builds and GitHub Actions produce compatible
// versionCodes that update in-place without forcing reinstalls or busting the build cache.
val defaultVersionCode = LocalDate.now(ZoneOffset.UTC).toEpochDay().toInt()

android {
    namespace = "com.betterbgu.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.betterbgu.app"
        minSdk = 26
        targetSdk = 35
        versionCode = resolveBuildConfigValue("versionCode")?.toIntOrNull() ?: defaultVersionCode
        versionName = (project.findProperty("versionName") as? String) ?: "1.0.0-alpha.2"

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

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "2048m"
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Keep all 11,398 Material extended icons available for IDE autocomplete and compilation
// (debugCompileOnly), but package only the icon classes actually used by our debug sources
// into the debug APK via debugRuntimeOnly (saves ~11 MB without enabling R8 on debug).
val filteredDebugIconsJar = layout.buildDirectory.file("generated/used-material-icons/used-material-icons-debug.jar")
val verifyDebugIconsReport = layout.buildDirectory.file("generated/used-material-icons/verify-debug.txt")

val filterDebugMaterialIcons = tasks.register("filterDebugMaterialIcons") {
    val sourceDirs = files(
        layout.projectDirectory.dir("src/main/java"),
        layout.projectDirectory.dir("src/main/kotlin"),
        layout.projectDirectory.dir("src/debug/java"),
        layout.projectDirectory.dir("src/debug/kotlin")
    )
    inputs.files(sourceDirs).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.file(filteredDebugIconsJar)

    doLast {
        val extendedIconsJar = resolveAndroidLibraryClassesJar(
            configurations.getByName("debugCompileClasspath"),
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

        for (dir in sourceDirs.files) {
            if (!dir.exists()) continue
            for (sourceFile in dir.walkTopDown()) {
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
        }

        val outFile = filteredDebugIconsJar.get().asFile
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
                        extractMaterialIconBytecodeRefs(input, nested)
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
}

// Bytecode safety net: after debug compilation finishes, verify that every Material icon
// referenced by compiled app classes exists in material-icons-core or the filtered debug JAR.
val verifyDebugMaterialIcons = tasks.register("verifyDebugMaterialIcons") {
    dependsOn(filterDebugMaterialIcons)
    inputs.file(filteredDebugIconsJar).withPathSensitivity(PathSensitivity.NONE)
    outputs.file(verifyDebugIconsReport)

    doLast {
        val kotlinOutDir = tasks.named<KotlinCompile>("compileDebugKotlin").get().destinationDirectory.get().asFile
        val javaOutDir = tasks.named<JavaCompile>("compileDebugJavaWithJavac").get().destinationDirectory.get().asFile

        val referencedIcons = LinkedHashSet<String>()
        for (dir in listOf(kotlinOutDir, javaOutDir)) {
            if (!dir.exists()) continue
            for (classFile in dir.walkTopDown()) {
                if (classFile.isFile && classFile.extension == "class") {
                    classFile.inputStream().buffered().use { input ->
                        extractMaterialIconBytecodeRefs(input, referencedIcons)
                    }
                }
            }
        }

        val availableClasses = HashSet<String>()
        val coreJar = resolveAndroidLibraryClassesJar(
            configurations.getByName("debugCompileClasspath"),
            "material-icons-core"
        )
        for (jarFile in listOfNotNull(coreJar, filteredDebugIconsJar.get().asFile)) {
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
                    "\nUpdate filterDebugMaterialIcons in app/build.gradle.kts to recognize their usage."
            )
        }

        val reportFile = verifyDebugIconsReport.get().asFile
        reportFile.parentFile.mkdirs()
        reportFile.writeText(
            "Verified ${referencedIcons.size} Material icon references in debug bytecode (0 missing).\n",
            Charsets.UTF_8
        )
    }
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
        inputs.files(debugCompileClasses).withPathSensitivity(PathSensitivity.NONE)
    }
    verifyDebugMaterialIcons.configure {
        dependsOn("compileDebugKotlin", "compileDebugJavaWithJavac")
        inputs.files(debugCompileClasses).withPathSensitivity(PathSensitivity.NONE)
        inputs.files(tasks.named<KotlinCompile>("compileDebugKotlin").flatMap { it.destinationDirectory })
            .withPathSensitivity(PathSensitivity.RELATIVE)
        inputs.files(tasks.named<JavaCompile>("compileDebugJavaWithJavac").flatMap { it.destinationDirectory })
            .withPathSensitivity(PathSensitivity.RELATIVE)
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
    debugRuntimeOnly(files(filteredDebugIconsJar) { builtBy(filterDebugMaterialIcons) })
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

fun resolveAndroidLibraryClassesJar(configuration: Configuration, nameFragment: String): File? {
    val classesView = configuration.incoming.artifactView {
        attributes {
            attribute(Attribute.of("artifactType", String::class.java), "android-classes-jar")
        }
    }.files
    return classesView.files.firstOrNull { file ->
        file.isFile &&
            file.extension.equals("jar", ignoreCase = true) &&
            file.absolutePath.contains(nameFragment, ignoreCase = true)
    }
}

fun extractMaterialIconBytecodeRefs(input: InputStream, out: MutableSet<String>) {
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
