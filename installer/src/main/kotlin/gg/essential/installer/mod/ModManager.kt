/*
 * Copyright (c) 2024 ModCore Inc. All rights reserved.
 *
 * This code is part of ModCore Inc.’s Essential Installer repository
 * and is protected under copyright registration #TX0009446119. For the
 * full license, see:
 * https://github.com/EssentialGG/EssentialInstaller/blob/main/LICENSE.
 *
 * You may modify, create, fork, and use new versions of our Essential
 * Installer mod in accordance with the GPL-3 License and the additional
 * provisions outlined in the LICENSE file. You may not sell, license,
 * commercialize, or otherwise exploit the works in this file or any
 * other in this repository, all of which is reserved by Essential.
 */

package gg.essential.installer.mod

import gg.essential.elementa.unstable.state.v2.State
import gg.essential.elementa.unstable.state.v2.combinators.map
import gg.essential.elementa.unstable.state.v2.memo
import gg.essential.elementa.unstable.state.v2.mutableStateOf
import gg.essential.elementa.unstable.state.v2.toListState
import gg.essential.installer.download.util.DownloadInfo
import gg.essential.installer.install.InstallSteps
import gg.essential.installer.install.Installation
import gg.essential.installer.install.downloadRequest
import gg.essential.installer.install.installationStep
import gg.essential.installer.isNoModInstallMode
import gg.essential.installer.launcher.InstallInfo
import gg.essential.installer.launcher.vanilla.MinecraftInstallInfo
import gg.essential.installer.logging.Logging.logger
import gg.essential.installer.metadata.BRAND
import gg.essential.installer.metadata.DataProviderStrategy
import gg.essential.installer.metadata.MetadataManager
import gg.essential.installer.metadata.VERSION
import gg.essential.installer.metadata.data.ModMetadata
import gg.essential.installer.metadata.provider.ModVersionProvider
import gg.essential.installer.minecraft.MCVersion
import gg.essential.installer.modloader.Modloader
import gg.essential.installer.modloader.ModloaderType
import gg.essential.installer.platform.Platform
import gg.essential.installer.util.getSha512Checksum
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.*
import java.util.zip.ZipFile
import kotlin.collections.component1
import kotlin.collections.component2
import kotlin.io.path.createParentDirectories
import kotlin.io.path.div
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.pathString

/**
 * All things mod related.
 *
 * Primarily the metadata and installation of the mod.
 */
object ModManager {

    private val availableVersions = mutableStateOf(mapOf<MCVersion, Map<ModloaderType, ModVersions?>>())
    private val modMetadata = mutableStateOf<ModMetadata?>(null)
    private val modrinth
        get() = MetadataManager.dataProviders.modVersionProviders.filterIsInstance<ModVersionProvider.Modrinth>()
    val usesFixedProfile
        get() = isNoModInstallMode() || modrinth.isNotEmpty()

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    suspend fun loadModVersionsAndMetadata() {
        logger.info("Loading mod versions and metadata!")

        if (usesFixedProfile) {
            require(isNoModInstallMode() || modrinth.size == MetadataManager.dataProviders.modVersionProviders.size) {
                "Do not mix Modrinth projects with other mod providers."
            }
            logger.info("Using the configured Minecraft version and modloader.")
            loadMetadata()
            val metadata = requireNotNull(modMetadata.getUntracked()) { "Missing mod metadata." }
            val mcVersion = requireNotNull(metadata.defaultMCVersion) { "Missing defaultMCVersion." }
            val modloader = requireNotNull(metadata.defaultModloaderType?.modloader) { "Missing or unsupported defaultModloaderType." }
            val version = ModVersion("", "", DownloadInfo("", "", true))
            availableVersions.set(mapOf(mcVersion to mapOf(modloader.type to ModVersions(version))))
            return
        }

        coroutineScope {
            awaitAll(
                async { loadVersions() },
                async { loadMetadata() },
            )
        }

        if (availableVersions.getUntracked().isEmpty()) throw IllegalStateException("No mod versions provider successfully loaded!")

        logger.info("Loaded mod versions and metadata!")
    }

