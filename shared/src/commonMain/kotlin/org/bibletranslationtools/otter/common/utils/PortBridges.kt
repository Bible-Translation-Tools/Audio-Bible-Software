package org.bibletranslationtools.otter.common.utils

import io.reactivex.Completable
import io.reactivex.Maybe
import io.reactivex.Observable
import io.reactivex.Single
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.rx2.asCoroutineDispatcher
import kotlinx.coroutines.rx2.rxCompletable
import kotlinx.coroutines.rx2.rxMaybe
import kotlinx.coroutines.rx2.rxSingle

// The Rx shapes of suspend port calls, for the Rx bodies that still call the repository ports
// until those bodies are rewritten as coroutines; then this file goes.
//
// Each call starts, when subscribed, on Rx's io scheduler, where the Rx port methods ran before.
// Not Dispatchers.IO: these bodies block on the calls (`.blockingGet()`), often from threads of
// that same pool, and its 64-thread cap would let enough blocked callers starve the calls they
// wait for; Rx's io pool grows instead. Not Unconfined: an Unconfined coroutine started while
// another one's result is being delivered on the same thread is queued behind it, so blocking on
// it there would never return.

private val portDispatcher: CoroutineDispatcher = Schedulers.io().asCoroutineDispatcher()

internal fun <T : Any> portSingle(call: suspend () -> T): Single<T> = rxSingle(portDispatcher) { call() }

internal fun <T : Any> portMaybe(call: suspend () -> T?): Maybe<T> = rxMaybe(portDispatcher) { call() }

internal fun portCompletable(call: suspend () -> Unit): Completable = rxCompletable(portDispatcher) { call() }

internal fun <T : Any> portObservable(call: suspend () -> List<T>): Observable<T> =
    portSingle(call).flattenAsObservable { it }
