package io.github.chenlongapps.modelatlas.data.local

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/** 暂停投影期间只记录 Room 的失效通知。恢复时仅在尚未读取或表有更新时重读。 */
internal fun <T> CatalogDatabase.observeCatalogRead(
    requested: Flow<Boolean>,
    vararg tables: String,
    read: suspend () -> T,
): Flow<T> = invalidationTracker.createFlow(*tables)
    // 连续两次失效可能包含同一组表名，仍需视作两次提交。
    .map { Any() }
    .combine(requested) { version, enabled -> version.takeIf { enabled } }
    .filterNotNull()
    .distinctUntilChanged()
    .map { read() }

@OptIn(ExperimentalCoroutinesApi::class)
internal fun <T> Flow<T>.readWhenRequested(requested: Flow<Boolean>): Flow<T> =
    requested.flatMapLatest { if (it) this else emptyFlow() }