    private suspend fun loadVersions() {
        val dataProviders = MetadataManager.dataProviders
        logger.debug("Version provider: {}", dataProviders.modVersionProviderStrategy)
        val versionsMap = when (dataProviders.modVersionProviderStrategy) {
            DataProviderStrategy.ONLY_IF_ERROR -> {
                var map = mapOf<MCVersion, Map<ModloaderType, ModVersions?>>()
                for (provider in dataProviders.modVersionProviders) {
                    try {
                        map = provider.getAvailableModVersions()
                        break
                    } catch (e: Exception) {
                        logger.warn("Error getting versions from ${provider.type} $provider!", e)
                    }
                }
                map
            }

            DataProviderStrategy.COMBINE_WITH_PRIORITY -> {
                val map = mutableMapOf<MCVersion, MutableMap<ModloaderType, ModVersions?>>()
                for (provider in dataProviders.modVersionProviders) {
                    try {
                        val versions = provider.getAvailableModVersions()
                        for ((mcVersion, modloaderToVersions) in versions.entries) {
                            for ((modloaderType, modVersions) in modloaderToVersions) {
                                map.putIfAbsent(mcVersion, mutableMapOf(modloaderType to modVersions))?.putIfAbsent(modloaderType, modVersions)
                            }
                        }
                    } catch (e: Exception) {
                        logger.warn("Error getting versions from ${provider.type} $provider!", e)
                    }
                }
                map
            }
        }
        logger.debug("Versions: {}", versionsMap)

        availableVersions.set(versionsMap)
    }

    private suspend fun loadMetadata() {
        val dataProviders = MetadataManager.dataProviders
        logger.debug("Metadata provider: {}", dataProviders.modMetadataProviderStrategy)

        val metadata = when (dataProviders.modMetadataProviderStrategy) {
            DataProviderStrategy.ONLY_IF_ERROR -> {
                var metadata: ModMetadata? = null
                for (provider in dataProviders.modMetadataProviders) {
                    try {
                        metadata = provider.getMetadata()
                        break
                    } catch (e: Exception) {
                        logger.warn("Error getting metadata from ${provider.type} $provider!", e)
                    }
                }
                metadata
            }

            DataProviderStrategy.COMBINE_WITH_PRIORITY -> {
                var metadata: ModMetadata? = null
                for (provider in dataProviders.modMetadataProviders) {
                    try {
                        val m = provider.getMetadata()
                        if (metadata == null) {
                            metadata = m
                        } else {
                            // Add data that is missing
                            if (metadata.defaultMCVersion != null && m.defaultMCVersion != null) {
                                metadata = metadata.copy(defaultMCVersion = m.defaultMCVersion)
                            }
                            if (metadata.defaultModloaderType != null && m.defaultModloaderType != null) {
                                metadata = metadata.copy(defaultModloaderType = m.defaultModloaderType)
                            }
                            if (metadata.promotedMCVersions.isNotEmpty() && m.promotedMCVersions.isNotEmpty()) {
                                metadata = metadata.copy(promotedMCVersions = m.promotedMCVersions)
                            }
                        }
                    } catch (e: Exception) {
                        logger.warn("Error getting metadata from ${provider.type} $provider!", e)
                    }
                }
                metadata
            }
        }

        logger.debug("Metadata: {}", metadata)

        modMetadata.set(metadata)
    }

    fun getPromotedMCVersions() = modMetadata.map { it?.promotedMCVersions ?: listOf() }.toListState()

    fun getAvailableMCVersions() = availableVersions.map { it.keys.toList().sortedDescending() }.toListState()

    fun getAvailableModloaders(mcVersion: State<MCVersion>) = memo { availableVersions()[mcVersion()]?.keys?.mapNotNull { it.modloader } ?: listOf() }

