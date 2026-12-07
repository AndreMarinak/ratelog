package org.ratelog.customlist.share.link

import org.ratelog.customlist.CustomList
import org.ratelog.user.User
import org.springframework.data.jdbc.repository.query.Modifying
import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.relational.core.mapping.Column
import org.springframework.data.repository.Repository
import org.springframework.stereotype.Repository as SpringRepository

/** A list's share link while link sharing is on (fork, private share links 2026-12-07; table `list_share_links`). */
data class ListShareLink(
    val listId: CustomList.Id,
    val token: String,
)

/** What a visitor's token opens: the list, and its owner (for "A list by andre", and to send the owner to their own page). */
data class ShareLinkTarget(
    val listId: CustomList.Id,
    val token: String,
    val ownerId: User.Id,
    val ownerName: String,
)

interface ListShareLinkRepository {
    fun findByListId(listId: CustomList.Id): ListShareLink?

    /** By the token's SHA-256 ([ShareLinkToken.hash]); null when no list has that link on. */
    fun findByTokenHash(tokenHash: String): ShareLinkTarget?

    /** Turns sharing on with [token] unless the list already has a link; returns the link the list has now. */
    fun createIfAbsent(listId: CustomList.Id, token: String, atEpochMs: Long): ListShareLink

    /** Replaces the list's link (or makes the first one): the old token stops working at once. */
    fun replace(listId: CustomList.Id, token: String, atEpochMs: Long): ListShareLink

    /** Turns sharing off; false when it was already off. */
    fun delete(listId: CustomList.Id): Boolean
}

data class ListShareLinkRow(
    @Column("list_id") val listId: Long,
    val token: String,
)

data class ShareLinkTargetRow(
    @Column("list_id") val listId: Long,
    val token: String,
    @Column("owner_id") val ownerId: Long,
    @Column("owner_name") val ownerName: String,
)

class ListShareLinkMarker

@SpringRepository
interface ListShareLinkDAO : Repository<ListShareLinkMarker, Long> {

    @Query("SELECT list_id, token FROM list_share_links WHERE list_id = :listId")
    fun findByListId(listId: Long): ListShareLinkRow?

    @Query(
        """
        SELECT l.list_id AS list_id, l.token AS token, cl.user_id AS owner_id, u.username AS owner_name
        FROM list_share_links l
        JOIN custom_lists cl ON cl.id = l.list_id
        JOIN users u ON u.id = cl.user_id
        WHERE l.token_hash = :tokenHash
        """
    )
    fun findByTokenHash(tokenHash: String): ShareLinkTargetRow?

    @Modifying
    @Query(
        """
        INSERT INTO list_share_links (list_id, token, token_hash, created_at_epoch_ms)
        VALUES (:listId, :token, :tokenHash, :atEpochMs)
        ON CONFLICT (list_id) DO NOTHING
        """
    )
    fun insertIfAbsent(listId: Long, token: String, tokenHash: String, atEpochMs: Long): Int

    @Modifying
    @Query(
        """
        INSERT INTO list_share_links (list_id, token, token_hash, created_at_epoch_ms)
        VALUES (:listId, :token, :tokenHash, :atEpochMs)
        ON CONFLICT (list_id) DO UPDATE SET token = EXCLUDED.token, token_hash = EXCLUDED.token_hash,
            created_at_epoch_ms = EXCLUDED.created_at_epoch_ms
        """
    )
    fun upsert(listId: Long, token: String, tokenHash: String, atEpochMs: Long): Int

    @Modifying
    @Query("DELETE FROM list_share_links WHERE list_id = :listId")
    fun delete(listId: Long): Int
}

@SpringRepository
class ListShareLinkRepositoryImpl(
    private val dao: ListShareLinkDAO,
) : ListShareLinkRepository {

    override fun findByListId(listId: CustomList.Id): ListShareLink? =
        dao.findByListId(listId.value)?.let { ListShareLink(CustomList.Id(it.listId), it.token) }

    override fun findByTokenHash(tokenHash: String): ShareLinkTarget? = dao.findByTokenHash(tokenHash)?.let {
        ShareLinkTarget(CustomList.Id(it.listId), it.token, User.Id(it.ownerId), it.ownerName)
    }

    override fun createIfAbsent(listId: CustomList.Id, token: String, atEpochMs: Long): ListShareLink {
        dao.insertIfAbsent(listId.value, token, ShareLinkToken.hash(token), atEpochMs)
        return findByListId(listId) ?: ListShareLink(listId, token)
    }

    override fun replace(listId: CustomList.Id, token: String, atEpochMs: Long): ListShareLink {
        dao.upsert(listId.value, token, ShareLinkToken.hash(token), atEpochMs)
        return ListShareLink(listId, token)
    }

    override fun delete(listId: CustomList.Id): Boolean = dao.delete(listId.value) > 0
}
