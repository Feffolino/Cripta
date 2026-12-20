package com.cripta.app.ui.home

import com.cripta.app.ui.safeScope
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cripta.app.data.DisplayPrefs
import com.cripta.app.data.FolderStat
import com.cripta.app.data.VaultRepository
import com.cripta.app.data.computeFolderStats
import com.cripta.app.data.db.FileEntity
import com.cripta.app.data.db.FileWithTags
import com.cripta.app.data.db.FolderEntity
import com.cripta.app.data.db.SavedFilterEntity
import com.cripta.app.media.ThumbnailLoader
import com.cripta.app.ui.vault.TypeCounts
import com.cripta.app.ui.vault.filtersFromJson
import com.cripta.app.ui.vault.applyTo
import com.cripta.app.viewer.ViewerQueue
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
    private val repo: VaultRepository,
    private val downloadQueue: com.cripta.app.data.DownloadQueue,
    private val thumbs: ThumbnailLoader,
    private val viewerQueue: ViewerQueue,
    private val navigator: com.cripta.app.ui.vault.VaultNavigator,
    private val faces: com.cripta.app.data.face.FaceRepository,
    private val settings: com.cripta.app.data.SettingsStore,
    private val settingsNav: com.cripta.app.ui.settings.SettingsNav,
) : ViewModel() {

    /** Ask Settings to open its security page (the caller then switches tab). */
    fun openSecurity() = settingsNav.open(com.cripta.app.ui.settings.SettingsPage.SICUREZZA.name)

    /** Minutes before the vault locks itself (-1 never, 0 at once): shown in the first-run steps. */
    val autoLockMinutes: StateFlow<Int> = settings.settings.map { it.autoLockMinutes }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    /** MP4 conversion progress / outcome, the same banner as in Cartelle. */
    val convertStatus: kotlinx.coroutines.flow.StateFlow<VaultRepository.ConvertStatus> = repo.convertStatus
    fun dismissConvertResult() = repo.dismissConvertResult()
    fun cancelConversion() = com.cripta.app.work.ConversionService.cancelConvert(appContext)
    fun resolveOriginal(originalId: String, delete: Boolean) =
        com.cripta.app.work.ConversionService.resolveOriginal(appContext, originalId, delete)

    init {
        safeScope.launch {
            maintain()
            // Resume downloads/conversions that were waiting when Android killed the app.
            resumeJobs()
        }
        // Not everything was resumed: tried again each time the vault opens after a lock.
        safeScope.launch { repo.jobRestoreRetries.collect { resumeJobs() } }
        // A maintenance step stopped by a lock (its database closed under it) runs again at the
        // next unlock, instead of waiting for the next start of the app.
        safeScope.launch { repo.vaultReopened.collect { maintain() } }
    }

    /** The maintenance steps done in this view model's life: each one runs until it gets through once. */
    private val maintained = HashSet<String>()
    private val maintenance = kotlinx.coroutines.sync.Mutex()

    private suspend fun maintain() = maintenance.withLock {
        suspend fun step(name: String, block: suspend () -> Unit) {
            if (name in maintained) return
            try {
                block()
                maintained += name
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                com.cripta.app.logException(android.util.Log.WARN, "HomeViewModel", "maintenance step $name failed", e)
            }
        }
        // Shred trash entries past their retention (with the trash off too: what is still in it).
        step("purge") { repo.purgeExpiredTrash(settings.settingsOnce().trashDays).forEach { thumbs.evict(it) } }
        // Emojis of folders and tags (older vaults, restored backups) become icons.
        step("icons") { repo.convertEmojisToIcons { e -> com.cripta.app.ui.tagicons.TagIcons.forEmoji(appContext, e) } }
        // Links and saved filters still naming tags deleted by older versions.
        step("tags") { repo.repairTagReferences() }
        // Blobs of a restore the process was killed in: space no file in the app holds.
        step("restore") { repo.reconcileInterruptedRestore() }
        // Blobs of an import, download, conversion or new note the process was killed in.
        step("writes") { repo.reconcileInterruptedWrites() }
        // Blobs no row lists (a deletion killed before the blob went).
        step("orphans") { repo.sweepOrphanBlobs() }
        // Folders of a deletion without the trash the process was killed in: open again.
        step("folders") { repo.repairInterruptedFolderDeletes() }
    }

    /** [restorePendingJobs] once per process; again when it did not get through. */
    private suspend fun resumeJobs() =
        resumeOnce({ repo.claimJobRestore() }, { repo.releaseJobRestore() }, { restorePendingJobs() })

    /** Resume what was waiting; false when something could not be (unreadable list, start refused). */
    private suspend fun restorePendingJobs(): Boolean {
        var complete = true
        val queued = downloadQueue.downloads.value.filter { !it.finished }
        val queuedIds = queued.map { it.id }.toSet()
        val converting = repo.convertingIds.value
        for (job in repo.pendingJobs()) {
            // One job that throws (an unreadable record) does not keep the ones after it waiting.
            try {
                val o = runCatching { org.json.JSONObject(job.payload) }.getOrNull() ?: continue
                when (job.kind) {
                    "conversion_original" -> {
                        val id = o.optString("id")
                        val original = id.takeIf { it.isNotBlank() }?.let { repo.fileById(it) }
                        if (original != null && original.deletedAt == null) {
                            repo.restoreConvertedOriginal(id, o.optString("name"), o.optString("copyId"))
                        } else repo.deletePendingJob(job.id)
                    }
                    "download" -> {
                        val url = o.optString("url")
                        // A link queued in this process: this row is its own record (it survives the
                        // process being killed) and stays; deleting it lost the waiting link.
                        if (job.id in queuedIds) continue
                        val tags = o.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.getLong(it) } }.orEmpty()
                        val height = o.optInt("height", 0).takeIf { it > 0 }
                        val folder = o.optLong("folder", -1L).takeIf { it >= 0 }
                        // A link that failed before the app closed: back in the list as failed, with
                        // "Riprova", never downloaded again on its own.
                        if (o.optBoolean("failed")) {
                            // Blank, or the same link already waiting again: nothing to bring back.
                            if (url.isBlank() || queued.any { it.url == url }) { repo.deletePendingJob(job.id); continue }
                            if (downloadQueue.downloads.value.none { it.id == job.id }) downloadQueue.enqueueDownload(
                                com.cripta.app.data.DownloadJob(
                                    id = job.id, url = url, maxHeight = height, folderId = folder, tagIds = tags,
                                    phase = com.cripta.app.data.DownloadPhase.FAILED,
                                    message = o.optString("message").takeIf { it.isNotBlank() },
                                    stream = com.cripta.app.data.StreamSource.fromJson(o.optString("stream")),
                                    title = o.optString("title").takeIf { it.isNotBlank() },
                                ))
                            continue
                        }
                        // Blank, or an older record of the same link queued again meanwhile with the same
                        // quality, folder and tags. Queued again otherwise, it is another request: the
                        // record was dropped, and its own choices with it.
                        if (url.isBlank() || queued.any { it.url == url && it.maxHeight == height && it.folderId == folder && it.tagIds.toSet() == tags.toSet() }) {
                            repo.deletePendingJob(job.id); continue
                        }
                        // Resumed under its own id: the service keeps this record (and replaces it),
                        // so there is no moment with no record of the link. If the start is refused (e.g.
                        // the app is in the background) the record stays for the next launch.
                        val started = com.cripta.app.work.ConversionService.startDownloadUrl(
                            appContext, url, height, folder, tags, jobId = job.id,
                            stream = com.cripta.app.data.StreamSource.fromJson(o.optString("stream")),
                            title = o.optString("title").takeIf { it.isNotBlank() },
                        )
                        if (!started) complete = false
                    }
                    "convert" -> {
                        val id = o.optString("id")
                        if (id.isBlank() || id in converting) continue
                        if (repo.fileById(id) == null) { repo.deletePendingJob(job.id); continue }
                        val after = com.cripta.app.data.ConvertAfter.entries.getOrNull(o.optInt("after", -1))
                        val compress = com.cripta.app.media.CompressChoice.decode(o.opt("compress")?.toString())
                        if (!com.cripta.app.work.ConversionService.startConvert(appContext, id, after, compress)) complete = false
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                com.cripta.app.logException(android.util.Log.WARN, "HomeViewModel", "pending job ${job.kind} not resumed", e)
                complete = false
            }
        }
        return complete
    }

    suspend fun thumb(file: FileEntity): Bitmap? = thumbs.load(file)

    /** Per-file cover version; shelves re-key on it so covers refresh after a regeneration. */
    val coverVersions: StateFlow<Map<String, Int>> = thumbs.versions

    val display: StateFlow<DisplayPrefs> =
        settings.settings.map { it.display }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DisplayPrefs())

    /** Every live file with its tags, newest import first (one query shared by all shelves). */
    private val all = repo.changes.flatMapLatest { repo.allFiles() }
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), replay = 1)

    /** Header summary: how many videos / photos and how much space. */
    val summary: StateFlow<TypeCounts> = all.map { TypeCounts.of(it) }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TypeCounts())

    /** Videos started and not finished, most recently watched first. */
    val continueWatching: StateFlow<List<FileWithTags>> = all.map { list ->
        list.filter { VaultRepository.isVideo(it.file.mimeType) && (it.file.playbackPosMs ?: 0L) > 0 }
            .sortedByDescending { it.file.lastPlayedAt ?: 0L }.take(12)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recents: StateFlow<List<FileWithTags>> = all.map { it.take(24) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favorites: StateFlow<List<FileWithTags>> = all.map { list -> list.filter { it.file.isFavorite }.take(24) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Saved filters with how many files each one currently matches. */
    val savedFilters: StateFlow<List<Pair<SavedFilterEntity, Int>>> =
        // The face index too: a person given or taken a media changes their filter's count, and
        // neither the filters nor the files say so (the shortcut kept the count of before).
        // Only who is in which media (and their names, for a typed name): not every rebuild of the
        // people during a scan.
        combine(repo.changes.flatMapLatest { repo.savedFilters() }, all,
            faces.people().map { it.lookupKey }
                .distinctUntilChanged()) { saved, files, _ -> saved to files }
            .mapLatest { (saved, files) ->
                saved.map { sf ->
                    val f = filtersFromJson(sf.json)
                    // Counted as the vault will show it: people and typed names included, whole vault.
                    val people = if (f == null || f.personIds.isEmpty()) null
                        else runCatching { faces.mediaWithAll(f.personIds) }.getOrDefault(emptySet())
                    val byName = if (f == null || f.query.isBlank()) emptySet()
                        else runCatching { faces.mediaOfName(f.query) }.getOrDefault(emptySet())
                    sf to (f?.applyTo(files, people, byName)?.size ?: 0)
                }
            }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val folders: StateFlow<List<FolderEntity>> =
        repo.changes.flatMapLatest { repo.folders(null) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Newest covers of each root folder, for the folder mosaics. */
    val folderPreviews: StateFlow<Map<Long, List<FileEntity>>> =
        combine(folders, repo.changes) { list, _ -> list }
            .mapLatest { list -> repo.folderPreviews(list.map { it.id }) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /** False until the vault content has been read once, so the empty state doesn't flash on the
     *  first frame after unlock while the DB queries are still loading. */
    val loaded: StateFlow<Boolean> =
        all.map { true }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val folderStats: StateFlow<Map<Long, FolderStat>> =
        repo.changes.flatMapLatest { combine(repo.allFolders(), repo.folderAggregates()) { folders, aggs ->
            computeFolderStats(folders, aggs)
        } }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    fun publishQueue(ids: List<String>) = viewerQueue.set(ids)

    /** Encrypt picked files into the vault root (same foreground service as the Cartelle import). */
    fun importFiles(uris: List<android.net.Uri>) =
        com.cripta.app.work.ConversionService.startImport(appContext, uris, null)

    /** Ask the Cartelle screen to open this folder (the caller then switches tab). */
    fun openFolder(id: Long) = navigator.openFolder(id)

    /** The Home row of people: starred first, then the most seen; empty when Settings hides it. */
    val homePeople: StateFlow<List<com.cripta.app.data.face.FaceRepository.Person>> =
        combine(faces.people(), settings.settings.map { it.peopleOnHome }) { o, mode ->
            if (mode == "off") emptyList() else o.people.filter { it.main }.take(16)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** "blur": faces blurred until the row is touched. */
    val peopleBlurred: StateFlow<Boolean> = settings.settings.map { it.peopleOnHome == "blur" }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setPersonFavorite(id: Long, favorite: Boolean) = safeScope.launch { runCatching { faces.setFavorite(id, favorite) } }

    fun openPeople() = com.cripta.app.ui.people.PeopleNav.request()

    suspend fun faceCrop(trackId: Long) = faces.crop(trackId)

    /** Position of each tag in the library: covers draw their tags in that order. */
    val tagOrder: StateFlow<Map<Long, Int>> =
        repo.changes.flatMapLatest { repo.tags() }.map { list -> list.withIndex().associate { (i, t) -> t.id to i } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Faces on the covers of Home's shelves; none when "Persone in Home" is off. */
    val coverPeople: StateFlow<Map<String, List<Long>>> =
        combine(faces.coverFaces, settings.settings.map { it.peopleOnHome }) { m, mode -> if (mode == "off") emptyMap() else m }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** The vault, filtered on [personId]. */
    fun openPerson(personId: Long) = navigator.applyFilters(com.cripta.app.ui.vault.Filters(personIds = setOf(personId), wholeVault = true))

    /**
     * Ask the Cartelle screen to apply a saved filter (the caller then switches tab). Counted over
     * the whole vault on Home, so it opens over the whole vault (not the folder last open).
     */
    fun applySavedFilter(json: String) {
        filtersFromJson(json)?.let { navigator.applyFilters(it.copy(wholeVault = true)) }
    }

    /** The Home search pill: the query opens in Cartelle, over the whole vault. */
    fun search(query: String) = navigator.applyFilters(com.cripta.app.ui.vault.Filters(query = query, wholeVault = true))

    /** The videos of "Continua a guardare" (started, not finished), wherever they are. */
    fun showContinueWatching() =
        navigator.applyFilters(com.cripta.app.ui.vault.Filters(type = com.cripta.app.ui.vault.TypeFilter.VIDEO, inProgress = true, wholeVault = true))

    /** Open Cartelle on every file of [type], wherever it is: the summary figure tapped counted them all. */
    fun showType(type: com.cripta.app.ui.vault.TypeFilter) =
        navigator.applyFilters(com.cripta.app.ui.vault.Filters(type = type, wholeVault = true))
}

/**
 * Run [restore] if [claim] gets the turn, and give the turn back ([release]) unless it got through:
 * false, a failure or a cancel leave it to be tried again at the next unlock.
 */
internal suspend fun resumeOnce(claim: suspend () -> Boolean, release: suspend () -> Unit, restore: suspend () -> Boolean) {
    if (!claim()) return
    val complete = try {
        restore()
    } catch (e: kotlinx.coroutines.CancellationException) {
        release()
        throw e
    } catch (e: Exception) {
        false
    }
    if (!complete) release()
}