    fun getBestModVersion(mcVersion: MCVersion, modloaderType: ModloaderType) = availableVersions.map { map -> map[mcVersion]?.get(modloaderType).let { it?.latestFeatured ?: it?.latest } }

    fun getSuggestedMCVersion() = memo {
        val availableVersions = getAvailableMCVersions()()
        // Get metadata, returning the first available version if there is no metadata.
        val metadata = modMetadata() ?: return@memo availableVersions.first()
        val defaultMCVersion = metadata.defaultMCVersion
        // If we have a default MC version, and it is available, return that
        if (defaultMCVersion != null && availableVersions.contains(defaultMCVersion))
            return@memo defaultMCVersion
        // Otherwise, try returning an available promoted version, again falling back to the first available version
        return@memo metadata.promotedMCVersions.firstOrNull { availableVersions.contains(it) } ?: availableVersions.first()
    }

    fun getSuggestedModloader(mcVersionState: State<MCVersion> = getSuggestedMCVersion()) = memo {
        val availableModloaders = getAvailableModloaders(mcVersionState)()
        // Get modloader from metadata. If that's null or not available, return fabric if available or otherwise the first available modloader.
        val modloader = modMetadata()?.defaultModloaderType?.modloader
        if (modloader != null && availableModloaders.contains(modloader))
            return@memo modloader
        return@memo if (availableModloaders.contains(ModloaderType.FABRIC.modloader)) ModloaderType.FABRIC.modloader else availableModloaders.first()
    }

    fun getInstallSteps(installInfo: InstallInfo, launcherSteps: InstallSteps = InstallSteps()): InstallSteps {
        if (isNoModInstallMode()) return launcherSteps
        val projects = modrinth
        if (projects.isEmpty()) return InstallSteps.merge(launcherSteps, getLegacyInstallSteps(installInfo))

        val previous = (installInfo as? InstallInfo.Edit<*>)?.existingInstallation?.mcVersion
        val files = linkedMapOf<Path, ModVersionProvider.Modrinth.Selection>()
        val downloads = projects.mapIndexed { index, provider ->
            val temp = Platform.tempFolder / "mod-$index.jar"
            downloadRequest(provider.projectSlugOrId, {
                val selected = provider.resolve(installInfo.mcVersion, installInfo.modloader.type, previous)
                check(files.values.none { it.download.name.equals(selected.download.name, true) }) {
                    "Duplicate Modrinth file: ${selected.download.name}"
                }
                files[temp] = selected
                selected.download
            }, temp)
        }
        return launcherSteps.copy(
            downloadStep = Installation(listOfNotNull(launcherSteps.downloadStep) + downloads),
            installStep = installationStep<Unit, Unit>("Installing $BRAND mods") {
                if (installInfo is MinecraftInstallInfo && launcherSteps.installStep != null) {
                    installInfo.launcher.checkProfile(installInfo)
                    if (installInfo is MinecraftInstallInfo.New) {
                        Files.createDirectories(installInfo.gameFolder.parent)
                        Files.createDirectory(installInfo.gameFolder)
                    }
                }
                installMods(installInfo, files, launcherSteps)
            }
        )
    }

