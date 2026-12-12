package com.spendsense.offlinetracker

import android.content.ContextWrapper
import com.spendsense.offlinetracker.data.local.ActivityLogDao
import com.spendsense.offlinetracker.data.local.ActivityLogEntry
import com.spendsense.offlinetracker.data.local.ExpenseTag
import com.spendsense.offlinetracker.data.local.ExpenseTagDao
import com.spendsense.offlinetracker.data.local.MatchMode
import com.spendsense.offlinetracker.data.local.TagColors
import com.spendsense.offlinetracker.data.local.TrackedSender
import com.spendsense.offlinetracker.data.local.TrackedSenderDao
import com.spendsense.offlinetracker.data.local.TransactionCategory
import com.spendsense.offlinetracker.data.local.TransactionDao
import com.spendsense.offlinetracker.data.local.TransactionRecord
import com.spendsense.offlinetracker.data.repository.ExpenseRepository
import com.spendsense.offlinetracker.data.repository.TagAddResult
import com.spendsense.offlinetracker.data.sync.CloudBackupRepository
import com.spendsense.offlinetracker.data.sync.SyncResult
import com.spendsense.offlinetracker.ui.navigation.AppDestination
import com.spendsense.offlinetracker.ui.navigation.NavigationTransitions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TagsAndNavigationTest {

    private lateinit var tagDao: InMemoryExpenseTagDao
    private lateinit var transactionDao: RepoInMemoryTransactionDao
    private lateinit var repository: ExpenseRepository

    @Before
    fun setup() {
        tagDao = InMemoryExpenseTagDao()
        transactionDao = RepoInMemoryTransactionDao()
        repository = ExpenseRepository(
            context = ContextWrapper(null),
            senderDao = NoOpTrackedSenderDao(),
            transactionDao = transactionDao,
            activityLogDao = NoOpActivityLogDao(),
            tagDao = tagDao,
            cloudBackupRepository = NoOpCloudBackupRepository()
        )
    }

    @Test
    fun `only Me is default while Home is a removable preset that stays deleted`() = runBlocking {
        repository.ensureDefaultTags()
        val tags = repository.observeTags().first()
        assertEquals(2, tags.size)
        assertEquals(listOf("Me", "Home"), tags.map { it.name })

        val meTag = tags.first { it.name == "Me" }
        val homeTag = tags.first { it.name == "Home" }
        assertTrue(meTag.isDefault)
        assertFalse(homeTag.isDefault)

        // Default Me cannot be removed
        assertFalse(repository.deleteTag(meTag))
        // Preset Home CAN be removed and does not get re-seeded after deletion
        assertTrue(repository.deleteTag(homeTag))
        repository.ensureDefaultTags()
        assertEquals(listOf("Me"), repository.observeTags().first().map { it.name })
    }

    @Test
    fun `adding custom tags Mom and Dad enforces uniqueness and allows deletion`() = runBlocking {
        repository.ensureDefaultTags()

        val momRes = repository.addTag("Mom", TagColors.PRESETS[2])
        assertTrue(momRes is TagAddResult.Added)
        val dadRes = repository.addTag(" Dad ", TagColors.PRESETS[3])
        assertTrue(dadRes is TagAddResult.Added)

        val dupRes = repository.addTag("mom", TagColors.PRESETS[4])
        assertTrue(dupRes is TagAddResult.Error)

        val reservedRes = repository.addTag("Ignore", TagColors.PRESETS[4])
        assertTrue(reservedRes is TagAddResult.Error)

        val allNames = repository.observeTags().first().map { it.name }
        assertEquals(listOf("Me", "Home", "Mom", "Dad"), allNames)

        val momTag = (momRes as TagAddResult.Added).tag
        assertTrue(repository.deleteTag(momTag))
        assertEquals(listOf("Me", "Home", "Dad"), repository.observeTags().first().map { it.name })
    }

    @Test
    fun `confirming and retagging transactions assigns custom and default tags properly`() = runBlocking {
        val insertedId = transactionDao.insert(
            TransactionRecord(
                senderId = "AD-FEDBNK",
                rawMessage = "Your txn of 662.00 at Swiggy",
                messageHash = "hash1",
                amount = 662.0,
                recipient = "Swiggy",
                category = TransactionCategory.PENDING
            )
        )
        val pending = transactionDao.getById(insertedId)!!

        repository.confirmTransaction(pending, 662.0, "Swiggy", "Mom")
        val afterMom = transactionDao.getById(insertedId)!!
        assertEquals(TransactionCategory.CUSTOM, afterMom.category)
        assertEquals("Mom", afterMom.resolvedTagName())
        assertTrue(afterMom.category.isConfirmed())

        repository.retagTransaction(afterMom, "Home")
        val afterHome = transactionDao.getById(insertedId)!!
        assertEquals(TransactionCategory.HOME, afterHome.category)
        assertEquals("Home", afterHome.resolvedTagName())
    }

    @Test
    fun `legacy records without explicit tagName resolve cleanly from TransactionCategory`() {
        val legacyHome = TransactionRecord(
            senderId = "HDFC",
            rawMessage = "msg",
            messageHash = "1",
            amount = 100.0,
            recipient = "Market",
            category = TransactionCategory.HOME
        )
        val legacyMe = legacyHome.copy(category = TransactionCategory.ME)

        assertEquals("Home", legacyHome.resolvedTagName())
        assertEquals("Me", legacyMe.resolvedTagName())
    }

    @Test
    fun `navigation transitions preserve strictly ordered forward and back directions across all pages`() {
        val routes = AppDestination.entries
        assertEquals(6, routes.size)
        assertEquals(
            listOf(
                AppDestination.DASHBOARD,
                AppDestination.SENDERS,
                AppDestination.ACTIVITY,
                AppDestination.AI_ENGINE,
                AppDestination.SETTINGS
            ),
            AppDestination.bottomBarDestinations
        )

        for (i in 0 until routes.size - 1) {
            val from = routes[i].route
            val to = routes[i + 1].route
            assertTrue("Expected forward transition from $from -> $to", NavigationTransitions.isForward(from, to))
            assertFalse("Expected backward transition from $to -> $from", NavigationTransitions.isForward(to, from))
        }

        // Settings -> Manage Tags sub-page must be strictly forward, and back must be reverse
        assertTrue(NavigationTransitions.isForward(AppDestination.SETTINGS.route, AppDestination.TAGS.route))
        assertFalse(NavigationTransitions.isForward(AppDestination.TAGS.route, AppDestination.SETTINGS.route))
        assertEquals(AppDestination.TAGS, AppDestination.fromRoute("settings/tags"))
        assertEquals(AppDestination.DASHBOARD, AppDestination.fromRoute(null))
    }
}

