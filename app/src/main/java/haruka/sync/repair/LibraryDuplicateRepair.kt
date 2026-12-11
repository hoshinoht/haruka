package haruka.sync.repair

import android.net.Uri
import dev.zacsweers.metro.Inject
import eu.kanade.domain.manga.model.hasCustomCover
import eu.kanade.tachiyomi.data.backup.create.BackupCreator
import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import haruka.chapter.dedup.DedupSettings
import haruka.sync.SyncManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tachiyomi.data.Database
import tachiyomi.domain.backup.model.RestoredHistory
import tachiyomi.domain.backup.model.RestoredManga
import tachiyomi.domain.backup.repository.RestoreRepository
import tachiyomi.domain.category.repository.CategoryRepository
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.repository.TrackRepository
import tachiyomi.source.local.isLocal

@Inject
class LibraryDuplicateRepair(
    private val database: Database,
    private val manga: MangaRepository,
    private val chapters: ChapterRepository,
    private val categories: CategoryRepository,
    private val history: HistoryRepository,
    private val tracks: TrackRepository,
    private val restore: RestoreRepository,
    private val sources: SourceManager,
    private val downloads: DownloadManager,
    private val coverCache: CoverCache,
    private val dedup: DedupSettings,
    private val sync: SyncManager,
    private val backup: BackupCreator.Factory,
) {
    suspend fun scan(): DuplicateScan = withContext(Dispatchers.IO) {
        val favorites = manga.getFavorites()
            .filterNot(Manga::isLocal)
            .filter { it.title.isNotBlank() }
        val groups = favorites.groupBy { it.source to titleKey(it.title) }
            .values.filter { it.size > 1 }
        val crossSource = favorites.groupBy { titleKey(it.title) }.values
            .filter { group -> group.any { it.source != group.first().source } }
        val rows = groups.filter { it.size == 2 }.flatten()
        val chapterRows = rows.map { it.id }.chunked(200).flatMap { chapters.getChaptersByMangaIds(it).entries }
            .associate { it.key to it.value }
        val categoryRows = rows.map { it.id }.chunked(200).flatMap { categories.getCategoriesByMangaIds(it).entries }
            .associate { it.key to it.value }
        val downloadCounts = downloads.getDownloadCounts(rows)
        val sourceNames = favorites.map { it.source }.distinct().associateWith { sources.getOrStub(it).name }
        val pairs = groups.filter { it.size == 2 }.map { pair ->
            val (first, second) = pair.sortedBy { it.id }
            val copies = listOf(first, second).map { entry ->
                val entryChapters = chapterRows[entry.id].orEmpty()
                DuplicateCopy(
                    entry,
                    entryChapters.count { it.read },
                    entryChapters.size,
                    downloadCounts[entry.id] ?: 0,
                    categoryRows[entry.id].orEmpty().map { it.name },
                )
            }
            DuplicatePair(
                copies,
                sourceNames.getValue(first.source),
                matchingChapterIndex(chapterRows[first.id].orEmpty(), chapterRows[second.id].orEmpty()),
            )
        }.sortedWith(
            compareByDescending<DuplicatePair> {
                it.matchingChapters
            }.thenBy { it.copies.first().manga.title },
        )
        DuplicateScan(
            pairs,
            groups.filter { it.size > 2 }.map { group -> group.map { it to sourceNames.getValue(it.source) } },
            crossSource.sortedBy { titleKey(it.first().title) }
                .map { group -> group.map { it to sourceNames.getValue(it.source) } },
            canApply = sync.canRepairLibrary(),
        )
    }

    suspend fun repair(uri: Uri, choices: List<DuplicateChoice>): RepairResult = withContext(Dispatchers.IO) {
        sync.withLibraryRepairLock {
            backup.create(isAutoBackup = false).backup(
                uri,
                BackupOptions(
                    readEntries = false,
                    appSettings = false,
                    extensionStores = false,
                    sourceSettings = false,
                ),
            )
            var removed = 0
            var skipped = 0
            for (choice in choices) {
                if (apply(choice)) removed++ else skipped++
            }
            RepairResult(removed, skipped)
        }
    }

    private suspend fun apply(choice: DuplicateChoice): Boolean = database.transactionWithResult {
        val kept = manga.getMangaByUrlAndSourceId(choice.keep.url, choice.keep.source)
        val duplicate = manga.getMangaByUrlAndSourceId(choice.remove.url, choice.remove.source)
        if (kept?.id != choice.keep.id || duplicate?.id != choice.remove.id || !kept.favorite || !duplicate.favorite) {
            return@transactionWithResult false
        }
        if (kept.source != duplicate.source || titleKey(kept.title) != titleKey(duplicate.title)) {
            return@transactionWithResult false
        }
        val keptChapters = chapters.getChapterByMangaId(kept.id)
        val duplicateChapters = chapters.getChapterByMangaId(duplicate.id)
        if (!matchingChapterIndex(keptChapters, duplicateChapters)) return@transactionWithResult false
        if (duplicate.notes.isNotBlank() && kept.notes.isNotBlank() && duplicate.notes != kept.notes) {
            return@transactionWithResult false
        }
        if (duplicate.hasCustomCover(coverCache)) return@transactionWithResult false
        val duplicateOverride = dedup.override(duplicate.id)
        if (duplicateOverride != null && duplicateOverride != dedup.override(kept.id)) {
            return@transactionWithResult false
        }
        val keptTracks = tracks.getTracksByMangaId(kept.id).associateBy { it.trackerId }
        val duplicateTracks = tracks.getTracksByMangaId(duplicate.id)
        if (duplicateTracks.any { incoming ->
                val current = keptTracks[incoming.trackerId] ?: return@any false
                incoming.copy(id = current.id, mangaId = current.mangaId, lastChapterRead = current.lastChapterRead) !=
                    current
            }
        ) {
            return@transactionWithResult false
        }
        val categoryIds = categories.getCategoriesByMangaIds(listOf(kept.id, duplicate.id)).values.flatten()
            .filterNot { it.isSystemCategory }.map { it.id }.distinct()
        val duplicateHistory = history.getHistoryByMangaId(duplicate.id).associateBy { it.chapterId }
        restore.restoreManga(
            listOf(
                RestoredManga(
                    manga = kept.copy(favoriteAt = minOf(kept.favoriteAt!!, duplicate.favoriteAt!!)),
                    chapters = duplicateChapters,
                    categoryIds = categoryIds,
                    history = duplicateChapters.mapNotNull { chapter ->
                        val record = duplicateHistory[chapter.id] ?: return@mapNotNull null
                        RestoredHistory(chapter.url, record.readAt, record.readDuration)
                    },
                    tracks = duplicateTracks,
                    excludedScanlators = manga.getExcludedScanlators(duplicate.id).toList(),
                ),
            ),
        ) { MangaUpdate(kept.id) {} }
        if (kept.notes.isBlank() && duplicate.notes.isNotBlank()) {
            check(manga.update(MangaUpdate(kept.id) { notes = duplicate.notes }))
        }
        check(manga.update(MangaUpdate(duplicate.id) { favoriteAt = null }))
        true
    }
}