    private suspend fun installMods(
        installInfo: InstallInfo,
        files: Map<Path, ModVersionProvider.Modrinth.Selection>,
        launcherSteps: InstallSteps
    ) = withContext(Dispatchers.IO) {
        val folder = installInfo.gameFolder
        val mods = Files.createDirectories(folder / "mods")
        val targets = files.values.associate { it.download.name.lowercase() to it.download.checksums.sha512 }
        val unchanged = mutableSetOf<String>()
        val replace = mods.listDirectoryEntries().filter { path ->
            val name = path.fileName.toString().lowercase()
            val hashes = files.values.flatMap { it.knownFiles[name].orEmpty() }
            if (!name.endsWith(".jar") || hashes.isEmpty()) return@filter false
            check(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) { "Unsafe mod path: $path" }
            val hash = path.toFile().getSha512Checksum()
            check(hash in hashes) { "A local file differs from Modrinth. Move it aside before updating: $path" }
            if (hash == targets[name]) check(unchanged.add(name)) { "Duplicate mod file: $path" }
            hash != targets[name]
        }

        val backup = Files.createTempDirectory(folder, ".$BRAND-update-")
        val moved = mutableListOf<Path>()
        val added = mutableListOf<Path>()
        try {
            for (path in replace) {
                Files.move(path, backup / path.fileName)
                moved.add(path)
            }
            for ((source, selection) in files) {
                val name = selection.download.name
                if (name.lowercase() in unchanged) continue
                val path = mods / name
                val staged = Files.createTempFile(backup, "new-", ".tmp")
                Files.copy(source, staged, StandardCopyOption.REPLACE_EXISTING)
                Files.move(staged, path)
                added.add(path)
            }
            if (installInfo is MinecraftInstallInfo && launcherSteps.installStep != null) {
                installProfileFiles(installInfo, added)
            }
            launcherSteps.installStep?.execute(Unit)?.getOrThrow()
        } catch (e: Exception) {
            for (path in added.asReversed()) runCatching { Files.deleteIfExists(path) }.onFailure { e.addSuppressed(it) }
            for (path in moved) runCatching { Files.move(backup / path.fileName, path) }.onFailure { e.addSuppressed(it) }
            runCatching { Files.delete(backup) }.onFailure { logger.warn("Update backup retained at $backup.", it) }
            throw e
        }
        runCatching {
            for (path in moved) Files.delete(backup / path.fileName)
            Files.delete(backup)
        }.onFailure { logger.warn("Could not clean up $backup.", it) }
        Unit
    }