private class InMemoryExpenseTagDao : ExpenseTagDao {
    private val items = mutableListOf<ExpenseTag>()
    private val flow = MutableStateFlow<List<ExpenseTag>>(emptyList())
    private var nextId = 1L

    override fun observeAll(): Flow<List<ExpenseTag>> = flow

    override suspend fun getAll(): List<ExpenseTag> = flow.value

    override suspend fun findByNameIgnoreCase(name: String): ExpenseTag? =
        items.firstOrNull { it.name.trim().equals(name.trim(), ignoreCase = true) }

    override suspend fun insert(tag: ExpenseTag): Long {
        val withId = if (tag.id == 0L) tag.copy(id = nextId++) else tag
        items.add(withId)
        emit()
        return withId.id
    }

    override suspend fun insertAllIgnore(tags: List<ExpenseTag>) {
        tags.forEach { tag ->
            if (findByNameIgnoreCase(tag.name) == null) {
                val withId = if (tag.id == 0L) tag.copy(id = nextId++) else tag
                items.add(withId)
            }
        }
        emit()
    }

    override suspend fun deleteCustomById(id: Long): Int {
        val removed = items.removeAll { it.id == id && !it.isDefault }
        if (removed) emit()
        return if (removed) 1 else 0
    }

    override suspend fun count(): Int = items.size

