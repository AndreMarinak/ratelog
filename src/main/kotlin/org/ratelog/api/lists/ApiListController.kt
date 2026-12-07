package org.ratelog.api.lists

import org.ratelog.ListName
import org.ratelog.annotations.CurrentUser
import org.ratelog.api.AddItemsRequest
import org.ratelog.api.ApiException
import org.ratelog.api.CreateListRequest
import org.ratelog.api.ItemInput
import org.ratelog.api.MoveItemRequest
import org.ratelog.api.SetOrderRequest
import org.ratelog.api.apiName
import org.ratelog.api.TitleDto
import org.ratelog.api.UpdateListRequest
import org.ratelog.api.badRequest
import org.ratelog.api.forbidden
import org.ratelog.api.media.MediaImporter
import org.ratelog.api.notFound
import org.ratelog.api.parseMediaType
import org.ratelog.api.toDto
import org.ratelog.MediaType
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.CustomListItem
import org.ratelog.customlist.CustomListRepository
import org.ratelog.customlist.create.CreateListCommand
import org.ratelog.customlist.create.CreateListError
import org.ratelog.customlist.create.CreateListHandler
import org.ratelog.customlist.create.ListLimitPolicy
import org.ratelog.customlist.delete.DeleteListCommand
import org.ratelog.customlist.delete.DeleteListHandler
import org.ratelog.customlist.official.OfficialCategory
import org.ratelog.customlist.official.OfficialListRepository
import org.ratelog.customlist.official.category.SetOfficialCategory
import org.ratelog.customlist.official.category.SetOfficialCategoryError
import org.ratelog.customlist.official.category.SetOfficialCategoryHandler
import org.ratelog.customlist.official.effectiveCategory
import org.ratelog.customlist.order.ListOptionsRepository
import org.ratelog.customlist.order.ListOrder
import org.ratelog.customlist.order.move.MoveListItem
import org.ratelog.customlist.order.move.MoveListItemError
import org.ratelog.customlist.order.move.MoveListItemHandler
import org.ratelog.customlist.order.move.MoveTarget
import org.ratelog.customlist.order.numbered.SetListNumbered
import org.ratelog.customlist.order.numbered.SetListNumberedHandler
import org.ratelog.customlist.order.setorder.SetListOrder
import org.ratelog.customlist.order.setorder.SetListOrderError
import org.ratelog.customlist.order.setorder.SetListOrderHandler
import org.ratelog.customlist.official.mark.SetListOfficial
import org.ratelog.customlist.official.mark.SetListOfficialError
import org.ratelog.customlist.official.mark.SetListOfficialHandler
import org.ratelog.customlist.progress.GetListProgressHandler
import org.ratelog.customlist.removeitem.RemoveFromListCommand
import org.ratelog.customlist.removeitem.RemoveFromListHandler
import org.ratelog.customlist.update.UpdateListCommand
import org.ratelog.customlist.update.UpdateListError
import org.ratelog.customlist.update.UpdateListHandler
import org.ratelog.customlist.share.link.ShareLinkHandler
import org.ratelog.customlist.share.link.ShareLinkUrl
import org.ratelog.user.User
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

data class ListSummaryDto(
    val id: Long,
    val name: String,
    val isPublic: Boolean,
    /** An admin-curated list every account can read (fork). */
    val isOfficial: Boolean,
    val itemCount: Int,
    val url: String,
    /** Fork: the list page shows ranks (false = a plain collection; the order is kept either way). */
    val numbered: Boolean = true,
    /** Fork (2026-12-06): an official list's tab on /lists/official (`best`, `genres`, `people`, `series`, `tv`); null otherwise. */
    val category: String? = null,
)

data class ListItemDto(
    /** 1-based place in the list (fork: contiguous; it used to be the stored sort key, with gaps after removals). */
    val position: Int,
    val tmdbId: Int,
    val type: String,
    val title: String,
    val year: Int?,
    val posterUrl: String?,
    /** The token user's status (`want_to_watch`, `watching`, `watched`, `dropped`), or null. */
    val status: String? = null,
    /** The token user's score, or null if unrated. */
    val score: Double? = null,
    /** Rated, or status `watched`. */
    val seen: Boolean = false,
    /** Fork (2026-11-24): on your watchlist, independent of `status` (a `watched` title can be on it too, to rewatch). */
    val onWatchlist: Boolean = false,
)

