package com.powerbeats.feature.editor

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** Cancel only the in-flight part when preview needs the decoder; saved parts survive. */
internal suspend fun runProxyWhenIdle(allowed:Flow<Boolean>,onWaiting:()->Unit,settleMs:Long=600,
    block:suspend ()->Unit):Unit = coroutineScope {
    val done=CompletableDeferred<Unit>()
    val guard=launch {
        allowed.distinctUntilChanged().collectLatest {idle->
            if(!idle)onWaiting() else {
                delay(settleMs)
                try {block();done.complete(Unit)}
                catch(cancelled:CancellationException){throw cancelled}
                catch(error:Exception){done.completeExceptionally(error)}
            }
        }
    }
    try {done.await()} finally {guard.cancelAndJoin()}
}