    private fun emit() {
        flow.value = items.sortedWith(
            compareByDescending<ExpenseTag> { it.isDefault }
                .thenBy { it.sortOrder }
                .thenBy { it.createdAt }
        )
    }
}

private class RepoInMemoryTransactionDao : TransactionDao {
    private val items = mutableListOf<TransactionRecord>()
    private val flow = MutableStateFlow<List<TransactionRecord>>(emptyList())
    private var nextId = 1L

    override fun observeConfirmed(): Flow<List<TransactionRecord>> =
        flow.map { list -> list.filter { it.category.isConfirmed() } }

    override fun observePendingAndReview(): Flow<List<TransactionRecord>> =
        flow.map { list -> list.filter { it.category == TransactionCategory.PENDING || it.category == TransactionCategory.NEEDS_REVIEW } }

    override fun observeById(id: Long): Flow<TransactionRecord?> =
        flow.map { list -> list.firstOrNull { it.id == id } }

    override suspend fun getById(id: Long): TransactionRecord? = items.firstOrNull { it.id == id }

    override suspend fun insert(record: TransactionRecord): Long {
        val withId = if (record.id == 0L) record.copy(id = nextId++) else record
        items.add(withId)
        flow.value = items.toList()
        return withId.id
    }

    override suspend fun update(record: TransactionRecord) {
        val idx = items.indexOfFirst { it.id == record.id }
        if (idx >= 0) items[idx] = record
        flow.value = items.toList()
    }

    override suspend fun deleteById(id: Long) {
        items.removeAll { it.id == id }
        flow.value = items.toList()
    }

    override suspend fun countRecentDuplicate(senderId: String, messageHash: String, sinceTimestamp: Long): Int = 0
    override suspend fun countByMessageHash(messageHash: String): Int = 0
    override suspend fun findByMessageHash(messageHash: String): TransactionRecord? = null
    override suspend fun countRecentSimilarTransaction(amount: Double, recipient: String, sinceTimestamp: Long): Int = 0
    override suspend fun getUnsyncedConfirmed(): List<TransactionRecord> = emptyList()
    override suspend fun markSynced(ids: List<Long>) = Unit
}

private class NoOpTrackedSenderDao : TrackedSenderDao {
    private val flow = MutableStateFlow<List<TrackedSender>>(emptyList())
    override fun observeAll(): Flow<List<TrackedSender>> = flow
    override suspend fun getActiveSenders(): List<TrackedSender> = emptyList()
    override suspend fun findByPattern(pattern: String): TrackedSender? = null
    override suspend fun insert(sender: TrackedSender): Long = 0L
    override suspend fun insertAll(senders: List<TrackedSender>): List<Long> = emptyList()
    override suspend fun update(sender: TrackedSender) = Unit
    override suspend fun deleteById(id: Long) = Unit
}

private class NoOpActivityLogDao : ActivityLogDao {
    private val flow = MutableStateFlow<List<ActivityLogEntry>>(emptyList())
    override fun observeRecent(limit: Int): Flow<List<ActivityLogEntry>> = flow
    override suspend fun getBySenderSince(senderId: String, sinceTimestamp: Long): List<ActivityLogEntry> = emptyList()
    override suspend fun insert(entry: ActivityLogEntry): Long = 0L
    override suspend fun clearAll() = Unit
}

private class NoOpCloudBackupRepository : CloudBackupRepository {
    override suspend fun syncPendingTransactions(): SyncResult = SyncResult.Disabled
    override suspend fun syncSingleTransaction(record: TransactionRecord): SyncResult = SyncResult.Disabled
}