    private fun installProfileFiles(info: MinecraftInstallInfo, added: MutableList<Path>) {
        fun copy(name: String, input: InputStream) {
            if (info is MinecraftInstallInfo.Edit && name == "automodpack/automodpack-bootstrap.json") return
            val parts = name.split('/')
            require(parts.none { it.isEmpty() || it == "." || it == ".." || '\\' in it || ':' in it }) {
                "Invalid profile path: $name"
            }

            var parent = info.gameFolder
            for (part in parts.dropLast(1)) {
                parent = parent / part
                if (Files.notExists(parent, LinkOption.NOFOLLOW_LINKS)) {
                    Files.createDirectory(parent)
                    added.add(parent)
                }
                check(Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS) && parent.toRealPath() == parent) {
                    "Unsafe profile directory: $parent"
                }
            }
            val target = parent / parts.last()
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                check(Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) { "Unsafe profile file: $target" }
                return
            }
            Files.newOutputStream(target, StandardOpenOption.CREATE_NEW).use { output ->
                added.add(target)
                if (name != "options.txt") {
                    input.copyTo(output)
                    return
                }

                val original = info.launcher.launcherPath / name
                val inherited: List<String> = try {
                    if (Files.isRegularFile(original, LinkOption.NOFOLLOW_LINKS)) Files.readAllLines(original) else emptyList()
                } catch (e: java.io.IOException) {
                    logger.warn("Could not read launcher settings, using profile defaults.", e)
                    emptyList()
                }
                val defaults = input.bufferedReader().readLines().associateByTo(linkedMapOf()) { it.substringBefore(':') }
                if (inherited.any { it.startsWith("version:") }) defaults.remove("version")
                val lines = inherited.filterNot { it.substringBefore(':') in defaults } + defaults.values
                output.write(lines.joinToString("\n", postfix = "\n").toByteArray())
            }
        }

        val source = File(javaClass.protectionDomain.codeSource.location.toURI())
        if (source.isFile) {
            ZipFile(source).use { jar ->
                for (entry in jar.entries()) {
                    if (entry.isDirectory || !entry.name.startsWith("profile/")) continue
                    jar.getInputStream(entry).use { copy(entry.name.removePrefix("profile/"), it) }
                }
            }
        } else {
            val root = File(javaClass.getResource("/profile/")?.toURI() ?: return).toPath()
            Files.walk(root).use { paths ->
                paths.filter { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }.forEach { path ->
                    Files.newInputStream(path).use { copy(root.relativize(path).toFile().invariantSeparatorsPath, it) }
                }
            }
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun getLegacyInstallSteps(installInfo: InstallInfo): InstallSteps {
        val modVersion = installInfo.modVersion
        val downloadInfo = modVersion.downloadInfo
        val filename = if (modVersion.version.isBlank()) "$BRAND-${installInfo.mcVersion}.jar" else "$BRAND-${modVersion.version}-${installInfo.mcVersion}.jar"
        val tempPath = Platform.tempFolder / filename
        val modsFolder = installInfo.gameFolder / "mods"
        val modPath = modsFolder / filename
        val installStepName = "Installing $BRAND"
        return InstallSteps(
            prepareStep = null,
            // We assume mods are large files if no size was provided
            downloadStep = downloadRequest(downloadInfo, tempPath),
            installStep = installationStep<Unit, Unit>(installStepName) {
                logger.info("Making sure $modsFolder exists")
                Files.createDirectories(modsFolder)
            }.then(installStepName) {
                logger.info("Removing old mod jars")
                for (existingMod in modsFolder.listDirectoryEntries("*.jar")) {
                    try {
                        val isOldMod = ZipFile(existingMod.toFile()).use { zipFile ->
                            // We currently only support detecting essential
                            // Make this generic for other mods... Tracked in EM-2799
                            zipFile.getEntry("essential_container_marker.txt") != null
                        }
                        if (isOldMod) {
                            logger.info("Removing $existingMod")
                            Files.delete(existingMod)
                        }
                    } catch (e: Exception) {
                        logger.warn("Error when trying to see if $existingMod is an older version of the mod!")
                    }
                }
            }.then(installStepName) {
                logger.info("Copying the mod file from $tempPath to $modPath")
                Files.copy(tempPath, modPath, StandardCopyOption.REPLACE_EXISTING)
                logger.info("Copied")
            }.then(installStepName) {
                logger.info("Adding telemetry file")
                // Make sure the mod uses the same checksum calculation
                try {
                    val installerMetadataPath = (installInfo.gameFolder / BRAND.lowercase() / "installer-metadata.json")
                    installerMetadataPath.createParentDirectories()
                    // Create a temp file so that `toRealPath()` below doesn't fail...
                    // This is a dumb workaround for a quick change I made on the mod side,
                    // but the mod has now shipped already, so we work with what we have
                    if (Files.notExists(installerMetadataPath)) {
                        Files.createFile(installerMetadataPath)
                    }
                    val pathBytes = installerMetadataPath.toRealPath().pathString.toByteArray() // uses UTF_8 by default
                    val pathChecksum = MessageDigest.getInstance("SHA-1").digest(pathBytes).joinToString("") { "%02x".format(Locale.ROOT, it) }
                    val obj = JsonObject(
                        mapOf(
                            "installerVersion" to JsonPrimitive(VERSION),
                            "wrapperVersion" to JsonPrimitive(System.getProperty("wrapper.version") ?: "Unknown"),
                            "installPathChecksum" to JsonPrimitive(pathChecksum),
                            "installUUID" to JsonPrimitive(UUID.randomUUID().toString())
                        )
                    )


                    Files.newOutputStream(installerMetadataPath, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)?.use { stream ->
                        json.encodeToStream(obj, stream)
                        logger.info("Added")
                    }
                } catch (e: Exception) {
                    logger.warn("Error when writing installer metadata to game folder", e)
                }
                Unit
            }
        )
    }

}