private fun matchingChapterIndex(first: List<Chapter>, second: List<Chapter>): Boolean =
    first.isNotEmpty() && first.size == second.size && first.map { it.url }.toSet() == second.map { it.url }.toSet()

private fun titleKey(title: String): String = title.trim().lowercase()

data class DuplicateScan(
    val pairs: List<DuplicatePair>,
    val largerGroups: List<List<Pair<Manga, String>>>,
    val crossSource: List<List<Pair<Manga, String>>>,
    val canApply: Boolean,
)

data class DuplicatePair(val copies: List<DuplicateCopy>, val source: String, val matchingChapters: Boolean) {
    val id get() = copies.first().manga.id

    fun choose(keeperId: Long) = DuplicateChoice(
        keep = copies.single { it.manga.id == keeperId }.manga,
        remove = copies.single { it.manga.id != keeperId }.manga,
    )

    fun suggestedKeeper(): Long = copies.maxWith(
        compareBy<DuplicateCopy> { it.downloadCount }.thenBy { it.readCount }.thenByDescending { it.manga.id },
    ).manga.id
}

data class DuplicateCopy(
    val manga: Manga,
    val readCount: Int,
    val chapterCount: Int,
    val downloadCount: Int,
    val categories: List<String>,
)

data class DuplicateChoice(val keep: Manga, val remove: Manga)

data class RepairResult(val removed: Int, val skipped: Int)
