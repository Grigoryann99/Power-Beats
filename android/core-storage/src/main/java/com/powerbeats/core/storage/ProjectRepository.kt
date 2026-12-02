package com.powerbeats.core.storage

import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import com.powerbeats.core.jni.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.IOException

/**
 * Repository providing transactional atomic persistence for editing projects.
 * Crash-safe: writes to temporary file and atomically replaces destination.
 */
class ProjectRepository(private val context: Context) {

    private val db = ProjectDatabase.getDatabase(context)
    private val dao = db.projectDao()
    private val gson = Gson()
    private val saveMutex = repositoryMutex
    companion object { private val repositoryMutex = Mutex() }

    val projectsFlow: Flow<List<ProjectEntity>> = dao.getAllProjectsFlow()

    private fun getProjectDir(): File {
        val dir = File(context.filesDir, "projects")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun getProjectFile(projectId: String): File {
        require(projectId.matches(Regex("[A-Za-z0-9_-]{1,100}"))) { "Invalid project identifier" }
        return File(getProjectDir(), "$projectId.pbproj")
    }

    /**
     * Atomically saves project state to disk and updates SQLite index.
     * Crash-resilient: write to .tmp and rename ensures partial writes never corrupt storage.
     */
    suspend fun saveProject(project: Project): Result<File> = withContext(Dispatchers.IO) {
        saveMutex.withLock {
        try {
            val file = getProjectFile(project.id)
            val json = gson.toJson(project)
            val atomic = AtomicFile(file)
            val stream = atomic.startWrite()
            try {
                stream.write(json.toByteArray(Charsets.UTF_8))
                atomic.finishWrite(stream)
            } catch (e: Exception) {
                atomic.failWrite(stream)
                throw e
            }

            // Update SQLite metadata
            val entity = ProjectEntity(
                id = project.id,
                name = project.name,
                width = project.width,
                height = project.height,
                frameRate = project.frameRate,
                createdAt = project.createdAt,
                modifiedAt = System.currentTimeMillis(),
                thumbnailPath = null,
                projectFilePath = file.absolutePath,
                durationMicros = project.duration().toMicros()
            )
            dao.insertOrUpdate(entity)

            Result.success(file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        }
    }

    /**
     * Load project by ID from persistent storage.
     */
    suspend fun loadProject(projectId: String): Result<Project> = withContext(Dispatchers.IO) {
        try {
            val file = getProjectFile(projectId)
            if (!file.exists()) {
                return@withContext Result.failure(IOException("Project file not found: ${file.path}"))
            }

            val json = AtomicFile(file).openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
            val project = gson.fromJson(json, Project::class.java)
                ?: return@withContext Result.failure(IOException("Failed to deserialize project JSON"))

            // Gson bypasses constructors for old files which predate color settings.
            @Suppress("USELESS_ELVIS")
            val migrated = project.copy(tracks = project.tracks.map { track ->
                track.copy(clips = track.clips.map { clip -> clip.copy(color = clip.color ?: ColorGrade(),
                    settings = clip.settings ?: ClipSettings()) })
            })
            Result.success(migrated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Delete project from database and filesystem.
     */
    suspend fun deleteProject(projectId: String): Result<Unit> = withContext(Dispatchers.IO) {
        saveMutex.withLock { runCatching {
            val file = getProjectFile(projectId)
            AtomicFile(file).delete()
            check(!file.exists()) { "Could not delete this project" }
            dao.deleteById(projectId)
            // Imported media and shared proxies belong to the user, not the project file.
        } }
    }

    suspend fun renameProject(projectId: String, name: String): Result<Unit> {
        if (name.isBlank() || name.trim().length > 100) return Result.failure(IllegalArgumentException("Enter a project name (1–100 characters)"))
        return loadProject(projectId).mapCatching { project -> saveProject(project.copy(name = name.trim())).getOrThrow(); Unit }
    }

    suspend fun duplicateProject(projectId: String): Result<Project> = loadProject(projectId).mapCatching { project ->
        val copy = project.duplicate()
        saveProject(copy).getOrThrow()
        copy
    }

    /**
     * Relink a missing media asset with a newly selected URI.
     */
    suspend fun relinkAsset(projectId: String, assetId: String, newUri: String): Result<Project> = withContext(Dispatchers.IO) {
        val loadResult = loadProject(projectId)
        if (loadResult.isFailure) return@withContext loadResult

        val project = loadResult.getOrThrow()
        val updatedAssets = project.assets.map { asset ->
            if (asset.id == assetId) asset.copy(uri = newUri) else asset
        }
        val updatedProject = project.copy(assets = updatedAssets)
        saveProject(updatedProject)
        Result.success(updatedProject)
    }
}