/** How many of the list's items the token user has seen. */
data class ListProgressDto(val seen: Int, val total: Int)

data class ListDetailDto(
    val id: Long,
    val name: String,
    val isPublic: Boolean,
    val isOfficial: Boolean,
    val url: String,
    val items: List<ListItemDto>,
    val progress: ListProgressDto,
    /** Fork: see [ListSummaryDto.numbered]. */
    val numbered: Boolean = true,
    /** Fork: see [ListSummaryDto.category]. */
    val category: String? = null,
    /**
     * Fork (private share links, 2026-12-07): the list's secret link (absolute `https://.../s/{token}`) while its owner
     * has link sharing on, else null. Owner only: always null for anyone else.
     */
    val shareLink: String? = null,
)

/** Fork (private share links, 2026-12-07): `POST /api/v1/lists/{id}/share-link`. */
data class ShareLinkDto(val shareLink: String)

data class CreateListResponse(val list: ListDetailDto, val items: AddItemsResult?)

@RestController
@RequestMapping("/api/v1/lists")
class ApiListController(
    private val customListRepository: CustomListRepository,
    private val createListHandler: CreateListHandler,
    private val updateListHandler: UpdateListHandler,
    private val deleteListHandler: DeleteListHandler,
    private val removeFromListHandler: RemoveFromListHandler,
    private val addListItemsService: AddListItemsService,
    private val mediaImporter: MediaImporter,
    private val getListProgressHandler: GetListProgressHandler,
    private val officialLists: OfficialListRepository,
    private val setListOfficialHandler: SetListOfficialHandler,
    private val setOfficialCategoryHandler: SetOfficialCategoryHandler,
    private val listOptions: ListOptionsRepository,
    private val setListNumberedHandler: SetListNumberedHandler,
    private val moveListItemHandler: MoveListItemHandler,
    private val setListOrderHandler: SetListOrderHandler,
    private val shareLinks: ShareLinkHandler,
) {
    /** Your own lists. Everyone's official lists are at `GET /api/v1/lists/official`. */
    @GetMapping
    fun lists(@CurrentUser user: User): List<ListSummaryDto> {
        val lists = customListRepository.findByUserId(user.id!!)
        val ids = lists.mapNotNull { it.id }
        val official = officialLists.officialAmong(ids)
        val plain = listOptions.plainAmong(ids)
        return lists.map {
            ListSummaryDto(
                it.id!!.value, it.name.value, it.isPublic, it.id in official, it.items.size, "/list/${it.id.value}", it.id !in plain,
                category = if (it.id in official) categoryOf(it) else null,
            )
        }
    }

    /** Your lists, and public official lists (any token can read those). */
    @GetMapping("/{id}")
    fun list(@CurrentUser user: User, @PathVariable id: Long): ListDetailDto = detail(readableList(user, id), user)

    @PostMapping
    fun create(@CurrentUser user: User, @RequestBody body: CreateListRequest): ResponseEntity<CreateListResponse> {
        checkBatchSize(body.items)
        val official = body.isOfficial == true
        // Checked before anything is created, so a refused request leaves no list behind.
        if (official && !user.role.isAdminLike) throw forbidden(ADMIN_ONLY)
        val category = parseCategory(body.officialCategory)
        if (body.officialCategory != null && !user.role.isAdminLike) throw forbidden(CATEGORY_ADMIN_ONLY)
        if (body.officialCategory != null && !official) throw badRequest("not_official", "officialCategory needs isOfficial: true")
        // Official never implies public (2026-11-23): an official list created private is hidden until made public.
        val isPublic = body.isPublic == true
        val list = createListHandler.handle(CreateListCommand(user.id!!, body.name.orEmpty(), isPublic)).fold(
            { error ->
                throw when (error) {
                    CreateListError.InvalidListName -> badRequest("invalid_name", "name must be 1-100 characters")
                    CreateListError.ListLimitExceeded -> badRequest("list_limit", "List limit reached (${ListLimitPolicy.USER_MAX} per account, ${ListLimitPolicy.ADMIN_MAX} for admins)")
                }
            },
            { it }
        )
        if (official) setOfficial(list.id!!, user, true, category.value)
        if (body.numbered == false) setNumbered(list.id!!, user, false)
        val itemsResult = if (body.items.isEmpty()) null
        else addListItemsService.addItems(list.id!!, user.id, user.metadataLang, body.items)

        val fresh = customListRepository.findById(list.id!!)!!
        return ResponseEntity.status(HttpStatus.CREATED).body(CreateListResponse(detail(fresh, user), itemsResult))
    }

    /**
     * `name` / `isPublic`: the owner only, except that an official list's name is an admin's to change (2026-12-07: its
     * owner gets `403 official_name_locked`; an admin may rename someone else's public official list). `isOfficial`:
     * admin tokens only, on any list; sending its current value is a no-op for anyone (so a GET response can be sent
     * back). Everything is checked before anything changes.
     */
    fun update(@CurrentUser user: User, @PathVariable id: Long, @RequestBody body: UpdateListRequest): ListDetailDto {
        val list = customListRepository.findById(CustomList.Id(id)) ?: throw notFound("List $id not found")
        val listId = list.id!!
        val isOwner = list.userId == user.id
        val isAdmin = user.role.isAdminLike
        val official = officialLists.isOfficial(listId)
        val changesOfficial = body.isOfficial != null && body.isOfficial != official
        val officialAfter = if (body.isOfficial != null) body.isOfficial else official
        // An admin can mark a list it can read (public, or its own; 2026-12-06), un-mark any official one, hidden ones
        // included, and set an official list's category. Answers for a list the caller can't read go through [patch].
        val adminReach = isAdmin && ((body.isOfficial == true && list.isPublic) || (official && (body.isOfficial == false || body.officialCategory != null)))

        // Others' lists stay hidden (404) unless they are public official lists, or an admin is marking / un-marking.
        if (!isOwner && !(official && list.isPublic) && !adminReach) throw notFound("List $id not found")
        // Fork (2026-12-06): an official list's category, admins only; "auto" lets the name decide again.
        val category = parseCategory(body.officialCategory)
        if (changesOfficial && !isAdmin) throw forbidden(ADMIN_ONLY)
        if (body.officialCategory != null && !isAdmin) throw forbidden(CATEGORY_ADMIN_ONLY)
        if (body.officialCategory != null && !officialAfter) throw badRequest("not_official", "Only official lists have an officialCategory")
        val editsList = body.name != null || body.isPublic != null
        // Fork (2026-12-07): an admin may rename someone else's public official list (the name only).
        val adminRename = isAdmin && official && list.isPublic && body.name != null &&
            (body.isPublic ?: list.isPublic) == list.isPublic && body.numbered == null && body.isOfficial != false
        if ((editsList || body.numbered != null) && !isOwner && !adminRename) {
            throw forbidden("Only the list's owner can change its name, visibility or numbering")
        }
        val newName = body.name?.let { ListName.parse(it).getOrNull() ?: throw badRequest("invalid_name", "name must be 1-100 characters") }
        // Fork (2026-12-07): once a list is official only an admin renames it; un-marking it lifts the lock.
        if (newName != null && newName.value != list.name.value && official && !isAdmin) throw officialNameLocked()

        // The mark and the visibility are independent (official lists can be private since 2026-11-23): neither
        // step changes the other, so the order doesn't matter.
        if (changesOfficial && body.isOfficial == false) setOfficial(listId, user, false)
        if (editsList) {
            updateListHandler.handle(
                UpdateListCommand(listId, user.id!!, body.name ?: list.name.value, body.isPublic ?: list.isPublic, isAdmin)
            ).onLeft { error ->
                throw when (error) {
                    UpdateListError.InvalidListName -> badRequest("invalid_name", "name must be 1-100 characters")
                    UpdateListError.OfficialNameLocked -> officialNameLocked()
                    UpdateListError.ListNotFound, UpdateListError.NotOwner -> notFound("List $id not found")
                }
            }
        }
        if (changesOfficial && body.isOfficial == true) setOfficial(listId, user, true, category.value)
        else if (body.officialCategory != null) setCategory(listId, user, category.value)
        body.numbered?.let { setNumbered(listId, user, it) }
        return detail(customListRepository.findById(listId)!!, user)
    }

    /**
     * Fork (2026-12-06): the HTTP answer to [update]. The list comes back only to a caller who can read it (its owner, or
     * anyone when it is public); an admin un-marking someone else's hidden list, or setting its category, gets just
     * `{id, isOfficial, category}`.
     */
    @PatchMapping("/{id}")
    fun patch(@CurrentUser user: User, @PathVariable id: Long, @RequestBody body: UpdateListRequest): Any {
        val updated = update(user, id, body)
        val ownerId = customListRepository.findById(CustomList.Id(id))?.userId
        return if (updated.isPublic || ownerId == user.id) updated
        else mapOf("id" to updated.id, "isOfficial" to updated.isOfficial, "category" to updated.category)
    }

    @DeleteMapping("/{id}")
    fun delete(@CurrentUser user: User, @PathVariable id: Long): ResponseEntity<Unit> {
        val list = ownedList(user, id)
        deleteListHandler.handle(DeleteListCommand(list.id!!, user.id!!)).onLeft { throw notFound("List $id not found") }
        return ResponseEntity.noContent().build()
    }

    /**
     * Fork (private share links, 2026-12-07): a new secret link to the list, for people without an account (read-only,
     * `GET /s/{token}`). Always a fresh one: an existing link stops working at once. Owner only. Read the current link
     * without changing it from `shareLink` on `GET /api/v1/lists/{id}`.
     */
    @PostMapping("/{id}/share-link")
    fun newShareLink(@CurrentUser user: User, @PathVariable id: Long): ShareLinkDto {
        val list = ownedList(user, id)
        val token = shareLinks.renew(list.id!!, user.id!!).fold({ throw notFound("List $id not found") }, { it.token!! })
        return ShareLinkDto(ShareLinkUrl.of(token))
    }

    /** Fork (private share links, 2026-12-07): turns link sharing off; the link stops working at once. Owner only. */
    @DeleteMapping("/{id}/share-link")
    fun turnOffShareLink(@CurrentUser user: User, @PathVariable id: Long): ResponseEntity<Unit> {
        val list = ownedList(user, id)
        shareLinks.turnOff(list.id!!, user.id!!).onLeft { throw notFound("List $id not found") }
        return ResponseEntity.noContent().build()
    }

    /** Append titles in order. Each item: `{tmdbId, type}` or `{title, year?, type?}`, optionally with a `position` to insert at. */
    @PostMapping("/{id}/items")
    fun addItems(@CurrentUser user: User, @PathVariable id: Long, @RequestBody body: AddItemsRequest): AddItemsResult {
        val list = ownedList(user, id)
        if (body.items.isEmpty()) throw badRequest("invalid_parameter", "items must not be empty")
        checkBatchSize(body.items)
        return addListItemsService.addItems(list.id!!, user.id!!, user.metadataLang, body.items)
    }

    @DeleteMapping("/{id}/items/{type}/{tmdbId}")
    fun removeItem(
        @CurrentUser user: User,
        @PathVariable id: Long,
        @PathVariable type: String,
        @PathVariable tmdbId: Int,
    ): ResponseEntity<Unit> {
        val list = ownedList(user, id)
        val mediaType = parseMediaType(type)!!
        val local = mediaImporter.findLocal(tmdbId, mediaType, user.metadataLang)
            ?: throw notFound("That title is not in this list")
        val item = customListRepository.findItemByListIdAndMediaIdAndMediaType(list.id!!, local.id, mediaType.name)
            ?: throw notFound("That title is not in this list")
        removeFromListHandler.handle(RemoveFromListCommand(list.id, user.id!!, item.id!!))
            .onLeft { throw notFound("That title is not in this list") }
        return ResponseEntity.noContent().build()
    }

    /** Fork: moves one title to a 1-based `position` (past the end = last); the rest shift. Owner only. */
    @PatchMapping("/{id}/items/{type}/{tmdbId}")
    fun moveItem(
        @CurrentUser user: User,
        @PathVariable id: Long,
        @PathVariable type: String,
        @PathVariable tmdbId: Int,
        @RequestBody body: MoveItemRequest,
    ): ListDetailDto {
        val list = ownedList(user, id)
        val position = body.position ?: throw badRequest("invalid_parameter", "position is required (1 = first)")
        if (position < 1) throw badRequest("invalid_parameter", "position must be 1 or more (1 = first)")
        val item = itemOf(list, parseMediaType(type)!!, tmdbId, user) ?: throw notFound("That title is not in this list")
        moveListItemHandler.handle(MoveListItem(list.id!!, user.id!!, item.id!!, MoveTarget.Place(position))).onLeft { error ->
            throw when (error) {
                MoveListItemError.ItemNotFound -> notFound("That title is not in this list")
                MoveListItemError.ListNotFound, MoveListItemError.NotOwner -> notFound("List $id not found")
            }
        }
        return detail(customListRepository.findById(list.id)!!, user)
    }

    /**
     * Fork: sets the order at once. `items` are titles of the list (`{tmdbId, type}`) in their new order; titles left
     * out keep their order after them. Anything unknown or repeated is a 400 and nothing changes. Owner only.
     */
    @PutMapping("/{id}/order")
    fun setOrder(@CurrentUser user: User, @PathVariable id: Long, @RequestBody body: SetOrderRequest): ListDetailDto {
        val list = ownedList(user, id)
        if (body.items.size > MAX_ORDER_ITEMS) {
            throw ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "too_many_items", "Send at most $MAX_ORDER_ITEMS titles per request")
        }
        val missing = mutableListOf<String>()
        val itemIds = body.items.mapIndexedNotNull { index, ref ->
            val tmdbId = ref.tmdbId?.takeIf { it > 0 } ?: throw badRequest("invalid_parameter", "items[$index] needs a positive tmdbId")
            val mediaType = parseMediaType(ref.type)
                ?: throw badRequest("invalid_parameter", "items[$index] needs a type (\"movie\" or \"tv\")")
            val item = itemOf(list, mediaType, tmdbId, user)
            if (item == null) missing += "${mediaType.apiName()}/$tmdbId"
            item?.id
        }
        if (missing.isNotEmpty()) throw badRequest("not_in_list", "Not in this list: ${missing.joinToString(", ")}")
        setListOrderHandler.handle(SetListOrder(list.id!!, user.id!!, itemIds)).onLeft { error ->
            throw when (error) {
                is SetListOrderError.Duplicates -> badRequest("invalid_parameter", "Each title can appear only once in items")
                is SetListOrderError.NotInList -> badRequest("not_in_list", "Some titles are no longer in this list")
                SetListOrderError.ListNotFound, SetListOrderError.NotOwner -> notFound("List $id not found")
            }
        }
        return detail(customListRepository.findById(list.id)!!, user)
    }

    /** The list's item for a TMDB title, or null if the title isn't in it (or Ratelog has never seen it). */
    private fun itemOf(list: CustomList, type: MediaType, tmdbId: Int, user: User): CustomListItem? {
        val local = mediaImporter.findLocal(tmdbId, type, user.metadataLang) ?: return null
        return list.items.find { it.mediaType == type && it.mediaId == local.id }
    }

    /**
     * For changes. Other users' lists are reported as missing so list ids can't be probed; public official lists are
     * readable by everyone, so changing someone else's is a plain 403. A hidden (private) official list is a 404.
     */
    private fun ownedList(user: User, id: Long): CustomList {
        val list = customListRepository.findById(CustomList.Id(id)) ?: throw notFound("List $id not found")
        if (list.userId != user.id) {
            if (isSharedOfficial(list)) throw forbidden("Only the list's owner can change it")
            throw notFound("List $id not found")
        }
        return list
    }

    /** Your lists and every public official list. */
    private fun readableList(user: User, id: Long): CustomList {
        val list = customListRepository.findById(CustomList.Id(id)) ?: throw notFound("List $id not found")
        if (list.userId != user.id && !isSharedOfficial(list)) throw notFound("List $id not found")
        return list
    }

    /** Official and public: what every account sees. A private official list is hidden, its owner's only. */
    private fun isSharedOfficial(list: CustomList): Boolean = list.isPublic && officialLists.isOfficial(list.id!!)

    /** `officialCategory`: null when not sent; [CategoryChoice.value] null for "auto" (derived from the name). */
    /** Fork (2026-12-07): `403 official_name_locked`, an official list's owner renaming it without an admin. */
    private fun officialNameLocked() =
        ApiException(HttpStatus.FORBIDDEN, "official_name_locked", "This list is official, so only an admin can rename it")

    private fun parseCategory(raw: String?): CategoryChoice {
        if (raw == null) return CategoryChoice(null)
        if (raw.trim().equals(AUTO_CATEGORY, ignoreCase = true)) return CategoryChoice(null)
        val category = OfficialCategory.parse(raw)
            ?: throw badRequest("invalid_parameter", "officialCategory must be one of ${OfficialCategory.entries.joinToString(", ") { it.key }} or $AUTO_CATEGORY")
        return CategoryChoice(category)
    }

    private data class CategoryChoice(val value: OfficialCategory?)

    /** An official list's tab: the picked category, else the one its name suggests. */
    private fun categoryOf(list: CustomList): String = effectiveCategory(officialLists.storedCategory(list.id!!), list.name.value).key

    private fun setCategory(listId: CustomList.Id, user: User, category: OfficialCategory?) {
        setOfficialCategoryHandler.handle(SetOfficialCategory(listId, user.id!!, category)).onLeft { error ->
            throw when (error) {
                SetOfficialCategoryError.NotAdmin -> forbidden(CATEGORY_ADMIN_ONLY)
                SetOfficialCategoryError.ListNotFound -> notFound("List ${listId.value} not found")
                SetOfficialCategoryError.NotOfficial -> badRequest("not_official", "Only official lists have an officialCategory")
            }
        }
    }

    private fun setOfficial(listId: CustomList.Id, user: User, official: Boolean, category: OfficialCategory? = null) {
        setListOfficialHandler.handle(SetListOfficial(listId, user.id!!, official, category)).onLeft { error ->
            throw when (error) {
                SetListOfficialError.NotAdmin -> forbidden(ADMIN_ONLY)
                SetListOfficialError.ListNotFound -> notFound("List ${listId.value} not found")
            }
        }
    }

    private fun setNumbered(listId: CustomList.Id, user: User, numbered: Boolean) {
        setListNumberedHandler.handle(SetListNumbered(listId, user.id!!, numbered)).onLeft {
            throw notFound("List ${listId.value} not found")
        }
    }

    private fun detail(list: CustomList, user: User): ListDetailDto {
        // The token user's progress: one marks query per media type, not one per title.
        val progress = getListProgressHandler.progressOf(list, user.id!!).entries.associateBy { it.itemId }
        // Fork: list order (position, then id) and 1-based places, the ranks the list page shows.
        val items = list.items.sortedWith(ListOrder.COMPARATOR).mapIndexedNotNull { index, item ->
            mediaImporter.findLocalById(item.mediaId, item.mediaType, user.metadataLang)?.let { media: org.ratelog.api.media.LocalMedia ->
                val dto: TitleDto = media.toDto()
                val entry = progress[item.id]
                ListItemDto(
                    position = index + 1,
                    tmdbId = dto.tmdbId,
                    type = dto.type,
                    title = dto.title,
                    year = dto.year,
                    posterUrl = dto.posterUrl,
                    status = entry?.let { org.ratelog.watchlist.WatchStatus.effective(it.status, it.onWatchlist) }?.apiName,
                    score = entry?.score,
                    seen = entry?.seen ?: false,
                    onWatchlist = entry?.onWatchlist ?: false,
                )
            }
        }
        val isOfficial = officialLists.isOfficial(list.id!!)
        return ListDetailDto(
            id = list.id.value,
            name = list.name.value,
            isPublic = list.isPublic,
            isOfficial = isOfficial,
            url = "/list/${list.id.value}",
            items = items,
            progress = ListProgressDto(seen = items.count { it.seen }, total = items.size),
            numbered = listOptions.isNumbered(list.id),
            category = if (isOfficial) categoryOf(list) else null,
            shareLink = shareLinks.tokenFor(list, user.id!!)?.let(ShareLinkUrl::of),
        )
    }

    private fun checkBatchSize(items: List<ItemInput>) {
        if (items.size > MAX_ITEMS_PER_REQUEST) {
            throw ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "too_many_items", "Send at most $MAX_ITEMS_PER_REQUEST items per request")
        }
    }

    companion object {
        const val MAX_ITEMS_PER_REQUEST = 100
        /** `PUT .../order` only reorders (no TMDB lookups), so it takes a whole long list at once. */
        const val MAX_ORDER_ITEMS = 1000
        const val ADMIN_ONLY = "Only admin tokens can change isOfficial"
        const val CATEGORY_ADMIN_ONLY = "Only admin tokens can change officialCategory"
        const val AUTO_CATEGORY = "auto"
    }
}
