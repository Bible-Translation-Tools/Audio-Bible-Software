package org.bibletranslationtools.otter.common.utils

import io.reactivex.Completable
import io.reactivex.Maybe
import io.reactivex.Observable
import io.reactivex.Single
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.rx2.rxCompletable
import kotlinx.coroutines.rx2.rxMaybe
import kotlinx.coroutines.rx2.rxSingle

// The Rx shapes of suspend port calls, for the Rx bodies that still call the repository ports
// until those bodies are rewritten as coroutines; then this file goes.
//
// Each call starts on the io dispatcher when subscribed, like the Rx port methods, which all
// subscribed on a background scheduler. Not Unconfined: an Unconfined coroutine started while
// another one's result is being delivered on the same thread is queued behind it, so blocking on
// it there (`.blockingGet()`, as these bodies do) would never return.

internal fun <T : Any> portSingle(call: suspend () -> T): Single<T> = rxSingle(Dispatchers.IO) { call() }

internal fun <T : Any> portMaybe(call: suspend () -> T?): Maybe<T> = rxMaybe(Dispatchers.IO) { call() }

internal fun portCompletable(call: suspend () -> Unit): Completable = rxCompletable(Dispatchers.IO) { call() }

internal fun <T : Any> portObservable(call: suspend () -> List<T>): Observable<T> =
    portSingle(call).flattenAsObservable { it }
